package com.syncrow.data.db

import androidx.room.*
import com.google.gson.Gson
import java.util.UUID
import kotlinx.coroutines.flow.Flow

@Dao
interface UserDao {
  @Query("SELECT * FROM users") fun getAllUsers(): Flow<List<User>>

  @Query("SELECT * FROM users WHERE id = :id") suspend fun getUserById(id: Long): User?

  @Insert suspend fun insertUser(user: User): Long

  @Update suspend fun updateUser(user: User)

  @Delete suspend fun deleteUser(user: User)
}

@Dao
interface WorkoutDao {
  @Query("SELECT * FROM workouts WHERE userId = :userId ORDER BY startTime DESC")
  fun getWorkoutsForUser(userId: Long): Flow<List<Workout>>

  @Insert suspend fun insertWorkout(workout: Workout): Long

  @Update suspend fun updateWorkout(workout: Workout)

  @Delete suspend fun deleteWorkout(workout: Workout)

  @Query("SELECT * FROM workouts WHERE id = :workoutId")
  suspend fun getWorkoutById(workoutId: Long): Workout?

  @Query("SELECT * FROM workouts WHERE globalId = :globalId LIMIT 1")
  suspend fun getWorkoutByGlobalId(globalId: String): Workout?
}

@Dao
interface MetricPointDao {
  @Insert suspend fun insertMetricPoint(point: MetricPoint)

  @Query("SELECT * FROM metric_points WHERE workoutId = :workoutId ORDER BY timestamp ASC")
  fun getPointsForWorkout(workoutId: Long): Flow<List<MetricPoint>>

  // Helper to calculate averages for a split
  @Query(
    "SELECT * FROM metric_points WHERE workoutId = :workoutId AND timestamp >= :startTime AND timestamp <= :endTime"
  )
  suspend fun getPointsInRange(workoutId: Long, startTime: Long, endTime: Long): List<MetricPoint>
}

@Dao
interface SplitDao {
  @Insert suspend fun insertSplit(split: WorkoutSplit)

  @Query("SELECT * FROM workout_splits WHERE workoutId = :workoutId ORDER BY splitIndex ASC")
  fun getSplitsForWorkout(workoutId: Long): Flow<List<WorkoutSplit>>

  @Query("SELECT * FROM workout_splits WHERE workoutId = :workoutId ORDER BY splitIndex ASC")
  suspend fun getSplitsForWorkoutSync(workoutId: Long): List<WorkoutSplit>
}

data class TrainingBlockWithSegments(
  @Embedded val block: TrainingBlock,
  @Relation(parentColumn = "id", entityColumn = "blockId") val segments: List<TrainingSegment>
)

data class TrainingPlanWithBlocks(
  @Embedded val plan: TrainingPlan,
  @Relation(entity = TrainingBlock::class, parentColumn = "id", entityColumn = "planId")
  val blocks: List<TrainingBlockWithSegments>
)

data class CloudTrainingPlan(
  val globalId: String,
  val name: String?,
  val description: String?,
  val difficulty: String?,
  val intensity: String?,
  val isFavorite: Boolean?,
  val activityType: String?,
  val createdAt: Long?,
  val lastUpdated: Long,
  val blocks: List<TrainingBlockWithSegments>
) {
  fun asDetails(fallback: TrainingPlan? = null): TrainingPlanWithBlocks =
    TrainingPlanWithBlocks(
      TrainingPlan(
        globalId = globalId,
        name = name ?: fallback?.name ?: "Restored Plan",
        description = description ?: fallback?.description ?: "",
        difficulty = difficulty ?: fallback?.difficulty ?: "Beginner",
        intensity = intensity ?: fallback?.intensity ?: "Medium",
        isFavorite = isFavorite ?: fallback?.isFavorite ?: false,
        createdAt = createdAt ?: fallback?.createdAt ?: System.currentTimeMillis(),
        activityType = activityType ?: fallback?.activityType ?: ActivityType.ROWING.name,
        lastUpdated = lastUpdated
      ),
      blocks
    )
}

@Dao
interface TrainingDao {
  @Query("SELECT * FROM training_plans ORDER BY createdAt DESC")
  fun getAllTrainingPlans(): Flow<List<TrainingPlan>>

  @Transaction
  @Query("SELECT * FROM training_plans ORDER BY createdAt DESC")
  fun getAllPlansWithDetails(): Flow<List<TrainingPlanWithBlocks>>

  @Transaction
  @Query("SELECT * FROM training_plans WHERE id = :planId")
  suspend fun getPlanWithDetailsById(planId: Long): TrainingPlanWithBlocks?

  @Query("SELECT * FROM training_plans WHERE id = :planId")
  suspend fun getPlanByIdSync(planId: Long): TrainingPlan?

  @Query("SELECT * FROM training_plans WHERE globalId = :globalId LIMIT 1")
  suspend fun getPlanByGlobalId(globalId: String): TrainingPlan?

  @Query("SELECT * FROM training_plans WHERE name = :name LIMIT 1")
  suspend fun getPlanByName(name: String): TrainingPlan?

  @Query("SELECT * FROM training_plans WHERE isFavorite = 1 ORDER BY createdAt DESC")
  fun getFavoriteTrainingPlans(): Flow<List<TrainingPlan>>

  @Insert suspend fun insertTrainingPlan(plan: TrainingPlan): Long

  @Update suspend fun updateTrainingPlan(plan: TrainingPlan)

  @Delete suspend fun deleteTrainingPlan(plan: TrainingPlan)

  @Insert suspend fun insertArchivedPlan(plan: ArchivedTrainingPlan): Long

  @Query("SELECT * FROM archived_training_plans WHERE active = 1 ORDER BY id DESC")
  fun getArchivedPlans(): Flow<List<ArchivedTrainingPlan>>

  @Query("SELECT * FROM archived_training_plans WHERE id = :id AND active = 1")
  suspend fun getArchivedPlan(id: Long): ArchivedTrainingPlan?

  @Query(
    "SELECT * FROM archived_training_plans WHERE active = 1 AND globalId = :globalId AND firebaseUid = :uid"
  )
  suspend fun getArchivedPlansForCloud(globalId: String, uid: String): List<ArchivedTrainingPlan>

  @Query("UPDATE archived_training_plans SET active = 0 WHERE id = :id")
  suspend fun markArchivedPlanRestored(id: Long)

  @Transaction
  suspend fun archiveAndDeletePlan(planId: Long, uid: String?): Boolean {
    val detail = getPlanWithDetailsById(planId) ?: return false
    insertArchivedPlan(
      ArchivedTrainingPlan(
        globalId = detail.plan.globalId,
        firebaseUid = uid,
        name = detail.plan.name,
        lastUpdated = detail.plan.lastUpdated,
        snapshot = Gson().toJson(detail)
      )
    )
    deleteTrainingPlan(detail.plan)
    return true
  }

  @Transaction
  suspend fun restoreArchivedPlan(archiveId: Long): Boolean {
    val archive = getArchivedPlan(archiveId) ?: return false
    val detail =
      requireNotNull(Gson().fromJson(archive.snapshot, TrainingPlanWithBlocks::class.java))
    val globalId =
      if (getPlanByGlobalId(detail.plan.globalId) == null) detail.plan.globalId
      else UUID.randomUUID().toString()
    val planId = insertTrainingPlan(detail.plan.copy(id = 0, globalId = globalId))
    insertPlanBlocks(planId, detail.blocks)
    markArchivedPlanRestored(archiveId)
    return true
  }

  @Transaction
  suspend fun restoreCloudPlan(cloud: CloudTrainingPlan, uid: String, accountChanged: Boolean) {
    val archives = getArchivedPlansForCloud(cloud.globalId, uid)
    if (archives.isNotEmpty()) {
      val archivedDetails =
        archives.map {
          requireNotNull(Gson().fromJson(it.snapshot, TrainingPlanWithBlocks::class.java))
        }
      if (archivedDetails.none { sameTrainingPlanContent(it, cloud.asDetails(it.plan)) }) {
        val detail = cloud.asDetails()
        insertArchivedPlan(
          ArchivedTrainingPlan(
            globalId = cloud.globalId,
            firebaseUid = uid,
            name = detail.plan.name,
            lastUpdated = detail.plan.lastUpdated,
            snapshot = Gson().toJson(detail)
          )
        )
      }
      return
    }

    var existing = getPlanByGlobalId(cloud.globalId)
    if (existing != null && accountChanged && existing.lastUpdated != cloud.lastUpdated) {
      updateTrainingPlan(existing.copy(globalId = UUID.randomUUID().toString()))
      existing = null
    }
    if (existing == null) {
      val detail = cloud.asDetails()
      val planId = insertTrainingPlan(detail.plan)
      insertPlanBlocks(planId, detail.blocks)
    } else if (cloud.lastUpdated > existing.lastUpdated) {
      val detail = cloud.asDetails(existing)
      updateTrainingPlan(detail.plan.copy(id = existing.id, createdAt = existing.createdAt))
      deleteBlocksForPlan(existing.id)
      insertPlanBlocks(existing.id, detail.blocks)
    }
  }

  @Transaction
  suspend fun insertPlanBlocks(planId: Long, blocks: List<TrainingBlockWithSegments>) {
    for (detail in blocks) {
      val blockId = insertBlock(detail.block.copy(id = 0, planId = planId))
      insertSegments(detail.segments.map { it.copy(id = 0, blockId = blockId) })
    }
  }

  // Blocks
  @Insert suspend fun insertBlock(block: TrainingBlock): Long

  @Query("DELETE FROM training_blocks WHERE planId = :planId")
  suspend fun deleteBlocksForPlan(planId: Long)

  @Query("SELECT * FROM training_blocks WHERE planId = :planId ORDER BY orderIndex ASC")
  suspend fun getBlocksForPlanSync(planId: Long): List<TrainingBlock>

  // Segments
  @Insert suspend fun insertSegment(segment: TrainingSegment)

  @Insert suspend fun insertSegments(segments: List<TrainingSegment>)

  @Query("DELETE FROM training_segments WHERE blockId = :blockId")
  suspend fun deleteSegmentsForBlock(blockId: Long)

  @Query("SELECT * FROM training_segments WHERE blockId = :blockId ORDER BY orderIndex ASC")
  suspend fun getSegmentsForBlockSync(blockId: Long): List<TrainingSegment>
}

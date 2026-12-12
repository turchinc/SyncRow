package com.syncrow.data

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.syncrow.data.db.*
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

class CloudSyncManager(
  private val userDao: UserDao,
  private val workoutDao: WorkoutDao,
  private val trainingDao: TrainingDao,
  private val splitDao: SplitDao,
  private val deletionJournal: AccountDeletionJournal
) {
  private val auth = FirebaseAuth.getInstance()
  private val db = FirebaseFirestore.getInstance()
  private val syncMutex = Mutex()

  // Increment this whenever the data structure in Firestore changes significantly
  private val SYNC_VERSION = 1

  suspend fun updateSyncStatus(user: User) =
    syncMutex.withLock {
      if (isAccountDeletionPending()) return@withLock false
      val current = userDao.getUserById(user.id) ?: return@withLock false
      if (!current.cloudSyncEnabled) return@withLock false
      ensureAuthenticated()
      val uid = auth.currentUser?.uid ?: return@withLock false
      if (!restoreData(current)) return@withLock false
      val restored = userDao.getUserById(user.id) ?: return@withLock false
      if (auth.currentUser?.uid != uid || restored.firebaseUid != uid) return@withLock false
      syncProfile(restored, uid)
      syncAllData(restored, uid)
      true
    }

  private suspend fun ensureAuthenticated() {
    if (auth.currentUser == null) {
      try {
        auth.signInAnonymously().await()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.e("CloudSyncManager", "Anonymous auth failed", e)
      }
    }
  }

  private suspend fun syncProfile(user: User, uid: String) {
    val profileData =
      hashMapOf(
        "syncVersion" to SYNC_VERSION,
        "name" to user.name,
        "weightKg" to user.weightKg,
        "heightCm" to user.heightCm,
        "age" to user.age,
        "gender" to user.gender,
        "languageCode" to user.languageCode,
        "themeMode" to user.themeMode,
        "autoUploadToStrava" to user.autoUploadToStrava,
        "lastUpdated" to user.lastUpdated
      )

    try {
      db.collection("users").document(uid).set(profileData, SetOptions.merge()).await()
      Log.d("CloudSyncManager", "Profile synced for $uid")
    } catch (e: Exception) {
      Log.e("CloudSyncManager", "Firestore sync failed", e)
    }
  }

  private suspend fun syncAllData(user: User, uid: String) {
    // Sync Workouts (with Splits)
    try {
      val workouts = workoutDao.getWorkoutsForUser(user.id).first()
      for (workout in workouts) {
        try {
          val splits = splitDao.getSplitsForWorkoutSync(workout.id)
          val workoutData =
            hashMapOf(
              "syncVersion" to SYNC_VERSION,
              "globalId" to workout.globalId,
              "startTime" to workout.startTime,
              "endTime" to workout.endTime,
              "totalDistanceMeters" to workout.totalDistanceMeters,
              "totalSeconds" to workout.totalSeconds,
              "avgPower" to workout.avgPower,
              "avgHeartRate" to workout.avgHeartRate,
              "activityType" to workout.activityType,
              "notes" to workout.notes,
              "splits" to
                splits.map { split ->
                  mapOf(
                    "splitIndex" to split.splitIndex,
                    "distanceMeters" to split.distanceMeters,
                    "durationSeconds" to split.durationSeconds,
                    "avgPace" to split.avgPace,
                    "avgPower" to split.avgPower,
                    "avgHeartRate" to split.avgHeartRate,
                    "avgStrokeRate" to split.avgStrokeRate
                  )
                }
            )
          db
            .collection("users")
            .document(uid)
            .collection("workouts")
            .document(workout.globalId)
            .set(workoutData, SetOptions.merge())
            .await()
        } catch (e: Exception) {
          Log.e("CloudSyncManager", "Failed to sync workout ${workout.globalId}", e)
        }
      }
    } catch (e: Exception) {
      Log.e("CloudSyncManager", "Failed to fetch workouts for sync", e)
    }

    // Sync Training Plans (Full Hierarchy)
    try {
      val plansWithDetails = trainingDao.getAllPlansWithDetails().first()
      for (detailedPlan in plansWithDetails) {
        try {
          val plan = detailedPlan.plan
          val planData =
            hashMapOf(
              "syncVersion" to SYNC_VERSION,
              "globalId" to plan.globalId,
              "name" to plan.name,
              "description" to plan.description,
              "difficulty" to plan.difficulty,
              "intensity" to plan.intensity,
              "isFavorite" to plan.isFavorite,
              "activityType" to plan.activityType,
              "createdAt" to plan.createdAt,
              "lastUpdated" to plan.lastUpdated,
              "blocks" to
                detailedPlan.blocks.map { blockWithSegments ->
                  val block = blockWithSegments.block
                  mapOf(
                    "name" to block.name,
                    "orderIndex" to block.orderIndex,
                    "repeatCount" to block.repeatCount,
                    "segments" to
                      blockWithSegments.segments.map { seg ->
                        mapOf(
                          "orderIndex" to seg.orderIndex,
                          "segmentType" to seg.segmentType,
                          "durationType" to seg.durationType,
                          "durationValue" to seg.durationValue,
                          "targetSpm" to seg.targetSpm,
                          "targetWatts" to seg.targetWatts,
                          "targetPace" to seg.targetPace,
                          "targetHr" to seg.targetHr
                        )
                      }
                  )
                }
            )
          db
            .collection("users")
            .document(uid)
            .collection("training_plans")
            .document(plan.globalId)
            .set(planData, SetOptions.merge())
            .await()
        } catch (e: Exception) {
          Log.e("CloudSyncManager", "Failed to sync training plan ${detailedPlan.plan.globalId}", e)
        }
      }
      Log.d("CloudSyncManager", "Full data sync process completed for $uid")
    } catch (e: Exception) {
      Log.e("CloudSyncManager", "Failed to fetch training plans for sync", e)
    }
  }

  suspend fun deleteWorkoutFromCloud(globalId: String) {
    val uid = auth.currentUser?.uid ?: return
    try {
      db
        .collection("users")
        .document(uid)
        .collection("workouts")
        .document(globalId)
        .delete()
        .await()
      Log.d("CloudSyncManager", "Deleted workout from cloud: $globalId")
    } catch (e: Exception) {
      Log.e("CloudSyncManager", "Failed to delete workout from cloud: $globalId", e)
    }
  }

  suspend fun deleteTrainingPlanFromCloud(globalId: String) {
    val uid = auth.currentUser?.uid ?: return
    try {
      db
        .collection("users")
        .document(uid)
        .collection("training_plans")
        .document(globalId)
        .delete()
        .await()
      Log.d("CloudSyncManager", "Deleted training plan from cloud: $globalId")
    } catch (e: Exception) {
      Log.e("CloudSyncManager", "Failed to delete training plan from cloud: $globalId", e)
    }
  }

  /** Pulls data from Firestore and restores it for [targetUser]. */
  suspend fun pullAndRestoreData(targetUser: User): Boolean =
    syncMutex.withLock {
      if (isAccountDeletionPending()) return@withLock false
      val current = userDao.getUserById(targetUser.id) ?: return@withLock false
      restoreData(current)
    }

  fun isAccountDeletionPending(): Boolean =
    try {
      deletionJournal.load() != null
    } catch (e: IOException) {
      Log.e("CloudSyncManager", "Cannot read account deletion journal; cloud sync blocked", e)
      true
    }

  suspend fun <T> withAccountDeletionLock(action: suspend () -> T): T =
    syncMutex.withLock { action() }

  private suspend fun restoreData(targetUser: User): Boolean {
    val uid = auth.currentUser?.uid ?: return false
    try {
      val userRef = db.collection("users").document(uid)
      val profileDoc = userRef.get(Source.SERVER).await()
      val workoutsSnap = userRef.collection("workouts").get(Source.SERVER).await()
      val plansSnap = userRef.collection("training_plans").get(Source.SERVER).await()
      if (auth.currentUser?.uid != uid) {
        Log.w("CloudSyncManager", "Authentication changed during restore")
        return false
      }

      // 1. Restore Profile
      if (profileDoc.exists()) {
        val cloudLastUpdated = profileDoc.getLong("lastUpdated") ?: 0L

        // A newly linked account must restore its profile before any local profile is uploaded.
        if (cloudLastUpdated > targetUser.lastUpdated || targetUser.firebaseUid != uid) {
          val updatedUser =
            targetUser.copy(
              name = profileDoc.getString("name") ?: targetUser.name,
              weightKg = profileDoc.getDouble("weightKg"),
              heightCm = profileDoc.getLong("heightCm")?.toInt(),
              age = profileDoc.getLong("age")?.toInt(),
              gender = profileDoc.getString("gender"),
              languageCode = profileDoc.getString("languageCode") ?: targetUser.languageCode,
              themeMode = profileDoc.getString("themeMode") ?: targetUser.themeMode,
              autoUploadToStrava = profileDoc.getBoolean("autoUploadToStrava") ?: false,
              lastUpdated = cloudLastUpdated
            )
          userDao.updateUser(updatedUser)
        }
      }

      // 2. Restore Workouts
      for (doc in workoutsSnap.documents) {
        val globalId = doc.getString("globalId") ?: continue
        if (workoutDao.getWorkoutByGlobalId(globalId) == null) {
          val workoutId =
            workoutDao.insertWorkout(
              Workout(
                userId = targetUser.id,
                globalId = globalId,
                startTime = doc.getLong("startTime") ?: 0L,
                endTime = doc.getLong("endTime"),
                totalDistanceMeters = doc.getLong("totalDistanceMeters")?.toInt() ?: 0,
                totalSeconds = doc.getLong("totalSeconds")?.toInt() ?: 0,
                avgPower = doc.getLong("avgPower")?.toInt() ?: 0,
                avgHeartRate = doc.getLong("avgHeartRate")?.toInt() ?: 0,
                notes = doc.getString("notes"),
                activityType = doc.getString("activityType") ?: ActivityType.ROWING.name
              )
            )

          val splitsData = doc.get("splits") as? List<Map<String, Any>>
          splitsData?.forEach { s ->
            splitDao.insertSplit(
              WorkoutSplit(
                workoutId = workoutId,
                splitIndex = (s["splitIndex"] as? Long)?.toInt() ?: 0,
                startTime = 0L,
                endTime = 0L,
                distanceMeters = (s["distanceMeters"] as? Long)?.toInt() ?: 0,
                durationSeconds = (s["durationSeconds"] as? Long)?.toInt() ?: 0,
                avgPace = (s["avgPace"] as? Long)?.toInt() ?: 0,
                avgPower = (s["avgPower"] as? Long)?.toInt() ?: 0,
                avgHeartRate = (s["avgHeartRate"] as? Long)?.toInt() ?: 0,
                avgStrokeRate = (s["avgStrokeRate"] as? Long)?.toInt() ?: 0
              )
            )
          }
        }
      }

      // 3. Restore Training Plans
      for (doc in plansSnap.documents) {
        val globalId = doc.getString("globalId") ?: continue
        val cloudLastUpdated = doc.getLong("lastUpdated") ?: 0L
        val name = doc.getString("name") ?: "Restored Plan"

        var existingPlan = trainingDao.getPlanByGlobalId(globalId)
        if (
          existingPlan != null &&
            targetUser.firebaseUid != uid &&
            existingPlan.lastUpdated != cloudLastUpdated
        ) {
          trainingDao.updateTrainingPlan(existingPlan.copy(globalId = UUID.randomUUID().toString()))
          existingPlan = null
        }

        if (existingPlan == null) {
          val planId =
            trainingDao.insertTrainingPlan(
              TrainingPlan(
                globalId = globalId,
                name = name,
                description = doc.getString("description") ?: "",
                difficulty = doc.getString("difficulty") ?: "Beginner",
                intensity = doc.getString("intensity") ?: "Medium",
                isFavorite = doc.getBoolean("isFavorite") ?: false,
                createdAt = doc.getLong("createdAt") ?: System.currentTimeMillis(),
                activityType = doc.getString("activityType") ?: ActivityType.ROWING.name,
                lastUpdated = cloudLastUpdated
              )
            )

          val blocksData = doc.get("blocks") as? List<Map<String, Any>>
          blocksData?.forEach { b ->
            val blockId =
              trainingDao.insertBlock(
                TrainingBlock(
                  planId = planId,
                  orderIndex = (b["orderIndex"] as? Long)?.toInt() ?: 0,
                  name = b["name"] as? String ?: "Block",
                  repeatCount = (b["repeatCount"] as? Long)?.toInt() ?: 1
                )
              )

            val segmentsData = b["segments"] as? List<Map<String, Any>>
            segmentsData?.forEach { s ->
              trainingDao.insertSegment(
                TrainingSegment(
                  blockId = blockId,
                  orderIndex = (s["orderIndex"] as? Long)?.toInt() ?: 0,
                  segmentType = s["segmentType"] as? String ?: SegmentType.ACTIVE.name,
                  durationType = s["durationType"] as? String ?: DurationType.TIME.name,
                  durationValue = (s["durationValue"] as? Long)?.toInt() ?: 0,
                  targetSpm = (s["targetSpm"] as? Long)?.toInt(),
                  targetWatts = (s["targetWatts"] as? Long)?.toInt(),
                  targetPace = (s["targetPace"] as? Long)?.toInt(),
                  targetHr = (s["targetHr"] as? Long)?.toInt()
                )
              )
            }
          }
        } else if (cloudLastUpdated > existingPlan.lastUpdated) {
          // Update existing plan structure
          val updatedPlan =
            existingPlan.copy(
              name = doc.getString("name") ?: existingPlan.name,
              description = doc.getString("description") ?: existingPlan.description,
              difficulty = doc.getString("difficulty") ?: existingPlan.difficulty,
              intensity = doc.getString("intensity") ?: existingPlan.intensity,
              isFavorite = doc.getBoolean("isFavorite") ?: existingPlan.isFavorite,
              activityType = doc.getString("activityType") ?: existingPlan.activityType,
              lastUpdated = cloudLastUpdated
            )
          trainingDao.updateTrainingPlan(updatedPlan)

          // Replace blocks and segments (simplest way to sync complex hierarchy)
          trainingDao.deleteBlocksForPlan(updatedPlan.id)
          val blocksData = doc.get("blocks") as? List<Map<String, Any>>
          blocksData?.forEach { b ->
            val blockId =
              trainingDao.insertBlock(
                TrainingBlock(
                  planId = updatedPlan.id,
                  orderIndex = (b["orderIndex"] as? Long)?.toInt() ?: 0,
                  name = b["name"] as? String ?: "Block",
                  repeatCount = (b["repeatCount"] as? Long)?.toInt() ?: 1
                )
              )

            val segmentsData = b["segments"] as? List<Map<String, Any>>
            segmentsData?.forEach { s ->
              trainingDao.insertSegment(
                TrainingSegment(
                  blockId = blockId,
                  orderIndex = (s["orderIndex"] as? Long)?.toInt() ?: 0,
                  segmentType = s["segmentType"] as? String ?: SegmentType.ACTIVE.name,
                  durationType = s["durationType"] as? String ?: DurationType.TIME.name,
                  durationValue = (s["durationValue"] as? Long)?.toInt() ?: 0,
                  targetSpm = (s["targetSpm"] as? Long)?.toInt(),
                  targetWatts = (s["targetWatts"] as? Long)?.toInt(),
                  targetPace = (s["targetPace"] as? Long)?.toInt(),
                  targetHr = (s["targetHr"] as? Long)?.toInt()
                )
              )
            }
          }
        }
      }
      if (auth.currentUser?.uid != uid) {
        Log.w("CloudSyncManager", "Authentication changed during restore")
        return false
      }
      val restoredUser = userDao.getUserById(targetUser.id) ?: return false
      userDao.updateUser(restoredUser.copy(firebaseUid = uid))
      return true
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.e("CloudSyncManager", "Restore failed", e)
      return false
    }
  }
}

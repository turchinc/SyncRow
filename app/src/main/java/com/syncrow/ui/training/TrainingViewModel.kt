package com.syncrow.ui.training

import android.app.Application
import android.content.Context
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import com.syncrow.R
import com.syncrow.data.CloudSyncManager
import com.syncrow.data.db.DurationType
import com.syncrow.data.db.SegmentType
import com.syncrow.data.db.TrainingBlock
import com.syncrow.data.db.TrainingDao
import com.syncrow.data.db.TrainingPlan
import com.syncrow.data.db.TrainingSegment
import com.syncrow.data.db.UserDao
import com.syncrow.data.db.groupIdenticalTrainingPlans
import com.syncrow.util.PlanExchange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

data class EditorBlock(val block: TrainingBlock, val segments: List<TrainingSegment>)

data class TrainingPlanSummary(val plan: TrainingPlan, val totalDurationSeconds: Int)

private data class BlockData(
  val name: String,
  val repeatCount: Int,
  val segments: List<SegmentData>
)

private data class SegmentData(
  val type: SegmentType,
  val durationType: DurationType,
  val durationValue: Int,
  val targetSpm: Int? = null,
  val targetWatts: Int? = null,
  val targetPace: Int? = null,
  val targetHr: Int? = null
)

class TrainingViewModel(
  application: Application,
  private val trainingDao: TrainingDao,
  private val userDao: UserDao,
  private val cloudSyncManager: CloudSyncManager
) : AndroidViewModel(application) {

  private val prefs = application.getSharedPreferences("training_prefs", Context.MODE_PRIVATE)
  private val planExchange = PlanExchange(application, trainingDao)

  // Now fetching full details to compute duration
  private val _allPlansWithDetails = trainingDao.getAllPlansWithDetails()
  val favoritePlans = trainingDao.getFavoriteTrainingPlans()
  val archivedPlans = trainingDao.getArchivedPlans()
  val duplicatePlanCount =
    trainingDao.getAllPlansWithDetails().map { plans ->
      groupIdenticalTrainingPlans(plans).sumOf { it.size - 1 }
    }

  // Filter/Sort State
  private val _sortOrder =
    MutableStateFlow(prefs.getString("sort_order", "Difficulty (Beginner-Advanced)")!!)
  val sortOrder = _sortOrder.asStateFlow()

  private val _filterDifficulty = MutableStateFlow(prefs.getString("filter_difficulty", "All")!!)
  val filterDifficulty = _filterDifficulty.asStateFlow()

  // Combined Flow for UI List
  val filteredPlans =
    combine(_allPlansWithDetails, _sortOrder, _filterDifficulty) { plansWithDetails, sort, filter ->

      // 1. Map to Summary (Calculate Duration)
      val summaries =
        plansWithDetails.map { fullPlan ->
          var totalSeconds = 0
          fullPlan.blocks.forEach { blockWithSegs ->
            var blockSeconds = 0
            blockWithSegs.segments.forEach { seg ->
              if (seg.durationType == DurationType.TIME.name) {
                blockSeconds += seg.durationValue
              } else {
                // Estimate: 2:00/500m pace -> 0.24 sec/meter
                blockSeconds += (seg.durationValue * 0.24).toInt()
              }
            }
            totalSeconds += blockSeconds * blockWithSegs.block.repeatCount
          }
          TrainingPlanSummary(fullPlan.plan, totalSeconds)
        }

      // 2. Filter
      var result =
        when (filter) {
          "All" -> summaries
          "Favorites" -> summaries.filter { it.plan.isFavorite }
          else -> summaries.filter { it.plan.difficulty == filter }
        }

      // 3. Sort
      result =
        when (sort) {
          "Name" -> result.sortedBy { it.plan.name }
          "Difficulty (Beginner-Advanced)" ->
            result.sortedBy { difficultyLevel(it.plan.difficulty) }
          "Difficulty (Advanced-Beginner)" ->
            result.sortedByDescending { difficultyLevel(it.plan.difficulty) }
          "Intensity" -> result.sortedBy { it.plan.intensity }
          "Total Duration" ->
            result.sortedByDescending {
              it.totalDurationSeconds
            } // Longest first? Or shortest? Let's do descending.
          "Total Duration (Shortest)" -> result.sortedBy { it.totalDurationSeconds }
          else -> result.sortedByDescending { it.plan.createdAt }
        }
      result
    }

  private val _editorPlan = MutableStateFlow<TrainingPlan?>(null)
  val editorPlan: StateFlow<TrainingPlan?> = _editorPlan.asStateFlow()

  private val _editorBlocks = MutableStateFlow<List<EditorBlock>>(emptyList())
  val editorBlocks: StateFlow<List<EditorBlock>> = _editorBlocks.asStateFlow()

  init {
    viewModelScope.launch {
      if (trainingDao.getAllTrainingPlans().first().isEmpty()) {
        seedDefaults()
      }
    }
  }

  fun setSortOrder(order: String) {
    _sortOrder.value = order
    prefs.edit().putString("sort_order", order).apply()
  }

  fun setFilterDifficulty(difficulty: String) {
    _filterDifficulty.value = difficulty
    prefs.edit().putString("filter_difficulty", difficulty).apply()
  }

  fun resetFilters() {
    setSortOrder("Difficulty (Beginner-Advanced)")
    setFilterDifficulty("All")
  }

  private fun difficultyLevel(diff: String): Int {
    return when (diff.lowercase()) {
      "beginner" -> 1
      "intermediate" -> 2
      "advanced" -> 3
      else -> 0
    }
  }

  fun createNewPlan() {
    _editorPlan.value =
      TrainingPlan(name = "", description = "", difficulty = "Beginner", intensity = "Medium")
    // Add one default block
    _editorBlocks.value =
      listOf(
        EditorBlock(
          block = TrainingBlock(planId = 0, orderIndex = 0, name = "Main Set", repeatCount = 1),
          segments = emptyList()
        )
      )
  }

  fun loadPlanForEditing(planId: Long) {
    viewModelScope.launch {
      // We can fetch from DB directly since we have the ID
      // But _allPlansWithDetails is a flow of list.
      // Let's just use existing logic or fetch specifically.
      // The Dao methods used before:
      val planList = trainingDao.getAllTrainingPlans().first()
      val plan = planList.find { it.id == planId }

      if (plan != null) {
        _editorPlan.value = plan

        val blocks = trainingDao.getBlocksForPlanSync(planId)
        val fullBlocks =
          blocks.map { block ->
            val segments = trainingDao.getSegmentsForBlockSync(block.id)
            EditorBlock(block, segments)
          }
        _editorBlocks.value = fullBlocks
      }
    }
  }

  fun copyPlan(planId: Long) {
    viewModelScope.launch {
      val planList = trainingDao.getAllTrainingPlans().first()
      val originalPlan = planList.find { it.id == planId } ?: return@launch

      // Load full structure
      val blocks = trainingDao.getBlocksForPlanSync(planId)
      val fullBlocks =
        blocks.map { block ->
          val segments = trainingDao.getSegmentsForBlockSync(block.id)
          EditorBlock(block, segments)
        }

      // Create new plan with "Copy of" name
      val newPlan =
        originalPlan.copy(
          id = 0,
          globalId = java.util.UUID.randomUUID().toString(),
          name = "Copy of ${originalPlan.name}",
          isFavorite = false,
          createdAt = System.currentTimeMillis()
        )

      _editorPlan.value = newPlan

      // Reset IDs in blocks for the new plan
      _editorBlocks.value =
        fullBlocks.map { eb ->
          eb.copy(
            block = eb.block.copy(id = 0, planId = 0),
            segments = eb.segments.map { it.copy(id = 0, blockId = 0) }
          )
        }
    }
  }

  fun updateEditorPlan(plan: TrainingPlan) {
    _editorPlan.value = plan
  }

  fun addBlock() {
    val currentBlocks = _editorBlocks.value
    val newBlock =
      TrainingBlock(
        planId = _editorPlan.value?.id ?: 0,
        orderIndex = currentBlocks.size,
        name = "New Block",
        repeatCount = 1
      )
    _editorBlocks.value = currentBlocks + EditorBlock(newBlock, emptyList())
  }

  fun updateBlock(index: Int, block: TrainingBlock) {
    val list = _editorBlocks.value.toMutableList()
    if (index in list.indices) {
      list[index] = list[index].copy(block = block)
      _editorBlocks.value = list
    }
  }

  fun removeBlock(index: Int) {
    val list = _editorBlocks.value.toMutableList()
    if (index in list.indices) {
      list.removeAt(index)
      _editorBlocks.value = list
    }
  }

  fun addSegmentToBlock(blockIndex: Int, segment: TrainingSegment) {
    val list = _editorBlocks.value.toMutableList()
    if (blockIndex in list.indices) {
      val currentBlock = list[blockIndex]
      val newSegments = currentBlock.segments + segment
      list[blockIndex] = currentBlock.copy(segments = newSegments)
      _editorBlocks.value = list
    }
  }

  fun updateSegment(blockIndex: Int, segmentIndex: Int, segment: TrainingSegment) {
    val list = _editorBlocks.value.toMutableList()
    if (blockIndex in list.indices) {
      val currentBlock = list[blockIndex]
      val segList = currentBlock.segments.toMutableList()
      if (segmentIndex in segList.indices) {
        segList[segmentIndex] = segment
        list[blockIndex] = currentBlock.copy(segments = segList)
        _editorBlocks.value = list
      }
    }
  }

  fun removeSegment(blockIndex: Int, segmentIndex: Int) {
    val list = _editorBlocks.value.toMutableList()
    if (blockIndex in list.indices) {
      val currentBlock = list[blockIndex]
      val segList = currentBlock.segments.toMutableList()
      if (segmentIndex in segList.indices) {
        segList.removeAt(segmentIndex)
        list[blockIndex] = currentBlock.copy(segments = segList)
        _editorBlocks.value = list
      }
    }
  }

  fun savePlan() {
    val plan = _editorPlan.value ?: return
    val blocks = _editorBlocks.value

    viewModelScope.launch {
      val planId =
        if (plan.id == 0L) {
          trainingDao.insertTrainingPlan(plan)
        } else {
          trainingDao.updateTrainingPlan(plan.copy(lastUpdated = System.currentTimeMillis()))
          // Clear old data
          trainingDao.deleteBlocksForPlan(plan.id)
          plan.id
        }

      blocks.forEachIndexed { bIndex, editorBlock ->
        val block = editorBlock.block.copy(planId = planId, orderIndex = bIndex)
        val blockId = trainingDao.insertBlock(block)

        val segments =
          editorBlock.segments.mapIndexed { sIndex, seg ->
            seg.copy(blockId = blockId, orderIndex = sIndex)
          }
        if (segments.isNotEmpty()) {
          trainingDao.insertSegments(segments)
        }
      }
      triggerSync()
    }
  }

  fun deletePlan(plan: TrainingPlan) {
    viewModelScope.launch {
      try {
        trainingDao.archiveAndDeletePlan(plan.id, FirebaseAuth.getInstance().currentUser?.uid)
        triggerSync()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.e("TrainingViewModel", "Failed to archive and remove training plan", e)
        Toast.makeText(getApplication(), R.string.plan_archive_failed, Toast.LENGTH_LONG).show()
      }
    }
  }

  // Removed copies stay recoverable: a JSON backup is written first, then each copy is archived.
  fun removeDuplicatePlans() {
    viewModelScope.launch {
      try {
        val plans = trainingDao.getAllPlansWithDetails().first()
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        val dir = getApplication<Application>().let { it.getExternalFilesDir(null) ?: it.filesDir }
        java.io
          .File(dir, "plans-backup-${System.currentTimeMillis()}.json")
          .writeText(com.google.gson.Gson().toJson(plans))
        var removed = 0
        groupIdenticalTrainingPlans(plans).forEach { group ->
          group.sortedWith(compareBy({ it.plan.createdAt }, { it.plan.id })).drop(1).forEach {
            if (trainingDao.archiveAndDeletePlan(it.plan.id, uid)) removed++
          }
        }
        Toast.makeText(
            getApplication(),
            getApplication<Application>().getString(R.string.duplicates_removed, removed),
            Toast.LENGTH_LONG
          )
          .show()
        triggerSync()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.e("TrainingViewModel", "Failed to remove duplicate plans", e)
        Toast.makeText(getApplication(), R.string.plan_archive_failed, Toast.LENGTH_LONG).show()
      }
    }
  }

  fun restoreArchivedPlan(archiveId: Long) {
    viewModelScope.launch {
      try {
        trainingDao.restoreArchivedPlan(archiveId)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.e("TrainingViewModel", "Failed to restore archived training plan", e)
        Toast.makeText(getApplication(), R.string.plan_restore_failed, Toast.LENGTH_LONG).show()
      }
    }
  }

  fun toggleFavorite(plan: TrainingPlan) {
    viewModelScope.launch {
      trainingDao.updateTrainingPlan(
        plan.copy(isFavorite = !plan.isFavorite, lastUpdated = System.currentTimeMillis())
      )
      triggerSync()
    }
  }

  private suspend fun triggerSync() {
    val users = userDao.getAllUsers().first()
    val lastUserId =
      getApplication<Application>()
        .getSharedPreferences("syncrow_prefs", Context.MODE_PRIVATE)
        .getLong("last_user_id", -1L)
    val activeUser =
      if (lastUserId != -1L) userDao.getUserById(lastUserId) ?: users.firstOrNull()
      else users.firstOrNull()

    activeUser?.let { cloudSyncManager.updateSyncStatus(it) }
  }

  // --- Export / Import ---

  fun sharePlan(planId: Long) {
    viewModelScope.launch { planExchange.exportPlan(planId) }
  }

  fun importPlan(uri: Uri) {
    viewModelScope.launch {
      val newPlanId = planExchange.importPlan(uri)
      if (newPlanId != null) {
        Toast.makeText(getApplication(), "Plan imported successfully!", Toast.LENGTH_SHORT).show()
        triggerSync()
      } else {
        Toast.makeText(getApplication(), "Failed to import plan.", Toast.LENGTH_SHORT).show()
      }
    }
  }

  private suspend fun seedDefaults() {
    // 1. Beginner: "The Foundation"
    createPlan(
      globalId = "seeded-plan-foundation",
      name = "Beginner: The Foundation",
      description = "Build aerobic base and stroke consistency.",
      difficulty = "Beginner",
      intensity = "Low",
      blocks =
        listOf(
          BlockData(
            "Warm-up",
            1,
            listOf(SegmentData(SegmentType.WARMUP, DurationType.TIME, 180, targetSpm = 19))
          ),
          BlockData(
            "Main Set",
            1,
            listOf(SegmentData(SegmentType.ACTIVE, DurationType.TIME, 900, targetSpm = 21))
          ),
          BlockData(
            "Cool-down",
            1,
            listOf(SegmentData(SegmentType.COOLDOWN, DurationType.TIME, 120, targetSpm = 18))
          )
        )
    )

    // 2. Beginner: "SPM Ladder"
    createPlan(
      globalId = "seeded-plan-spm-ladder",
      name = "Beginner: SPM Ladder",
      description = "Learn Gears (shifting intensity).",
      difficulty = "Beginner",
      intensity = "Medium",
      blocks =
        listOf(
          BlockData(
            "Warm-up",
            1,
            listOf(SegmentData(SegmentType.WARMUP, DurationType.TIME, 300, targetSpm = 20))
          ),
          BlockData(
            "Intervals",
            3,
            listOf(
              SegmentData(SegmentType.ACTIVE, DurationType.TIME, 120, targetSpm = 20),
              SegmentData(SegmentType.ACTIVE, DurationType.TIME, 120, targetSpm = 22),
              SegmentData(SegmentType.ACTIVE, DurationType.TIME, 60, targetSpm = 24),
              SegmentData(SegmentType.RECOVERY, DurationType.TIME, 60, targetSpm = 16)
            )
          ),
          BlockData(
            "Cool-down",
            1,
            listOf(SegmentData(SegmentType.COOLDOWN, DurationType.TIME, 180, targetSpm = 18))
          )
        )
    )

    // 3. Intermediate: "The Pyramid"
    createPlan(
      globalId = "seeded-plan-pyramid",
      name = "Intermediate: The Pyramid",
      description = "Anaerobic threshold and recovery under load.",
      difficulty = "Intermediate",
      intensity = "Hard",
      blocks =
        listOf(
          BlockData(
            "Warm-up",
            1,
            listOf(SegmentData(SegmentType.WARMUP, DurationType.TIME, 300, targetSpm = 20))
          ),
          BlockData(
            "Pyramid",
            1,
            listOf(
              SegmentData(SegmentType.ACTIVE, DurationType.TIME, 60, targetSpm = 24),
              SegmentData(SegmentType.RECOVERY, DurationType.TIME, 90),
              SegmentData(SegmentType.ACTIVE, DurationType.TIME, 120, targetSpm = 26),
              SegmentData(SegmentType.RECOVERY, DurationType.TIME, 90),
              SegmentData(SegmentType.ACTIVE, DurationType.TIME, 180, targetSpm = 28),
              SegmentData(SegmentType.RECOVERY, DurationType.TIME, 90),
              SegmentData(SegmentType.ACTIVE, DurationType.TIME, 120, targetSpm = 26),
              SegmentData(SegmentType.RECOVERY, DurationType.TIME, 90),
              SegmentData(SegmentType.ACTIVE, DurationType.TIME, 60, targetSpm = 24)
            )
          ),
          BlockData(
            "Cool-down",
            1,
            listOf(SegmentData(SegmentType.COOLDOWN, DurationType.TIME, 300, targetSpm = 18))
          )
        )
    )

    // 4. Intermediate: "Power 10s"
    createPlan(
      globalId = "seeded-plan-power-10s",
      name = "Intermediate: Power 10s",
      description = "Explosive power and leg drive.",
      difficulty = "Intermediate",
      intensity = "Hard",
      blocks =
        listOf(
          BlockData(
            "Warm-up",
            1,
            listOf(SegmentData(SegmentType.WARMUP, DurationType.TIME, 600, targetSpm = 20))
          ),
          BlockData(
            "Main Set",
            10,
            listOf(
              SegmentData(
                SegmentType.ACTIVE,
                DurationType.TIME,
                20,
                targetSpm = 30
              ), // Power 10 approx
              SegmentData(
                SegmentType.ACTIVE,
                DurationType.TIME,
                100,
                targetSpm = 18
              ) // Active Recovery
            )
          )
        )
    )

    // 5. Advanced: "2K Simulator"
    createPlan(
      globalId = "seeded-plan-2k-sim",
      name = "Advanced: 2K Simulator",
      description = "High-intensity endurance and mental toughness.",
      difficulty = "Advanced",
      intensity = "Hard",
      blocks =
        listOf(
          BlockData(
            "Warm-up",
            1,
            listOf(
              SegmentData(SegmentType.WARMUP, DurationType.TIME, 600, targetSpm = 20),
              SegmentData(SegmentType.ACTIVE, DurationType.TIME, 30, targetSpm = 30),
              SegmentData(SegmentType.RECOVERY, DurationType.TIME, 30),
              SegmentData(SegmentType.ACTIVE, DurationType.TIME, 30, targetSpm = 30),
              SegmentData(SegmentType.RECOVERY, DurationType.TIME, 30),
              SegmentData(SegmentType.ACTIVE, DurationType.TIME, 30, targetSpm = 30),
              SegmentData(SegmentType.RECOVERY, DurationType.TIME, 30)
            )
          ),
          BlockData(
            "Main Set",
            4,
            listOf(
              SegmentData(
                SegmentType.ACTIVE,
                DurationType.DISTANCE,
                500,
                targetSpm = 30,
                targetPace = 115
              ), // 1:55
              SegmentData(SegmentType.RECOVERY, DurationType.TIME, 120)
            )
          ),
          BlockData(
            "Cool-down",
            1,
            listOf(SegmentData(SegmentType.COOLDOWN, DurationType.TIME, 600, targetSpm = 18))
          )
        )
    )
  }

  private suspend fun createPlan(
    globalId: String? = null,
    name: String,
    description: String,
    difficulty: String,
    intensity: String,
    blocks: List<BlockData>
  ) {
    val plan =
      TrainingPlan(
        globalId = globalId ?: java.util.UUID.randomUUID().toString(),
        name = name,
        description = description,
        difficulty = difficulty,
        intensity = intensity
      )
    val planId = trainingDao.insertTrainingPlan(plan)

    blocks.forEachIndexed { bIndex, blockData ->
      val block =
        TrainingBlock(
          planId = planId,
          orderIndex = bIndex,
          name = blockData.name,
          repeatCount = blockData.repeatCount
        )
      val blockId = trainingDao.insertBlock(block)

      val segments =
        blockData.segments.mapIndexed { sIndex, segData ->
          TrainingSegment(
            blockId = blockId,
            orderIndex = sIndex,
            segmentType = segData.type.name,
            durationType = segData.durationType.name,
            durationValue = segData.durationValue,
            targetSpm = segData.targetSpm,
            targetWatts = segData.targetWatts,
            targetPace = segData.targetPace,
            targetHr = segData.targetHr
          )
        }
      trainingDao.insertSegments(segments)
    }
  }

  class Factory(
    private val application: Application,
    private val trainingDao: TrainingDao,
    private val userDao: UserDao,
    private val cloudSyncManager: CloudSyncManager
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
      TrainingViewModel(application, trainingDao, userDao, cloudSyncManager) as T
  }
}

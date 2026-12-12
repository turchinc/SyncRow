package com.syncrow.ui.training

import com.syncrow.data.db.TrainingBlock
import com.syncrow.data.db.TrainingBlockWithSegments
import com.syncrow.data.db.TrainingPlan
import com.syncrow.data.db.TrainingPlanWithBlocks
import com.syncrow.data.db.TrainingSegment
import com.syncrow.data.db.groupIdenticalTrainingPlans
import org.junit.Assert.assertEquals
import org.junit.Test

class IdenticalPlansTest {
  private fun plan(id: Long, watts: Int? = 100, favorite: Boolean = false): TrainingPlanWithBlocks {
    val plan =
      TrainingPlan(
        id = id,
        globalId = "id-$id",
        name = "Plan",
        description = "Description",
        difficulty = "Beginner",
        intensity = "Easy",
        isFavorite = favorite,
        createdAt = id,
        lastUpdated = id
      )
    val block = TrainingBlock(id = id, planId = id, orderIndex = 0, name = "Main")
    val segment =
      TrainingSegment(
        id = id,
        blockId = id,
        orderIndex = 0,
        segmentType = "ACTIVE",
        durationType = "TIME",
        durationValue = 60,
        targetWatts = watts
      )
    return TrainingPlanWithBlocks(plan, listOf(TrainingBlockWithSegments(block, listOf(segment))))
  }

  @Test
  fun groupsContentIdenticalPlansWithoutDiscardingCopies() {
    val first = plan(1)
    val second = plan(2)
    val groups = groupIdenticalTrainingPlans(listOf(first, second))
    assertEquals(1, groups.size)
    assertEquals(listOf(first, second), groups.single())
  }

  @Test
  fun keepsPlansWithDifferentSegmentsOrFavoritesSeparate() {
    val groups =
      groupIdenticalTrainingPlans(listOf(plan(1), plan(2, watts = 101), plan(3, favorite = true)))
    assertEquals(3, groups.size)
  }

  @Test
  fun keepsPlansWithDifferentDescriptionsOrBlockRepeatsSeparate() {
    val original = plan(1)
    val differentDescription = plan(2).let { it.copy(plan = it.plan.copy(description = "Changed")) }
    val differentRepeats =
      plan(3).let {
        it.copy(
          blocks =
            listOf(
              it.blocks.single().let { block ->
                block.copy(block = block.block.copy(repeatCount = 2))
              }
            )
        )
      }
    assertEquals(
      3,
      groupIdenticalTrainingPlans(listOf(original, differentDescription, differentRepeats)).size
    )
  }
}

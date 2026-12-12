package com.syncrow.data.db

private data class PlanContent(
  val plan: TrainingPlan,
  val blocks: List<Pair<TrainingBlock, List<TrainingSegment>>>
)

private fun planContent(detail: TrainingPlanWithBlocks): PlanContent =
  PlanContent(
    detail.plan.copy(id = 0, globalId = "", createdAt = 0, lastUpdated = 0),
    detail.blocks
      .sortedBy { it.block.orderIndex }
      .map { block ->
        block.block.copy(id = 0, planId = 0) to
          block.segments.sortedBy { it.orderIndex }.map { it.copy(id = 0, blockId = 0) }
      }
  )

fun sameTrainingPlanContent(
  first: TrainingPlanWithBlocks,
  second: TrainingPlanWithBlocks
): Boolean = planContent(first) == planContent(second)

fun groupIdenticalTrainingPlans(
  plans: List<TrainingPlanWithBlocks>
): List<List<TrainingPlanWithBlocks>> = plans.groupBy(::planContent).values.toList()

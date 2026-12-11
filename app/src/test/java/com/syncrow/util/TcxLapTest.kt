package com.syncrow.util

import com.syncrow.data.db.MetricPoint
import com.syncrow.data.db.WorkoutSplit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TcxLapTest {
  private fun point(time: Long) = MetricPoint(0, 1, time, 0, 0, 0, 0, 0)

  private fun split(index: Int, start: Long, end: Long) =
    WorkoutSplit(0, 1, index, start, end, 0, 0, 0, 0, 0, 0)

  @Test
  fun restoredOrIncompleteSplitTimesFallBackToWorkoutLap() {
    val restored = listOf(split(1, 0, 0), split(2, 0, 0))
    assertFalse(hasExportableSplitTimes(restored))
    assertFalse(hasExportableSplitTimes(listOf(split(1, 1000, 2000), restored[0])))
    assertFalse(hasExportableSplitTimes(listOf(split(1, 2000, 1000))))
    assertFalse(hasExportableSplitTimes(emptyList()))
    assertTrue(hasExportableSplitTimes(listOf(split(1, 1000, 2000), split(2, 2000, 2000))))
  }

  @Test
  fun assignsEveryPointOnceAcrossBoundariesGapsAndEmptyLaps() {
    val splits = listOf(split(1, 10, 20), split(2, 20, 30), split(3, 40, 50), split(4, 60, 70))
    val points = listOf(0L, 10L, 20L, 21L, 30L, 35L, 50L, 80L).map(::point)
    val result = partitionPointsIntoLaps(points, splits)
    assertEquals(
      listOf(listOf(0L, 10L, 20L), listOf(21L, 30L), listOf(35L, 50L), listOf(80L)),
      result.map { lap -> lap.map { it.timestamp } }
    )
    assertEquals(points, result.flatten())
  }

  @Test
  fun keepsEmptyLapsAndSortsPoints() {
    val result =
      partitionPointsIntoLaps(
        listOf(point(30), point(0)),
        listOf(split(1, 0, 10), split(2, 11, 20), split(3, 21, 30))
      )
    assertEquals(
      listOf(listOf(0L), emptyList<Long>(), listOf(30L)),
      result.map { lap -> lap.map { it.timestamp } }
    )
  }
}

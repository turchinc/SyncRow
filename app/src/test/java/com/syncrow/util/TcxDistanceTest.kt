package com.syncrow.util

import com.syncrow.data.db.MetricPoint
import org.junit.Assert.assertEquals
import org.junit.Test

class TcxDistanceTest {
  private fun points(vararg distances: Int) =
    distances.mapIndexed { index, distance ->
      MetricPoint(
        workoutId = 1,
        timestamp = index * 1000L,
        power = 100,
        pace = 120,
        strokeRate = 25,
        distance = distance,
        heartRate = 140
      )
    }

  @Test
  fun removesReportedSpikeWithoutDoubleCounting() {
    val original = points(0, 5887, 0, 2, 100, 5005)
    val corrected = sanitizeTrackDistances(original, 5005)

    assertEquals(listOf(0, 0, 0, 2, 100, 5005), corrected.map { it.distance })
    assertEquals(5005, corrected.zipWithNext().sumOf { (a, b) -> b.distance - a.distance })
    assertEquals(5887, original[1].distance)
    assertEquals(original[1].copy(distance = 0), corrected[1])
  }

  @Test
  fun removesTransientSpikeBelowSavedTotal() {
    val original = points(0, 4000, 0, 1, 2, 5005)
    assertEquals(
      listOf(0, 0, 0, 1, 2, 5005),
      sanitizeTrackDistances(original, 5005).map { it.distance }
    )
  }

  @Test
  fun preservesValidStartsResetsAndUnconfirmedJumps() {
    val start = points(200, 201, 202)
    assertEquals(start, sanitizeTrackDistances(start, 500))
    val reset = points(0, 1, 2, 0, 1, 3)
    assertEquals(listOf(0, 1, 2, 2, 2, 3), sanitizeTrackDistances(reset, 500).map { it.distance })
    val unconfirmed = points(0, 4000, 4001, 5005)
    assertEquals(unconfirmed, sanitizeTrackDistances(unconfirmed, 5005))
  }

  @Test
  fun preservesLargeChangesAcrossLongRecordingGaps() {
    val original =
      points(0, 4000, 0).mapIndexed { index, point -> point.copy(timestamp = index * 300_000L) }
    assertEquals(listOf(0, 4000, 4000), sanitizeTrackDistances(original, 5005).map { it.distance })
  }

  @Test
  fun preservesNormalDistancesAndLongGaps() {
    val original = points(0, 5, 5, 1800, 5005)
    assertEquals(original, sanitizeTrackDistances(original, 5005))
  }

  @Test
  fun handlesDropsTerminalSpikesAndInvalidReadings() {
    val original = points(-1, 10, 20, 15, 30, 9000)
    assertEquals(
      listOf(0, 10, 20, 20, 30, 30),
      sanitizeTrackDistances(original, 500).map { it.distance }
    )
    assertEquals(emptyList<MetricPoint>(), sanitizeTrackDistances(emptyList(), 500))
    assertEquals(listOf(0), sanitizeTrackDistances(points(20), -1).map { it.distance })
  }
}

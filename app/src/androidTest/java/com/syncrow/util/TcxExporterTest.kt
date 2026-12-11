package com.syncrow.util

import android.util.Xml
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.syncrow.data.db.MetricPoint
import com.syncrow.data.db.Workout
import com.syncrow.data.db.WorkoutSplit
import java.io.StringReader
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser

@RunWith(AndroidJUnit4::class)
class TcxExporterTest {
  @Test
  fun exportsMonotonicDistancesWithAndWithoutSplits() {
    val distances = listOf(0, 4000, 0, 10, 5005)
    val points =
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
    val workout = Workout(userId = 1, startTime = 1000, totalDistanceMeters = 5005)
    val splits = listOf(split(1, 1000, 2000, 0), split(2, 2000, 4000, 5005))
    val exporter = TcxExporter(ApplicationProvider.getApplicationContext())

    assertEquals(listOf(0, 0, 0, 10, 5005), trackDistances(exporter.generateTcx(workout, points)))
    assertEquals(
      listOf(0, 0, 0, 10, 5005),
      trackDistances(exporter.generateTcx(workout, points, splits))
    )
  }

  @Test
  fun restoredWorkoutUsesItsOwnStartAndTotalsInsteadOfUnknownSplitTimes() {
    val workout =
      Workout(
        userId = 1,
        startTime = 1_700_000_000_000L,
        totalDistanceMeters = 5005,
        totalSeconds = 1394
      )
    val splits = listOf(split(1, 0, 0, 2500), split(2, 0, 0, 2505))
    val tcx =
      TcxExporter(ApplicationProvider.getApplicationContext())
        .generateTcx(workout, emptyList(), splits)
    val parser = Xml.newPullParser()
    parser.setInput(StringReader(tcx))
    var laps = 0
    val values = mutableMapOf<String, String>()
    while (parser.next() != XmlPullParser.END_DOCUMENT) {
      if (parser.eventType == XmlPullParser.START_TAG) {
        when (parser.name) {
          "Lap" -> {
            laps++
            values["StartTime"] = parser.getAttributeValue(null, "StartTime")
          }
          "TotalTimeSeconds",
          "DistanceMeters" -> values[parser.name] = parser.nextText()
          "Track" -> throw AssertionError("Restored workout must not contain an empty track")
        }
      }
    }
    assertEquals(1, laps)
    assertEquals("2023-11-14T22:13:20Z", values["StartTime"])
    assertEquals("1394", values["TotalTimeSeconds"])
    assertEquals("5005", values["DistanceMeters"])
  }

  @Test
  fun exportsEmptyLapsAndPointsOutsideSplitRanges() {
    val points =
      listOf(0L, 1000L, 2000L, 4000L, 7000L).mapIndexed { index, timestamp ->
        MetricPoint(0, 1, timestamp, 100, 120, 25, index * 10, 140)
      }
    val workout = Workout(userId = 1, startTime = 0, totalDistanceMeters = 40)
    val splits = listOf(split(1, 1000, 2000, 20), split(2, 3000, 3500, 0), split(3, 5000, 6000, 20))
    val tcx =
      TcxExporter(ApplicationProvider.getApplicationContext()).generateTcx(workout, points, splits)
    assertEquals(listOf(0, 10, 20, 30, 40), trackDistances(tcx))
    val parser = Xml.newPullParser()
    parser.setInput(StringReader(tcx))
    var laps = 0
    while (parser.next() != XmlPullParser.END_DOCUMENT) {
      if (parser.eventType == XmlPullParser.START_TAG && parser.name == "Lap") laps++
    }
    assertEquals(3, laps)
  }

  private fun split(index: Int, start: Long, end: Long, distance: Int) =
    WorkoutSplit(
      workoutId = 1,
      splitIndex = index,
      startTime = start,
      endTime = end,
      distanceMeters = distance,
      durationSeconds = 2,
      avgPace = 120,
      avgPower = 100,
      avgHeartRate = 140,
      avgStrokeRate = 25
    )

  private fun trackDistances(tcx: String): List<Int> {
    val parser = Xml.newPullParser()
    parser.setInput(StringReader(tcx))
    val distances = mutableListOf<Int>()
    var inTrackpoint = false
    while (parser.next() != XmlPullParser.END_DOCUMENT) {
      if (parser.eventType == XmlPullParser.START_TAG) {
        if (parser.name == "Trackpoint") inTrackpoint = true
        if (inTrackpoint && parser.name == "DistanceMeters")
          distances.add(parser.nextText().toInt())
      } else if (parser.eventType == XmlPullParser.END_TAG && parser.name == "Trackpoint") {
        inTrackpoint = false
      }
    }
    return distances
  }
}

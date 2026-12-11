package com.syncrow.util

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.util.Xml
import androidx.core.content.FileProvider
import com.syncrow.R
import com.syncrow.data.db.MetricPoint
import com.syncrow.data.db.Workout
import com.syncrow.data.db.WorkoutSplit
import java.io.File
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.*
import org.xmlpull.v1.XmlSerializer

class TcxExporter(private val context: Context) {

  fun exportWorkout(workout: Workout, points: List<MetricPoint>) {
    val tcxString = generateTcx(workout, points)

    val fileDateFormat = SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault())
    val dateStr = fileDateFormat.format(Date(workout.startTime))
    val fileName = "SyncRow_$dateStr.tcx"

    val file = File(context.cacheDir, fileName)
    file.writeText(tcxString)

    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    val intent =
      Intent(Intent.ACTION_SEND).apply {
        type = "text/xml"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, fileName)
        putExtra(Intent.EXTRA_TITLE, fileName)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        clipData = ClipData.newRawUri(null, uri)
      }

    val chooserTitle = context.getString(R.string.btn_export_tcx)
    val chooser = Intent.createChooser(intent, chooserTitle)
    chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(chooser)
  }

  fun generateTcx(
    workout: Workout,
    points: List<MetricPoint>,
    splits: List<WorkoutSplit> = emptyList()
  ): String {
    val exportPoints = sanitizeTrackDistances(points, workout.totalDistanceMeters)
    val isoFormat =
      SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
      }
    val startTimeStr = isoFormat.format(Date(workout.startTime))

    val writer = StringWriter()
    val serializer = Xml.newSerializer()

    try {
      serializer.setOutput(writer)
      serializer.startDocument("UTF-8", true)
      // makes the XML human-readable
      serializer.setFeature("http://xmlpull.org/v1/doc/features.html#indent-output", true)

      serializer.startTag(null, "TrainingCenterDatabase")
      serializer.attribute(
        null,
        "xmlns",
        "http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2"
      )

      serializer.startTag(null, "Activities")
      serializer.startTag(null, "Activity")
      serializer.attribute(null, "Sport", "Rowing")

      serializer.tag("Id", startTimeStr)

      var lastExportedDistance = 0
      fun writePoint(point: MetricPoint) {
        lastExportedDistance = maxOf(lastExportedDistance, point.distance)
        writeTrackpoint(serializer, point.copy(distance = lastExportedDistance), isoFormat)
      }

      if (hasExportableSplitTimes(splits)) {
        val orderedSplits = splits.sortedBy { it.startTime }
        val lapPoints = partitionPointsIntoLaps(exportPoints, orderedSplits)
        orderedSplits.forEachIndexed { index, split ->
          val splitPoints = lapPoints[index]
          serializer.startTag(null, "Lap")
          val startTime =
            minOf(split.startTime, splitPoints.firstOrNull()?.timestamp ?: split.startTime)
          serializer.attribute(null, "StartTime", isoFormat.format(Date(startTime)))

          serializer.tag("TotalTimeSeconds", split.durationSeconds.toString())
          serializer.tag("DistanceMeters", split.distanceMeters.toString())
          if (split.avgHeartRate > 0) {
            serializer.startTag(null, "AverageHeartRateBpm")
            serializer.tag("Value", split.avgHeartRate.toString())
            serializer.endTag(null, "AverageHeartRateBpm")
          }
          serializer.tag("Intensity", "Active")
          serializer.tag("TriggerMethod", "Manual")

          if (splitPoints.isNotEmpty()) {
            serializer.startTag(null, "Track")
            splitPoints.forEach { point -> writePoint(point) }
            serializer.endTag(null, "Track")
          }
          serializer.endTag(null, "Lap")
        }
      } else {
        // Fallback: Single Lap
        serializer.startTag(null, "Lap")
        serializer.attribute(null, "StartTime", startTimeStr)

        serializer.tag("TotalTimeSeconds", workout.totalSeconds.toString())
        serializer.tag("DistanceMeters", workout.totalDistanceMeters.toString())
        serializer.tag("Intensity", "Active")
        serializer.tag("TriggerMethod", "Manual")

        if (exportPoints.isNotEmpty()) {
          serializer.startTag(null, "Track")
          exportPoints.forEach { point -> writePoint(point) }
          serializer.endTag(null, "Track")
        }
        serializer.endTag(null, "Lap")
      }

      serializer.tag("Notes", workout.notes ?: "SyncRow Virtual Row")

      serializer.endTag(null, "Activity")
      serializer.endTag(null, "Activities")
      serializer.endTag(null, "TrainingCenterDatabase")
      serializer.endDocument()

      return writer.toString()
    } catch (e: Exception) {
      e.printStackTrace()
      return ""
    }
  }

  private fun writeTrackpoint(
    serializer: XmlSerializer,
    point: MetricPoint,
    isoFormat: SimpleDateFormat
  ) {
    serializer.startTag(null, "Trackpoint")
    serializer.tag("Time", isoFormat.format(Date(point.timestamp)))
    serializer.tag("DistanceMeters", point.distance.toString())

    if (point.heartRate > 0) {
      serializer.startTag(null, "HeartRateBpm")
      serializer.tag("Value", point.heartRate.toString())
      serializer.endTag(null, "HeartRateBpm")
    }

    serializer.tag("Cadence", point.strokeRate.toString())

    // Garmin TPX Extensions for Watts/Power
    serializer.startTag(null, "Extensions")
    serializer.startTag(null, "TPX")
    serializer.attribute(null, "xmlns", "http://www.garmin.com/xmlschemas/ActivityExtension/v2")
    serializer.tag("Watts", point.power.toString())
    serializer.endTag(null, "TPX")
    serializer.endTag(null, "Extensions")

    serializer.endTag(null, "Trackpoint")
  }

  private fun XmlSerializer.tag(name: String, text: String) {
    startTag(null, name)
    text(text)
    endTag(null, name)
  }
}

internal fun hasExportableSplitTimes(splits: List<WorkoutSplit>): Boolean =
  splits.isNotEmpty() && splits.all { it.startTime > 0L && it.endTime >= it.startTime }

internal fun partitionPointsIntoLaps(
  points: List<MetricPoint>,
  splits: List<WorkoutSplit>
): List<List<MetricPoint>> {
  require(splits.isNotEmpty())
  val laps = List(splits.size) { mutableListOf<MetricPoint>() }
  var lap = 0
  for (point in points.sortedBy { it.timestamp }) {
    while (lap < splits.lastIndex && point.timestamp > splits[lap].endTime) {
      lap++
    }
    laps[lap].add(point)
  }
  return laps
}

internal fun sanitizeTrackDistances(
  points: List<MetricPoint>,
  totalDistance: Int
): List<MetricPoint> {
  var lastDistance = 0
  var lastAccepted: MetricPoint? = null
  val upperBound = totalDistance.coerceAtLeast(0)
  return points.mapIndexed { index, point ->
    val previous = lastAccepted
    val next = points.getOrNull(index + 1)
    val spike =
      previous != null &&
        next != null &&
        next.distance >= 0 &&
        previous.timestamp < point.timestamp &&
        point.timestamp < next.timestamp &&
        implausibleDistanceChange(previous, point) &&
        implausibleDistanceChange(next, point)
    // Cumulative distance cannot decrease or exceed the saved workout total.
    if (!spike && point.distance in lastDistance..upperBound) {
      lastDistance = point.distance
      lastAccepted = point
      point
    } else {
      point.copy(distance = lastDistance)
    }
  }
}

private fun implausibleDistanceChange(from: MetricPoint, peak: MetricPoint): Boolean {
  val elapsedMillis =
    if (from.timestamp < peak.timestamp) peak.timestamp - from.timestamp
    else from.timestamp - peak.timestamp
  if (elapsedMillis <= 0) return false
  val rise = peak.distance.toLong() - from.distance.toLong()
  // Require a large excursion in both directions, with generous time and distance allowances.
  return rise > 50.0 + elapsedMillis * 0.02
}

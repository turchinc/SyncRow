package com.syncrow.hal.ble

import com.syncrow.hal.RowerMetrics
import org.junit.Assert.assertEquals
import org.junit.Test

class FtmsRowerDataParserTest {
  private val parser = FtmsRowerDataParser()
  private val activeFrame = bytes(0x2C, 0x02, 48, 10, 0, 0x88, 0x13, 0, 120, 0, 180, 0, 145)

  @Test
  fun newSessionDoesNotInheritPreviousMetrics() {
    val partialFrame = bytes(0x01, 0)

    assertEquals(RowerMetrics(180, 120, 24, 5000, 145), parser.parse(activeFrame, false))
    assertEquals(RowerMetrics(180, 120, 24, 5000, 145), parser.parse(partialFrame, false))
    assertEquals(RowerMetrics(0, 0, 0, 0, 0), FtmsRowerDataParser().parse(partialFrame, false))
  }

  @Test
  fun ignoresUnavailableReadingsAndKeepsFieldAlignment() {
    parser.parse(activeFrame, false)

    val unavailableFrame =
      bytes(0x2C, 0x02, 0xFF, 10, 0, 0xFF, 0xFF, 0xFF, 110, 0, 0xFF, 0x7F, 0xFF)
    val noHeartRateFrame = bytes(0x01, 0x02, 0)

    val expected = RowerMetrics(180, 110, 24, 5000, 145)
    assertEquals(expected, parser.parse(unavailableFrame, false))
    assertEquals(expected, parser.parse(noHeartRateFrame, false))
  }

  @Test
  fun unavailablePaceClearsWattsAndPaceUntilValidPaceReturns() {
    assertEquals(202, parser.parse(activeFrame, true).power)

    val stopped = parser.parse(bytes(0x09, 0, 0xFF, 0xFF), true)
    assertEquals(RowerMetrics(0, 0, 24, 5000, 145), stopped)
    assertEquals(stopped, parser.parse(bytes(0x01, 0), true))
    assertEquals(202, parser.parse(bytes(0x09, 0, 120, 0), true).power)
  }

  @Test
  fun zeroStrokeRateClearsPaceAndPowerWhenPaceIsOmitted() {
    parser.parse(activeFrame, true)

    assertEquals(RowerMetrics(0, 0, 0, 5000, 145), parser.parse(bytes(0, 0, 0, 10, 0), true))
  }

  @Test
  fun idleReadingsOverrideReportedPowerAndPreserveSignedPowerWhenActive() {
    parser.parse(activeFrame, false)

    assertEquals(-10, parser.parse(bytes(0x21, 0, 0xF6, 0xFF), false).power)
    assertEquals(
      RowerMetrics(0, 0, 24, 5000, 145),
      parser.parse(bytes(0x29, 0, 0xFF, 0xFF, 180, 0), false)
    )
  }

  @Test
  fun reportedZeroPowerStillFallsBackToConcept2WattsWhenActive() {
    assertEquals(202, parser.parse(bytes(0x29, 0, 120, 0, 0, 0), false).power)
  }

  private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
}

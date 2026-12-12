package com.syncrow.data

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakePrefs : SharedPreferences {
  val map = mutableMapOf<String, Any?>()

  override fun getAll(): MutableMap<String, *> = map

  override fun getString(key: String, defValue: String?) = map[key] as String? ?: defValue

  override fun getStringSet(key: String, defValues: MutableSet<String>?) = defValues

  override fun getInt(key: String, defValue: Int) = map[key] as Int? ?: defValue

  override fun getLong(key: String, defValue: Long) = map[key] as Long? ?: defValue

  override fun getFloat(key: String, defValue: Float) = map[key] as Float? ?: defValue

  override fun getBoolean(key: String, defValue: Boolean) = map[key] as Boolean? ?: defValue

  override fun contains(key: String) = map.containsKey(key)

  override fun registerOnSharedPreferenceChangeListener(
    l: SharedPreferences.OnSharedPreferenceChangeListener?
  ) {}

  override fun unregisterOnSharedPreferenceChangeListener(
    l: SharedPreferences.OnSharedPreferenceChangeListener?
  ) {}

  override fun edit(): SharedPreferences.Editor =
    object : SharedPreferences.Editor {
      override fun putString(k: String, v: String?) = apply { map[k] = v }

      override fun putStringSet(k: String, v: MutableSet<String>?) = apply { map[k] = v }

      override fun putInt(k: String, v: Int) = apply { map[k] = v }

      override fun putLong(k: String, v: Long) = apply { map[k] = v }

      override fun putFloat(k: String, v: Float) = apply { map[k] = v }

      override fun putBoolean(k: String, v: Boolean) = apply { map[k] = v }

      override fun remove(k: String) = apply { map.remove(k) }

      override fun clear() = apply { map.clear() }

      override fun commit() = true

      override fun apply() {}
    }
}

private class FakeSink : AnalyticsSink {
  var collection: Boolean? = null
  var resets = 0
  val events = mutableListOf<Pair<String, Map<String, String>>>()

  override fun setCollectionEnabled(enabled: Boolean) {
    collection = enabled
  }

  override fun resetData() {
    resets++
  }

  override fun logEvent(name: String, params: Map<String, String>) {
    events += name to params
  }
}

class AnalyticsConsentTest {
  @Test
  fun defaultIsOffAndNothingIsLogged() {
    val sink = FakeSink()
    val c = AnalyticsConsent(FakePrefs(), sink, "0.9.7")
    c.applyStored()
    c.logDeviceSelected("rower", "Concept2 PM5")
    assertFalse(c.decided.value)
    assertFalse(c.enabled.value)
    assertEquals(false, sink.collection)
    assertTrue(sink.events.isEmpty())
  }

  @Test
  fun eventsOnlyAfterConsentAndStopAfterOptOut() {
    val sink = FakeSink()
    val c = AnalyticsConsent(FakePrefs(), sink, "0.9.7")
    c.setConsent(true)
    c.logDeviceSelected("hrm", "Polar H10")
    assertEquals(true, sink.collection)
    assertEquals(
      listOf(
        AnalyticsConsent.EVENT_DEVICE to
          mapOf("device_type" to "hrm", "model" to "Polar H10", "app_version" to "0.9.7")
      ),
      sink.events
    )
    c.setConsent(false)
    c.logDeviceSelected("hrm", "Polar H10")
    assertEquals(false, sink.collection)
    assertEquals(1, sink.resets)
    assertEquals(1, sink.events.size)
  }

  @Test
  fun storedChoiceIsAppliedAtStartup() {
    val prefs = FakePrefs()
    AnalyticsConsent(prefs, FakeSink(), "0.9.7").setConsent(true)
    val sink = FakeSink()
    val c = AnalyticsConsent(prefs, sink, "0.9.7")
    c.applyStored()
    assertTrue(c.decided.value)
    assertEquals(true, sink.collection)
  }

  @Test
  fun deviceNamesLoseAddressesAndSerials() {
    assertEquals("Polar H10", AnalyticsConsent.sanitizeDeviceName("Polar H10 A1B2C3D4"))
    assertEquals("PM5", AnalyticsConsent.sanitizeDeviceName("PM5 430012345 AA:BB:CC:DD:EE:FF"))
    assertNull(AnalyticsConsent.sanitizeDeviceName("Unknown Device"))
    assertNull(AnalyticsConsent.sanitizeDeviceName("AA:BB:CC:DD:EE:FF"))
  }
}

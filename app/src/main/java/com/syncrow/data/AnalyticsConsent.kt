package com.syncrow.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.google.firebase.analytics.FirebaseAnalytics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface AnalyticsSink {
  fun setCollectionEnabled(enabled: Boolean)

  fun resetData()

  fun logEvent(name: String, params: Map<String, String>)
}

class FirebaseAnalyticsSink(context: Context) : AnalyticsSink {
  private val analytics = FirebaseAnalytics.getInstance(context)

  override fun setCollectionEnabled(enabled: Boolean) =
    analytics.setAnalyticsCollectionEnabled(enabled)

  override fun resetData() = analytics.resetAnalyticsData()

  override fun logEvent(name: String, params: Map<String, String>) {
    val bundle = android.os.Bundle()
    params.forEach { (k, v) -> bundle.putString(k, v) }
    analytics.logEvent(name, bundle)
  }
}

/**
 * Opt-in community stats. Nothing is collected until the user agrees; turning it off disables
 * collection and resets the analytics data held for this installation. Only device model names and
 * the app version are sent, never addresses, health, workout or account data.
 */
class AnalyticsConsent(
  private val prefs: SharedPreferences,
  private val sink: AnalyticsSink,
  private val appVersion: String
) {
  private val _decided = MutableStateFlow(prefs.contains(KEY))
  val decided: StateFlow<Boolean> = _decided.asStateFlow()

  private val _enabled = MutableStateFlow(prefs.getBoolean(KEY, false))
  val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

  // Applies the stored choice at startup; defaults to off.
  fun applyStored() {
    sink.setCollectionEnabled(_enabled.value)
  }

  fun setConsent(enabled: Boolean) {
    prefs.edit { putBoolean(KEY, enabled) }
    _decided.value = true
    _enabled.value = enabled
    sink.setCollectionEnabled(enabled)
    if (!enabled) sink.resetData()
  }

  fun logDeviceSelected(kind: String, rawName: String?) {
    if (!_enabled.value) return
    val model = sanitizeDeviceName(rawName) ?: return
    sink.logEvent(
      EVENT_DEVICE,
      mapOf("device_type" to kind, "model" to model, "app_version" to appVersion)
    )
  }

  companion object {
    const val KEY = "analytics_consent"
    const val EVENT_DEVICE = "device_selected"
    private val MAC = Regex("([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}")
    private val SERIAL = Regex("^[0-9A-Fa-f]{6,}$|.*\\d{5,}.*")

    // Drops addresses and serial-like tokens that could identify one physical device.
    fun sanitizeDeviceName(raw: String?): String? {
      if (raw.isNullOrBlank() || raw == "Unknown Device") return null
      val cleaned =
        raw
          .replace(MAC, " ")
          .split(Regex("\\s+"))
          .filter { it.isNotBlank() && !SERIAL.matches(it) }
          .joinToString(" ")
          .take(40)
          .trim()
      return cleaned.ifBlank { null }
    }

    fun create(context: Context, appVersion: String) =
      AnalyticsConsent(
        context.getSharedPreferences("syncrow_prefs", Context.MODE_PRIVATE),
        FirebaseAnalyticsSink(context),
        appVersion
      )
  }
}

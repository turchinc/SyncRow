package com.syncrow.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import com.syncrow.R
import com.syncrow.data.AnalyticsConsent

@Composable
fun AnalyticsConsentDialog(consent: AnalyticsConsent) {
  val decided by consent.decided.collectAsState()
  if (decided) return
  AlertDialog(
    onDismissRequest = { consent.setConsent(false) },
    title = { Text(stringResource(R.string.analytics_title)) },
    text = { Text(stringResource(R.string.analytics_prompt)) },
    confirmButton = {
      Button(onClick = { consent.setConsent(true) }) {
        Text(stringResource(R.string.analytics_yes))
      }
    },
    dismissButton = {
      TextButton(onClick = { consent.setConsent(false) }) {
        Text(stringResource(R.string.analytics_no))
      }
    }
  )
}

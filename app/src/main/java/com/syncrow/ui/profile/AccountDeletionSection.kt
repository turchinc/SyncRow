package com.syncrow.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.syncrow.R

data class AccountDeletionProfile(val id: Long, val name: String)

data class AccountDeletionTarget(
  val uid: String,
  val accountLabel: String?,
  val isAnonymous: Boolean,
  val profiles: List<AccountDeletionProfile>
)

enum class AccountDeletionUiStatus {
  NONE,
  IN_PROGRESS,
  NOT_FOUND,
  FAILED,
  COMPLETE
}

@Composable
fun AccountDeletionSection(
  available: Boolean,
  target: AccountDeletionTarget?,
  hasPendingReceipt: Boolean,
  busy: Boolean,
  status: AccountDeletionUiStatus,
  workoutActive: Boolean = false,
  accountLinking: Boolean = false,
  onDelete: (AccountDeletionTarget) -> Unit,
  onCheckStatus: () -> Unit
) {
  var confirmation by remember(target) { mutableStateOf<AccountDeletionTarget?>(null) }

  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(
      stringResource(R.string.account_deletion_title),
      style = MaterialTheme.typography.titleMedium,
      color = MaterialTheme.colorScheme.error
    )
    Text(stringResource(R.string.account_deletion_intro))

    if (!available) {
      Text(stringResource(R.string.account_deletion_unavailable))
    } else if (target == null && !hasPendingReceipt) {
      Text(stringResource(R.string.account_deletion_no_account))
    }
    if (available && workoutActive) Text(stringResource(R.string.account_deletion_finish_workout))
    if (available && accountLinking) Text(stringResource(R.string.cloud_checking_data))

    val statusText =
      when {
        busy -> R.string.account_deletion_working
        status == AccountDeletionUiStatus.IN_PROGRESS -> R.string.account_deletion_in_progress
        status == AccountDeletionUiStatus.NOT_FOUND -> R.string.account_deletion_not_found
        status == AccountDeletionUiStatus.FAILED -> R.string.account_deletion_failed
        status == AccountDeletionUiStatus.COMPLETE -> R.string.account_deletion_complete
        hasPendingReceipt -> R.string.account_deletion_pending
        else -> null
      }
    if (statusText != null) Text(stringResource(statusText))
    if (hasPendingReceipt && target == null && status == AccountDeletionUiStatus.NOT_FOUND) {
      Text(stringResource(R.string.account_deletion_identity_unavailable))
    }

    OutlinedButton(
      onClick = { confirmation = target },
      enabled =
        available &&
          target != null &&
          !busy &&
          !workoutActive &&
          !accountLinking &&
          status != AccountDeletionUiStatus.COMPLETE,
      modifier = Modifier.fillMaxWidth(),
      colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
    ) {
      Text(stringResource(R.string.account_deletion_button))
    }
    if (hasPendingReceipt) {
      OutlinedButton(
        onClick = onCheckStatus,
        enabled = available && !busy && !workoutActive && !accountLinking,
        modifier = Modifier.fillMaxWidth()
      ) {
        Text(stringResource(R.string.account_deletion_check_status))
      }
    }
  }

  confirmation?.let { confirmed ->
    var checked by remember(confirmed) { mutableStateOf(false) }
    AlertDialog(
      onDismissRequest = { if (!busy) confirmation = null },
      title = { Text(stringResource(R.string.account_deletion_confirm_title)) },
      text = {
        Column(
          modifier = Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          Text(
            if (confirmed.isAnonymous) stringResource(R.string.account_deletion_anonymous)
            else
              stringResource(
                R.string.account_deletion_account,
                confirmed.accountLabel ?: stringResource(R.string.account_deletion_google_account)
              )
          )
          Text(stringResource(R.string.account_deletion_cloud_warning))
          Text(stringResource(R.string.account_deletion_local_warning))
          if (confirmed.profiles.isEmpty()) {
            Text(stringResource(R.string.account_deletion_no_local_profiles))
          } else {
            Text(stringResource(R.string.account_deletion_profiles))
            confirmed.profiles.forEach { profile ->
              Text(profile.name, modifier = Modifier.padding(start = 16.dp))
            }
          }
          Text(stringResource(R.string.account_deletion_retention_warning))
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().toggleable(checked, enabled = !busy) { checked = it }
          ) {
            Checkbox(checked = checked, onCheckedChange = null, enabled = !busy)
            Text(stringResource(R.string.account_deletion_understand))
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            confirmation = null
            onDelete(confirmed)
          },
          enabled = checked && !busy,
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
        ) {
          Text(stringResource(R.string.account_deletion_button))
        }
      },
      dismissButton = {
        TextButton(onClick = { confirmation = null }, enabled = !busy) {
          Text(stringResource(R.string.btn_cancel))
        }
      }
    )
  }
}

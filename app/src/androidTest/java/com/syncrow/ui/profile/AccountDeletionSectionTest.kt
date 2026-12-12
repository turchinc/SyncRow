package com.syncrow.ui.profile

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountDeletionSectionTest {
  @get:Rule val compose = createComposeRule()

  private val target =
    AccountDeletionTarget(
      uid = "uid",
      accountLabel = "rower@example.test",
      isAnonymous = false,
      profiles = listOf(AccountDeletionProfile(1, "Rower"))
    )

  @Test
  fun unavailableCannotStartOrCheckDeletion() {
    compose.setContent {
      MaterialTheme {
        AccountDeletionSection(
          false,
          target,
          true,
          false,
          AccountDeletionUiStatus.NONE,
          onDelete = {},
          onCheckStatus = {}
        )
      }
    }

    compose.onNode(hasText("Delete account") and hasClickAction()).assertIsNotEnabled()
    compose.onNodeWithText("Check deletion status").assertIsNotEnabled()
  }

  @Test
  fun confirmationShowsScopeAndRequiresExplicitConsent() {
    var deleted: AccountDeletionTarget? = null
    compose.setContent {
      MaterialTheme {
        AccountDeletionSection(
          true,
          target,
          false,
          false,
          AccountDeletionUiStatus.NONE,
          onDelete = { deleted = it },
          onCheckStatus = {}
        )
      }
    }

    compose.onNode(hasText("Delete account") and hasClickAction()).performClick()
    compose.onNodeWithText("Account: rower@example.test").assertIsDisplayed()
    compose.onNodeWithText("Rower").performScrollTo().assertIsDisplayed()
    compose.onAllNodes(hasText("Delete account") and hasClickAction())[1].assertIsNotEnabled()
    compose.onNode(isToggleable()).performScrollTo().performClick()
    compose.onAllNodes(hasText("Delete account") and hasClickAction())[1].performClick()
    compose.runOnIdle { assertEquals(target, deleted) }
  }

  @Test
  fun changedAccountCancelsOpenConfirmation() {
    var selected by mutableStateOf(target)
    var deleted: AccountDeletionTarget? = null
    compose.setContent {
      MaterialTheme {
        AccountDeletionSection(
          true,
          selected,
          false,
          false,
          AccountDeletionUiStatus.NONE,
          onDelete = { deleted = it },
          onCheckStatus = {}
        )
      }
    }
    compose.onNode(hasText("Delete account") and hasClickAction()).performClick()
    compose.runOnIdle { selected = target.copy(uid = "different") }
    compose.onNodeWithText("Permanently delete this account?").assertDoesNotExist()
    compose.runOnIdle { assertNull(deleted) }
  }

  @Test
  fun pendingDeletionIsNotShownAsCompleteAndCanBeChecked() {
    var checked = false
    compose.setContent {
      MaterialTheme {
        AccountDeletionSection(
          available = true,
          target = null,
          hasPendingReceipt = true,
          busy = false,
          status = AccountDeletionUiStatus.IN_PROGRESS,
          onDelete = {},
          onCheckStatus = { checked = true }
        )
      }
    }
    compose
      .onNodeWithText("Deletion is in progress. Keep the app installed and check again later.")
      .assertIsDisplayed()
    compose.onNode(hasText("Delete account") and hasClickAction()).assertIsNotEnabled()
    compose.onNodeWithText("Check deletion status").performClick()
    compose.runOnIdle { assertEquals(true, checked) }
  }

  @Test
  fun activeWorkoutBlocksDeletionAndStatusCheck() {
    compose.setContent {
      MaterialTheme {
        AccountDeletionSection(
          available = true,
          target = target,
          hasPendingReceipt = true,
          busy = false,
          status = AccountDeletionUiStatus.NONE,
          workoutActive = true,
          onDelete = {},
          onCheckStatus = {}
        )
      }
    }
    compose.onNode(hasText("Delete account") and hasClickAction()).assertIsNotEnabled()
    compose.onNodeWithText("Check deletion status").assertIsNotEnabled()
  }

  @Test
  fun missingOriginalIdentityCannotRetryUnconfirmedDeletion() {
    compose.setContent {
      MaterialTheme {
        AccountDeletionSection(
          available = true,
          target = null,
          hasPendingReceipt = true,
          busy = false,
          status = AccountDeletionUiStatus.NOT_FOUND,
          onDelete = {},
          onCheckStatus = {}
        )
      }
    }
    compose
      .onNodeWithText("The original account could not be verified on this device", substring = true)
      .assertIsDisplayed()
    compose.onNode(hasText("Delete account") and hasClickAction()).assertIsNotEnabled()
    compose.onNodeWithText("Account deletion and local cleanup completed.").assertDoesNotExist()
  }
}

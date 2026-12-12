package com.syncrow.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.syncrow.data.db.SyncRowDatabase
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Coordinates an explicitly confirmed deletion. [onLocalCleanup] must replace any deleted active
 * profile without starting cloud sync; the sync lock is held until the callback returns.
 */
class AccountDeletionOrchestrator(
  private val auth: FirebaseAuth,
  private val database: SyncRowDatabase,
  private val sync: CloudSyncManager,
  private val client: AccountDeletionClient,
  private val journal: AccountDeletionJournal,
  private val cleanup: AccountDeletionLocalCleanup
) {
  enum class Result {
    COMPLETE,
    IN_PROGRESS,
    NOT_FOUND
  }

  suspend fun start(
    confirmedUid: String,
    confirmedProfileIds: List<Long>,
    googleIdToken: String?,
    onLocalCleanup: suspend (List<Long>) -> Unit
  ): Result =
    withContext(Dispatchers.IO) {
      sync.withAccountDeletionLock {
        val existing = journal.load()
        check(existing == null || existing.uid == confirmedUid) {
          "Another account deletion is pending"
        }
        val user = checkNotNull(auth.currentUser) { "Sign in to the account before deleting it" }
        check(user.uid == confirmedUid) { "The signed-in account changed" }
        if (!user.isAnonymous) {
          check(user.providerData.any { it.providerId == GoogleAuthProvider.PROVIDER_ID }) {
            "The account does not support Google reauthentication"
          }
          require(!googleIdToken.isNullOrBlank()) { "Google reauthentication is required" }
          user.reauthenticate(GoogleAuthProvider.getCredential(googleIdToken, null)).await()
        }
        check(auth.currentUser?.uid == confirmedUid) { "The signed-in account changed" }
        if (existing == null) {
          val actualIds =
            database
              .userDao()
              .getAllUsers()
              .first()
              .filter { it.firebaseUid == confirmedUid }
              .map { it.id }
              .sorted()
          check(actualIds == confirmedProfileIds.sorted()) { "Linked profiles changed" }
        } else {
          check(existing.profileIds == confirmedProfileIds.sorted()) { "Linked profiles changed" }
        }
        val token =
          user.getIdToken(true).await().token
            ?: throw IOException("Could not obtain an identity token")
        check(auth.currentUser?.uid == confirmedUid) { "The signed-in account changed" }
        check(
          client.start(confirmedUid, confirmedProfileIds, token) ==
            AccountDeletionClient.Status.COMPLETE
        ) {
          "Account deletion has not completed"
        }
        finish(checkNotNull(journal.load()), onLocalCleanup)
      }
    }

  suspend fun resume(onLocalCleanup: suspend (List<Long>) -> Unit): Result =
    withContext(Dispatchers.IO) {
      sync.withAccountDeletionLock {
        val entry = checkNotNull(journal.load()) { "No account deletion is pending" }
        when (client.status()) {
          AccountDeletionClient.Status.COMPLETE -> finish(entry, onLocalCleanup)
          AccountDeletionClient.Status.IN_PROGRESS -> Result.IN_PROGRESS
          AccountDeletionClient.Status.NOT_FOUND -> Result.NOT_FOUND
        }
      }
    }

  private suspend fun finish(
    entry: AccountDeletionJournal.Entry,
    onLocalCleanup: suspend (List<Long>) -> Unit
  ): Result {
    cleanup.deleteProfiles(entry)
    if (auth.currentUser?.uid == entry.uid) auth.signOut()
    withContext(Dispatchers.Main.immediate) { onLocalCleanup(entry.profileIds) }
    journal.clear(entry.uid)
    return Result.COMPLETE
  }
}

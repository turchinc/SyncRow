package com.syncrow.data

import android.content.SharedPreferences
import androidx.room.withTransaction
import com.syncrow.data.db.SyncRowDatabase
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Requires sync and profile switching to be stopped until local cleanup finishes. The journal must
 * be retained until this method succeeds.
 */
class AccountDeletionLocalCleanup(
  private val database: SyncRowDatabase,
  private val preferences: SharedPreferences
) {
  suspend fun deleteProfiles(entry: AccountDeletionJournal.Entry) =
    withContext(Dispatchers.IO) {
      database.withTransaction {
        val dao = database.userDao()
        val users = entry.profileIds.mapNotNull { dao.getUserById(it) }
        check(users.all { it.firebaseUid == entry.uid }) {
          "A confirmed profile is now linked to another account"
        }
        users.forEach { dao.deleteUser(it) }
      }

      val editor = preferences.edit()
      entry.profileIds.forEach { id ->
        editor.remove("${ProfilePreferences.ROWER_PREFIX}$id")
        editor.remove("${ProfilePreferences.HRM_PREFIX}$id")
      }
      if (preferences.getLong(ProfilePreferences.LAST_USER_ID, -1) in entry.profileIds) {
        editor.remove(ProfilePreferences.LAST_USER_ID)
      }
      if (!editor.commit()) throw IOException("Could not remove deleted profile preferences")
    }
}

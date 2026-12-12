package com.syncrow.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.firebase.auth.FirebaseAuth
import com.syncrow.data.api.AccountDeletionApi
import com.syncrow.data.api.AccountDeletionRequest
import com.syncrow.data.api.AccountDeletionResponse
import com.syncrow.data.db.SyncRowDatabase
import com.syncrow.data.db.TrainingPlan
import com.syncrow.data.db.User
import com.syncrow.data.db.Workout
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import retrofit2.Response

@RunWith(AndroidJUnit4::class)
class AccountDeletionLocalCleanupTest {
  private val context = ApplicationProvider.getApplicationContext<Context>()
  private val prefs by lazy {
    context.getSharedPreferences("account_deletion_local_test", Context.MODE_PRIVATE)
  }
  private lateinit var db: SyncRowDatabase

  @Before
  fun setup() {
    prefs.edit().clear().commit()
    db = Room.inMemoryDatabaseBuilder(context, SyncRowDatabase::class.java).build()
  }

  @After
  fun cleanup() {
    db.close()
    prefs.edit().clear().commit()
  }

  @Test
  fun removesOnlyConfirmedProfilesAndTheirWorkouts() = runBlocking {
    val first = db.userDao().insertUser(User(name = "First", firebaseUid = "uid"))
    val second = db.userDao().insertUser(User(name = "Second", firebaseUid = "uid"))
    val other = db.userDao().insertUser(User(name = "Other", firebaseUid = "other-uid"))
    val workout = db.workoutDao().insertWorkout(Workout(userId = first, startTime = 1))
    val otherWorkout = db.workoutDao().insertWorkout(Workout(userId = other, startTime = 2))
    val plan =
      db
        .trainingDao()
        .insertTrainingPlan(
          TrainingPlan(name = "Shared", description = "", difficulty = "", intensity = "")
        )
    prefs
      .edit()
      .putLong(ProfilePreferences.LAST_USER_ID, other)
      .putString("${ProfilePreferences.ROWER_PREFIX}$first", "first")
      .putString("${ProfilePreferences.ROWER_PREFIX}$other", "other")
      .commit()
    val entry = AccountDeletionJournal.Entry("uid", "a".repeat(43), listOf(first, second))
    val cleanup = AccountDeletionLocalCleanup(db, prefs)

    cleanup.deleteProfiles(entry)
    cleanup.deleteProfiles(entry)

    assertNull(db.userDao().getUserById(first))
    assertNull(db.userDao().getUserById(second))
    assertNotNull(db.userDao().getUserById(other))
    assertNull(db.workoutDao().getWorkoutById(workout))
    assertNotNull(db.workoutDao().getWorkoutById(otherWorkout))
    assertNotNull(db.trainingDao().getPlanByIdSync(plan))
    assertNull(prefs.getString("${ProfilePreferences.ROWER_PREFIX}$first", null))
    assertEquals("other", prefs.getString("${ProfilePreferences.ROWER_PREFIX}$other", null))
    assertEquals(other, prefs.getLong(ProfilePreferences.LAST_USER_ID, -1))
  }

  @Test
  fun changedAccountAbortsBeforeDeletingAnyProfile() = runBlocking {
    val first = db.userDao().insertUser(User(name = "First", firebaseUid = "uid"))
    val changed = db.userDao().insertUser(User(name = "Changed", firebaseUid = "new-uid"))
    val entry = AccountDeletionJournal.Entry("uid", "a".repeat(43), listOf(first, changed))
    val cleanup = AccountDeletionLocalCleanup(db, prefs)

    assertThrows(IllegalStateException::class.java) {
      runBlocking { cleanup.deleteProfiles(entry) }
    }
    assertEquals(2, db.userDao().getAllUsers().first().size)
  }

  @Test
  fun pendingDeletionBlocksSyncAndRestore() = runBlocking {
    val userId =
      db.userDao().insertUser(User(name = "First", firebaseUid = "uid", cloudSyncEnabled = true))
    val directory = File(context.cacheDir, "deletion-gate-${UUID.randomUUID()}")
    check(directory.mkdir())
    val journal = AccountDeletionJournal(directory)
    journal.begin("uid", listOf(userId))
    val manager =
      CloudSyncManager(db.userDao(), db.workoutDao(), db.trainingDao(), db.splitDao(), journal)
    try {
      val user = requireNotNull(db.userDao().getUserById(userId))
      assertFalse(manager.updateSyncStatus(user))
      assertFalse(manager.pullAndRestoreData(user))
      assertNotNull(db.userDao().getUserById(userId))
    } finally {
      journal.clear("uid")
      check(directory.delete())
    }
  }

  @Test
  fun completedRemoteDeletionResumesCleanupWithoutAnIdentity() = runBlocking {
    val userId = db.userDao().insertUser(User(name = "First", firebaseUid = "uid"))
    val directory = File(context.cacheDir, "deletion-resume-${UUID.randomUUID()}")
    check(directory.mkdir())
    val journal = AccountDeletionJournal(directory)
    journal.begin("uid", listOf(userId))
    val api =
      object : AccountDeletionApi {
        override suspend fun delete(
          url: String,
          authorization: String,
          request: AccountDeletionRequest
        ): Response<AccountDeletionResponse> = error("Unexpected deletion request")

        override suspend fun status(
          url: String,
          authorization: String
        ): Response<AccountDeletionResponse> = Response.success(AccountDeletionResponse("complete"))
      }
    val manager =
      CloudSyncManager(db.userDao(), db.workoutDao(), db.trainingDao(), db.splitDao(), journal)
    val orchestrator =
      AccountDeletionOrchestrator(
        FirebaseAuth.getInstance(),
        db,
        manager,
        AccountDeletionClient("https://example.com/delete", api, journal),
        journal,
        AccountDeletionLocalCleanup(db, prefs)
      )
    var callbackIds: List<Long>? = null
    try {
      val result = orchestrator.resume { callbackIds = it }
      assertEquals(AccountDeletionOrchestrator.Result.COMPLETE, result)
      assertEquals(listOf(userId), callbackIds)
      assertNull(db.userDao().getUserById(userId))
      assertNull(journal.load())
    } finally {
      check(directory.delete())
    }
  }
}

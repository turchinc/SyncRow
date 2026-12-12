package com.syncrow.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.syncrow.data.db.SyncRowDatabase
import com.syncrow.data.db.TrainingPlan
import com.syncrow.data.db.User
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CloudSyncManagerTest {
  private lateinit var local: SyncRowDatabase
  private lateinit var manager: CloudSyncManager
  private lateinit var journalDirectory: File
  private lateinit var deletionJournal: AccountDeletionJournal
  private val auth = FirebaseAuth.getInstance()
  private val cloud = FirebaseFirestore.getInstance()

  companion object {
    @JvmStatic
    @BeforeClass
    fun useTestEmulators() {
      assumeTrue(InstrumentationRegistry.getArguments().getString("firebaseEmulators") == "true")
      FirebaseAuth.getInstance().useEmulator("10.0.2.2", 19099)
      FirebaseFirestore.getInstance().useEmulator("10.0.2.2", 18080)
    }
  }

  @Before
  fun setUp() = runBlocking {
    auth.signOut()
    auth.signInAnonymously().await()
    local =
      Room.inMemoryDatabaseBuilder(
          ApplicationProvider.getApplicationContext(),
          SyncRowDatabase::class.java
        )
        .allowMainThreadQueries()
        .build()
    journalDirectory =
      File(
          ApplicationProvider.getApplicationContext<Context>().cacheDir,
          "account-deletion-test-${UUID.randomUUID()}"
        )
        .apply { check(mkdir()) }
    deletionJournal = AccountDeletionJournal(journalDirectory)
    manager =
      CloudSyncManager(
        local.userDao(),
        local.workoutDao(),
        local.trainingDao(),
        local.splitDao(),
        deletionJournal
      )
  }

  @After
  fun tearDown() {
    if (::local.isInitialized) local.close()
    if (::journalDirectory.isInitialized) journalDirectory.deleteRecursively()
    auth.signOut()
  }

  @Test
  fun existingAccountRestoresBeforeUploadingAndPreservesSameNamePlans() = runBlocking {
    val uid = requireNotNull(auth.currentUser).uid
    val ref = cloud.collection("users").document(uid)
    ref.set(mapOf("name" to "Cloud profile", "lastUpdated" to 10L)).await()
    ref
      .collection("workouts")
      .document("remote-workout")
      .set(mapOf("globalId" to "remote-workout", "startTime" to 100L))
      .await()
    ref
      .collection("training_plans")
      .document("remote-plan")
      .set(mapOf("globalId" to "remote-plan", "name" to "Same name", "lastUpdated" to 10L))
      .await()
    ref
      .collection("training_plans")
      .document("shared-plan")
      .set(mapOf("globalId" to "shared-plan", "name" to "Cloud version", "lastUpdated" to 10L))
      .await()
    local
      .trainingDao()
      .insertTrainingPlan(
        TrainingPlan(
          globalId = "local-plan",
          name = "Same name",
          description = "Local plan",
          difficulty = "Beginner",
          intensity = "Easy",
          lastUpdated = 100L
        )
      )
    local
      .trainingDao()
      .insertTrainingPlan(
        TrainingPlan(
          globalId = "shared-plan",
          name = "Local version",
          description = "Preserve this plan",
          difficulty = "Beginner",
          intensity = "Easy",
          lastUpdated = 100L
        )
      )
    val id =
      local
        .userDao()
        .insertUser(User(name = "New local profile", cloudSyncEnabled = true, lastUpdated = 100L))
    val user = requireNotNull(local.userDao().getUserById(id))

    assertTrue(manager.updateSyncStatus(user))
    assertEquals("Cloud profile", local.userDao().getUserById(id)?.name)
    assertEquals("Cloud profile", ref.get(Source.SERVER).await().getString("name"))
    assertEquals(1, local.workoutDao().getWorkoutsForUser(id).first().size)
    val plans = local.trainingDao().getAllTrainingPlans().first()
    assertEquals(4, plans.size)
    assertTrue(plans.any { it.name == "Local version" && it.globalId != "shared-plan" })
    assertEquals("Cloud version", plans.single { it.globalId == "shared-plan" }.name)
    assertEquals(
      "Cloud version",
      ref
        .collection("training_plans")
        .document("shared-plan")
        .get(Source.SERVER)
        .await()
        .getString("name")
    )
    assertEquals(
      "Same name",
      ref
        .collection("training_plans")
        .document("remote-plan")
        .get(Source.SERVER)
        .await()
        .getString("name")
    )
  }

  @Test
  fun failedServerRestoreNeverUploadsLocalProfile() = runBlocking {
    val uid = requireNotNull(auth.currentUser).uid
    val ref = cloud.collection("users").document(uid)
    ref.set(mapOf("name" to "Cloud profile", "lastUpdated" to 10L)).await()
    val id =
      local
        .userDao()
        .insertUser(User(name = "New local profile", cloudSyncEnabled = true, lastUpdated = 100L))
    val user = requireNotNull(local.userDao().getUserById(id))

    cloud.disableNetwork().await()
    try {
      assertFalse(manager.updateSyncStatus(user))
    } finally {
      cloud.enableNetwork().await()
    }
    assertEquals("Cloud profile", ref.get(Source.SERVER).await().getString("name"))
    assertEquals(null, local.userDao().getUserById(id)?.firebaseUid)
  }
}

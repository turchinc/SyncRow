package com.syncrow.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.gson.Gson
import com.syncrow.data.api.AccountDeletionApi
import com.syncrow.data.api.AccountDeletionRequest
import com.syncrow.data.api.AccountDeletionResponse
import com.syncrow.data.db.SyncRowDatabase
import com.syncrow.data.db.User
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import retrofit2.Response

@RunWith(AndroidJUnit4::class)
class AccountDeletionAuthenticatedTest {
  private val context = ApplicationProvider.getApplicationContext<Context>()
  private lateinit var db: SyncRowDatabase
  private lateinit var directory: File
  private lateinit var auth: FirebaseAuth

  companion object {
    @JvmStatic
    @BeforeClass
    fun requireIsolatedEmulator() {
      assumeTrue(InstrumentationRegistry.getArguments().getString("deletionAuthEmulator") == "true")
    }
  }

  @Before
  fun setup() {
    db = Room.inMemoryDatabaseBuilder(context, SyncRowDatabase::class.java).build()
    directory = File(context.cacheDir, "deletion-auth-${UUID.randomUUID()}")
    check(directory.mkdir())
    val options =
      FirebaseOptions.Builder()
        .setApplicationId("1:123456789:android:abcdef")
        .setApiKey("fake-emulator-api-key")
        .setProjectId("demo-syncrow-deletion")
        .build()
    val app = FirebaseApp.initializeApp(context, options, "deletion-test-${UUID.randomUUID()}")
    auth = FirebaseAuth.getInstance(app)
    auth.useEmulator("10.0.2.2", 59835)
  }

  @After
  fun cleanup() {
    auth.signOut()
    auth.app.delete()
    db.close()
    check(directory.deleteRecursively())
  }

  @Test
  fun failedRequestCanRetryWithSameReceiptAfterFreshAnonymousAuthentication() = runBlocking {
    val user = requireNotNull(auth.signInAnonymously().await().user)
    val uid = user.uid
    val userId = db.userDao().insertUser(User(name = "First", firebaseUid = uid))
    val journal = AccountDeletionJournal(directory)
    var sentReceipt: String? = null
    var fail = true
    val api =
      object : AccountDeletionApi {
        override suspend fun delete(
          url: String,
          authorization: String,
          request: AccountDeletionRequest
        ): Response<AccountDeletionResponse> {
          check(authorization.startsWith("Bearer "))
          if (sentReceipt == null) sentReceipt = request.receipt
          check(sentReceipt == request.receipt)
          return if (fail) {
            Response.error(503, "{}".toResponseBody("application/json".toMediaType()))
          } else {
            Response.success(AccountDeletionResponse("deleted"))
          }
        }

        override suspend fun status(
          url: String,
          authorization: String
        ): Response<AccountDeletionResponse> = error("Unexpected status request")
      }
    val manager =
      CloudSyncManager(db.userDao(), db.workoutDao(), db.trainingDao(), db.splitDao(), journal)
    val orchestrator =
      AccountDeletionOrchestrator(
        auth,
        db,
        manager,
        AccountDeletionClient("https://example.com/delete", api, journal),
        journal,
        AccountDeletionLocalCleanup(
          db,
          context.getSharedPreferences("account_deletion_auth_test", Context.MODE_PRIVATE)
        )
      )

    assertThrows(IOException::class.java) {
      runBlocking { orchestrator.start(uid, listOf(userId), null) {} }
    }
    assertNotNull(db.userDao().getUserById(userId))
    assertNotNull(journal.load())
    fail = false
    var callbackIds: List<Long>? = null
    assertEquals(
      AccountDeletionOrchestrator.Result.COMPLETE,
      orchestrator.start(uid, listOf(userId), null) { callbackIds = it }
    )
    assertEquals(listOf(userId), callbackIds)
    assertNull(db.userDao().getUserById(userId))
    assertNull(journal.load())
    assertNull(auth.currentUser)
  }

  @Test
  fun deletesDemoAccountThroughTheLocalService() = runBlocking {
    assumeTrue(InstrumentationRegistry.getArguments().getString("deletionE2e") == "true")
    val user = requireNotNull(auth.signInAnonymously().await().user)
    val uid = user.uid
    val cloud = FirebaseFirestore.getInstance(auth.app)
    cloud.useEmulator("10.0.2.2", 59834)
    val userRef = cloud.collection("users").document(uid)
    userRef.set(mapOf("name" to "Disposable test user")).await()
    userRef.collection("workouts").document("test-workout").set(mapOf("value" to 1)).await()
    userRef.collection("training_plans").document("test-plan").set(mapOf("value" to 1)).await()

    val userId = db.userDao().insertUser(User(name = "First", firebaseUid = uid))
    val journal = AccountDeletionJournal(directory)
    val api =
      object : AccountDeletionApi {
        override suspend fun delete(
          url: String,
          authorization: String,
          request: AccountDeletionRequest
        ): Response<AccountDeletionResponse> {
          val connection = URL("http://10.0.2.2:59836").openConnection() as HttpURLConnection
          try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 30_000
            connection.requestMethod = "POST"
            connection.setRequestProperty("Authorization", authorization)
            connection.setRequestProperty("Content-Type", "application/json")
            connection.doOutput = true
            connection.outputStream.use {
              it.write(Gson().toJson(request).toByteArray(Charsets.UTF_8))
            }
            val status = connection.responseCode
            return if (status == 200) {
              val body = connection.inputStream.bufferedReader().use { it.readText() }
              Response.success(Gson().fromJson(body, AccountDeletionResponse::class.java))
            } else {
              Response.error(status, "emulator error".toResponseBody("text/plain".toMediaType()))
            }
          } finally {
            connection.disconnect()
          }
        }

        override suspend fun status(
          url: String,
          authorization: String
        ): Response<AccountDeletionResponse> = error("Unexpected status request")
      }
    val manager =
      CloudSyncManager(db.userDao(), db.workoutDao(), db.trainingDao(), db.splitDao(), journal)
    val orchestrator =
      AccountDeletionOrchestrator(
        auth,
        db,
        manager,
        AccountDeletionClient("https://example.com/delete", api, journal),
        journal,
        AccountDeletionLocalCleanup(
          db,
          context.getSharedPreferences("account_deletion_auth_test", Context.MODE_PRIVATE)
        )
      )

    assertEquals(
      AccountDeletionOrchestrator.Result.COMPLETE,
      orchestrator.start(uid, listOf(userId), null) {}
    )
    assertNull(db.userDao().getUserById(userId))
    assertNull(journal.load())
    assertNull(auth.currentUser)
  }
}

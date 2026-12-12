package com.syncrow.data

import android.content.Context
import android.util.Log
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import com.syncrow.BuildConfig
import com.syncrow.data.api.StravaApi
import com.syncrow.data.api.StravaAuthApi
import com.syncrow.data.api.StravaTokenRequest
import com.syncrow.data.api.TokenResponse
import com.syncrow.data.db.MetricPoint
import com.syncrow.data.db.User
import com.syncrow.data.db.UserDao
import com.syncrow.data.db.Workout
import com.syncrow.data.db.WorkoutDao
import com.syncrow.data.db.WorkoutSplit
import com.syncrow.util.TcxExporter
import java.io.File
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException

class StravaRepository(
  private val context: Context,
  private val stravaApi: StravaApi,
  private val stravaAuthApi: StravaAuthApi,
  private val userDao: UserDao,
  private val workoutDao: WorkoutDao
) {

  private val clientId = BuildConfig.STRAVA_CLIENT_ID
  private val tokenMutex = Mutex()

  private suspend fun exchangeToken(grantType: String, token: String): TokenResponse {
    val auth = FirebaseAuth.getInstance()
    val firebaseUser =
      auth.currentUser
        ?: auth.signInAnonymously().await().user
        ?: throw IllegalStateException("Firebase authentication failed")
    val idToken =
      firebaseUser.getIdToken(false).await().token
        ?: throw IllegalStateException("Firebase ID token unavailable")
    val appCheckToken = FirebaseAppCheck.getInstance().getLimitedUseAppCheckToken().await().token
    return stravaAuthApi.exchange(
      "Bearer $idToken",
      appCheckToken,
      StravaTokenRequest(grantType, token)
    )
  }

  suspend fun connect(code: String, user: User) {
    if (clientId.isBlank()) {
      Log.e("StravaRepository", "Strava client ID missing in BuildConfig")
      throw IllegalStateException("Strava credentials not configured")
    }

    try {
      val response = exchangeToken("authorization_code", code)
      val updatedUser =
        user.copy(
          stravaToken = response.accessToken,
          stravaRefreshToken = response.refreshToken,
          stravaTokenExpiresAt = response.expiresAt
        )
      userDao.updateUser(updatedUser)
      Log.d("StravaRepository", "Successfully connected to Strava for user ${user.name}")
      refreshAthleteName(updatedUser)
    } catch (e: Exception) {
      Log.e("StravaRepository", "Error connecting to Strava", e)
      throw e
    }
  }

  // Best effort: the name is display-only and stored on this device.
  suspend fun refreshAthleteName(user: User) {
    try {
      val token = getValidToken(user) ?: return
      val athlete = stravaApi.getAthlete("Bearer $token")
      val name =
        listOfNotNull(athlete.firstname, athlete.lastname).joinToString(" ").trim().ifEmpty {
          athlete.username ?: athlete.id?.let { "Athlete $it" }
        } ?: return
      val current = userDao.getUserById(user.id) ?: return
      if (current.stravaToken != null) userDao.updateUser(current.copy(stravaAthleteName = name))
    } catch (e: kotlinx.coroutines.CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.w("StravaRepository", "Could not load Strava athlete", e)
    }
  }

  suspend fun getValidToken(user: User): String? =
    tokenMutex.withLock {
      val current = userDao.getUserById(user.id) ?: return@withLock null
      val expiresAt = current.stravaTokenExpiresAt ?: return@withLock null
      val refreshToken = current.stravaRefreshToken ?: return@withLock null

      // Refresh if expiring in less than 10 minutes
      if (System.currentTimeMillis() / 1000 > expiresAt - 600) {
        return@withLock try {
          val response = exchangeToken("refresh_token", refreshToken)
          val updatedUser =
            current.copy(
              stravaToken = response.accessToken,
              stravaRefreshToken = response.refreshToken,
              stravaTokenExpiresAt = response.expiresAt
            )
          userDao.updateUser(updatedUser)
          response.accessToken
        } catch (e: Exception) {
          Log.e("StravaRepository", "Error refreshing token", e)
          null
        }
      }
      current.stravaToken
    }

  suspend fun uploadWorkout(
    workout: Workout,
    points: List<MetricPoint>,
    splits: List<WorkoutSplit>, // Added
    user: User
  ): Boolean {
    val token = getValidToken(user) ?: return false

    // Pass splits to TCX generator
    val tcxString = TcxExporter(context).generateTcx(workout, points, splits)
    if (tcxString.isBlank()) return false

    val file = File(context.cacheDir, "upload_${workout.id}.tcx")
    file.writeText(tcxString)

    val requestFile = file.asRequestBody("application/xml".toMediaTypeOrNull())
    val body = MultipartBody.Part.createFormData("file", file.name, requestFile)

    val name =
      "SyncRow: ${workout.totalDistanceMeters}m Row".toRequestBody("text/plain".toMediaTypeOrNull())
    val description = "Rowed with SyncRow App".toRequestBody("text/plain".toMediaTypeOrNull())
    val trainer = "0".toRequestBody("text/plain".toMediaTypeOrNull()) // 0 for virtual activities
    val commute = "0".toRequestBody("text/plain".toMediaTypeOrNull())
    val dataType = "tcx".toRequestBody("text/plain".toMediaTypeOrNull())
    val externalId = "syncrow_${workout.id}".toRequestBody("text/plain".toMediaTypeOrNull())
    val activityType = "virtualrow".toRequestBody("text/plain".toMediaTypeOrNull())
    val sportType = "VirtualRow".toRequestBody("text/plain".toMediaTypeOrNull())

    return try {
      val response =
        stravaApi.uploadActivity(
          "Bearer $token",
          body,
          name,
          description,
          trainer,
          commute,
          dataType,
          externalId,
          activityType,
          sportType
        )
      Log.d("StravaRepository", "Upload started: ${response.id}")
      workoutDao.updateWorkout(workout.copy(stravaActivityId = response.id))
      true
    } catch (e: Exception) {
      if (e is HttpException && e.code() == 409) {
        Log.d("StravaRepository", "Workout ${workout.id} already exists on Strava (409 Conflict)")
        // Mark it as synced if it wasn't already
        if (workout.stravaActivityId == null) {
          workoutDao.updateWorkout(workout.copy(stravaActivityId = -1L))
        }
        return true
      }
      Log.e("StravaRepository", "Error uploading workout", e)
      false
    } finally {
      if (file.exists()) file.delete()
    }
  }
}

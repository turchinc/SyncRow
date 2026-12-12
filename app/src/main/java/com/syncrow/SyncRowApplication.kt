package com.syncrow

import android.app.Application
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.polidea.rxandroidble3.RxBleClient
import com.syncrow.data.AnalyticsConsent
import com.syncrow.data.CloudSyncManager
import com.syncrow.data.StravaRepository
import com.syncrow.data.api.StravaApi
import com.syncrow.data.api.StravaAuthApi
import com.syncrow.data.db.SyncRowDatabase
import io.reactivex.rxjava3.plugins.RxJavaPlugins
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

class SyncRowApplication : Application() {
  lateinit var rxBleClient: RxBleClient
    private set

  lateinit var database: SyncRowDatabase
    private set

  lateinit var stravaRepository: StravaRepository
    private set

  lateinit var cloudSyncManager: CloudSyncManager
    private set

  lateinit var analyticsConsent: AnalyticsConsent
    private set

  override fun onCreate() {
    super.onCreate()

    // Handle RxJava undeliverable exceptions to prevent crashes on BLE disconnects
    RxJavaPlugins.setErrorHandler { throwable ->
      Log.w("SyncRowApp", "Undeliverable exception received: ${throwable.message}")
    }

    // Initialize Firebase with offline persistence enabled
    // Note: Data residency (europe-west3) is configured during Firebase project setup in the
    // console
    // See docs/Firebase-Setup.md for details
    FirebaseApp.initializeApp(this)
    FirebaseAppCheck.getInstance()
      .installAppCheckProviderFactory(PlayIntegrityAppCheckProviderFactory.getInstance())
    analyticsConsent = AnalyticsConsent.create(this, BuildConfig.VERSION_NAME)
    analyticsConsent.applyStored()
    val firestore = FirebaseFirestore.getInstance()
    val settings =
      FirebaseFirestoreSettings.Builder()
        .setPersistenceEnabled(true) // Enable offline persistence
        .build()
    firestore.firestoreSettings = settings

    rxBleClient = RxBleClient.create(this)
    database = SyncRowDatabase.getDatabase(this)

    val retrofit =
      Retrofit.Builder()
        .baseUrl("https://www.strava.com/")
        .addConverterFactory(GsonConverterFactory.create())
        .build()
    val stravaApi = retrofit.create(StravaApi::class.java)
    val stravaAuthApi =
      Retrofit.Builder()
        .baseUrl("https://europe-west3-syncrow-app.cloudfunctions.net/")
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(StravaAuthApi::class.java)

    stravaRepository =
      StravaRepository(this, stravaApi, stravaAuthApi, database.userDao(), database.workoutDao())
    cloudSyncManager =
      CloudSyncManager(
        database.userDao(),
        database.workoutDao(),
        database.trainingDao(),
        database.splitDao()
      )
  }
}

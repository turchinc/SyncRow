package com.syncrow.data.api

import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST

interface StravaAuthApi {
  @POST("strava-token")
  suspend fun exchange(
    @Header("Authorization") authorization: String,
    @Header("X-Firebase-AppCheck") appCheckToken: String,
    @Body request: StravaTokenRequest
  ): TokenResponse
}

data class StravaTokenRequest(val grantType: String, val token: String)

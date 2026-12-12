package com.syncrow.data.api

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Url

data class AccountDeletionRequest(val confirm: String = "delete", val receipt: String) {
  override fun toString() = "AccountDeletionRequest(confirm=$confirm, receipt=[redacted])"
}

data class AccountDeletionResponse(val status: String?)

interface AccountDeletionApi {
  @POST
  suspend fun delete(
    @Url url: String,
    @Header("Authorization") authorization: String,
    @Body request: AccountDeletionRequest
  ): Response<AccountDeletionResponse>

  @GET
  suspend fun status(
    @Url url: String,
    @Header("Authorization") authorization: String
  ): Response<AccountDeletionResponse>
}

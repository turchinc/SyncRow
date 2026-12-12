package com.syncrow.data

import android.content.Context
import com.syncrow.data.api.AccountDeletionApi
import com.syncrow.data.api.AccountDeletionRequest
import java.io.IOException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

class AccountDeletionClient(
  private val endpoint: String,
  private val api: AccountDeletionApi,
  private val journal: AccountDeletionJournal
) {
  enum class Status {
    COMPLETE,
    IN_PROGRESS,
    NOT_FOUND
  }

  companion object {
    fun create(context: Context, endpoint: String): AccountDeletionClient {
      val url = requireNotNull(endpoint.toHttpUrlOrNull()) { "Invalid account deletion endpoint" }
      val api =
        Retrofit.Builder()
          .baseUrl(url.newBuilder().encodedPath("/").query(null).fragment(null).build())
          .client(OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build())
          .addConverterFactory(GsonConverterFactory.create())
          .build()
          .create(AccountDeletionApi::class.java)
      return AccountDeletionClient(endpoint, api, AccountDeletionJournal(context.noBackupFilesDir))
    }
  }

  init {
    val url = endpoint.toHttpUrlOrNull()
    require(
      url != null &&
        url.isHttps &&
        url.username.isEmpty() &&
        url.password.isEmpty() &&
        url.query == null &&
        url.fragment == null
    ) {
      "Account deletion endpoint must be an HTTPS URL without credentials or parameters"
    }
  }

  suspend fun start(uid: String, profileIds: List<Long>, freshIdToken: String): Status {
    require(freshIdToken.isNotEmpty())
    val receipt = journal.begin(uid, profileIds).receipt
    val response =
      api.delete(endpoint, "Bearer $freshIdToken", AccountDeletionRequest(receipt = receipt))
    if (!response.isSuccessful)
      throw IOException("Account deletion failed: HTTP ${response.code()}")
    if (response.body()?.status != "deleted") {
      throw IOException("Invalid account deletion response")
    }
    return Status.COMPLETE
  }

  suspend fun status(): Status {
    val entry = journal.load() ?: throw IllegalStateException("No account deletion is pending")
    val response = api.status(endpoint, "Receipt ${entry.receipt}")
    if (response.code() == 404) return Status.NOT_FOUND
    if (!response.isSuccessful) throw IOException("Deletion status failed: HTTP ${response.code()}")
    return when (response.body()?.status) {
      "complete" -> Status.COMPLETE
      "in_progress" -> Status.IN_PROGRESS
      else -> throw IOException("Invalid account deletion status")
    }
  }
}

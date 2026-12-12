package com.syncrow.data

import com.syncrow.data.api.AccountDeletionApi
import com.syncrow.data.api.AccountDeletionRequest
import com.syncrow.data.api.AccountDeletionResponse
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import retrofit2.Response

class AccountDeletionClientTest {
  @get:Rule val folder = TemporaryFolder()

  private class Api : AccountDeletionApi {
    var deletion: Response<AccountDeletionResponse> =
      Response.success(AccountDeletionResponse("deleted"))
    var lookup: Response<AccountDeletionResponse> =
      Response.success(AccountDeletionResponse("complete"))
    var sent: AccountDeletionRequest? = null
    var receiptAuthorization: String? = null

    override suspend fun delete(
      url: String,
      authorization: String,
      request: AccountDeletionRequest
    ): Response<AccountDeletionResponse> {
      sent = request
      return deletion
    }

    override suspend fun status(
      url: String,
      authorization: String
    ): Response<AccountDeletionResponse> {
      receiptAuthorization = authorization
      return lookup
    }
  }

  @Test
  fun receiptSurvivesFailedRequestAndChecksStatusWithoutFirebaseIdentity() = runBlocking {
    val journal = AccountDeletionJournal(folder.newFolder())
    val api = Api()
    val client = AccountDeletionClient("https://example.com/delete", api, journal)
    api.deletion = Response.error(503, "{}".toResponseBody("application/json".toMediaType()))

    assertThrows(IOException::class.java) {
      runBlocking { client.start("user-1", listOf(1), "token") }
    }
    assertNotNull(journal.load())
    assertEquals(journal.load()?.receipt, api.sent?.receipt)
    assertEquals(AccountDeletionClient.Status.COMPLETE, client.status())
    assertEquals("Receipt ${journal.load()?.receipt}", api.receiptAuthorization)
    assertNotNull(journal.load())
    api.deletion = Response.success(AccountDeletionResponse("deleted"))
    assertEquals(
      AccountDeletionClient.Status.COMPLETE,
      client.start("user-1", listOf(1), "new-token")
    )
    assertEquals(journal.load()?.receipt, api.sent?.receipt)
  }

  @Test
  fun incompleteAndMissingStatusAreNotReportedAsComplete() = runBlocking {
    val journal = AccountDeletionJournal(folder.newFolder())
    journal.begin("user-1", listOf(1))
    val api = Api()
    val client = AccountDeletionClient("https://example.com/delete", api, journal)

    api.lookup = Response.success(AccountDeletionResponse("in_progress"))
    assertEquals(AccountDeletionClient.Status.IN_PROGRESS, client.status())
    api.lookup = Response.error(404, "{}".toResponseBody("application/json".toMediaType()))
    assertEquals(AccountDeletionClient.Status.NOT_FOUND, client.status())
    assertNotNull(journal.load())
  }

  @Test
  fun unexpectedResponseNeverClaimsDeletion() {
    val api = Api()
    api.deletion = Response.success(AccountDeletionResponse("in_progress"))
    val client =
      AccountDeletionClient(
        "https://example.com/delete",
        api,
        AccountDeletionJournal(folder.newFolder())
      )
    assertThrows(IOException::class.java) {
      runBlocking { client.start("user-1", listOf(1), "token") }
    }
  }

  @Test
  fun rejectsInsecureEndpoints() {
    assertThrows(IllegalArgumentException::class.java) {
      AccountDeletionClient(
        "http://example.com/delete",
        Api(),
        AccountDeletionJournal(folder.newFolder())
      )
    }
    assertThrows(IllegalArgumentException::class.java) {
      AccountDeletionClient(
        "https://example.com/delete?token=x",
        Api(),
        AccountDeletionJournal(folder.newFolder())
      )
    }
  }
}

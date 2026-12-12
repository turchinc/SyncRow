package com.syncrow.data

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AccountDeletionJournalTest {
  @get:Rule val folder = TemporaryFolder()

  @Test
  fun receiptSurvivesRestartAndIsReusedForRetry() {
    val directory = folder.newFolder()
    val first = AccountDeletionJournal(directory).begin("user-1", listOf(1, 2))

    assertEquals(43, first.receipt.length)
    assertEquals(first, AccountDeletionJournal(directory).begin("user-1", listOf(1, 2)))
    assertThrows(IllegalStateException::class.java) {
      AccountDeletionJournal(directory).begin("user-2", listOf(1, 2))
    }
    assertThrows(IllegalStateException::class.java) {
      AccountDeletionJournal(directory).begin("user-1", listOf(1))
    }
  }

  @Test
  fun clearCannotEraseAnotherAccountsReceipt() {
    val directory = folder.newFolder()
    val journal = AccountDeletionJournal(directory)
    val first = journal.begin("user-1", listOf(1))

    assertThrows(IllegalStateException::class.java) { journal.clear("user-2") }
    assertEquals(first, journal.load())
    journal.clear("user-1")
    assertNull(journal.load())
    assertNotEquals(first.receipt, journal.begin("user-2", listOf(2)).receipt)
  }

  @Test
  fun corruptJournalFailsInsteadOfReplacingReceipt() {
    val directory = folder.newFolder()
    File(directory, "account-deletion.json").writeText("""{"uid":"user-1"}""")
    val journal = AccountDeletionJournal(directory)

    assertThrows(IOException::class.java) { journal.begin("user-1", listOf(1)) }
    assertThrows(IOException::class.java) { journal.clear("user-1") }
  }
}

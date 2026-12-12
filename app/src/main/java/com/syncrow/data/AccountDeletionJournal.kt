package com.syncrow.data

import com.google.gson.Gson
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import java.util.Base64

/**
 * Keeps the receipt needed to check a deletion after Firebase has removed the identity. The
 * directory must be app-private and excluded from Android backup.
 */
class AccountDeletionJournal(private val directory: File) {
  data class Entry(val uid: String, val receipt: String) {
    override fun toString() = "Entry([redacted])"
  }

  private data class StoredEntry(val uid: String?, val receipt: String?)

  companion object {
    private val lock = Any()
  }

  private val file = File(directory, "account-deletion.json")
  private val gson = Gson()

  fun load(): Entry? = synchronized(lock) { loadLocked() }

  private fun loadLocked(): Entry? {
    if (!file.exists()) return null
    val entry =
      try {
        gson.fromJson(file.readText(Charsets.UTF_8), StoredEntry::class.java)
      } catch (e: RuntimeException) {
        throw IOException("Invalid account deletion journal", e)
      }
    if (
      entry == null ||
        entry.uid.isNullOrEmpty() ||
        entry.receipt?.matches(Regex("[A-Za-z0-9_-]{43}")) != true
    ) {
      throw IOException("Invalid account deletion journal")
    }
    return Entry(entry.uid, entry.receipt)
  }

  fun begin(uid: String): Entry =
    synchronized(lock) {
      require(uid.isNotEmpty())
      val existing = loadLocked()
      if (existing != null) {
        check(existing.uid == uid) { "Another account deletion is pending" }
        return existing
      }
      val random = ByteArray(32)
      SecureRandom().nextBytes(random)
      val entry = Entry(uid, Base64.getUrlEncoder().withoutPadding().encodeToString(random))
      val temp = File.createTempFile("account-deletion-", ".tmp", directory)
      try {
        FileOutputStream(temp).use { stream ->
          stream.write(gson.toJson(entry).toByteArray(Charsets.UTF_8))
          stream.fd.sync()
        }
        Files.move(
          temp.toPath(),
          file.toPath(),
          StandardCopyOption.ATOMIC_MOVE,
          StandardCopyOption.REPLACE_EXISTING
        )
      } finally {
        if (temp.exists() && !temp.delete()) {
          throw IOException("Unable to remove temporary account deletion journal")
        }
      }
      entry
    }

  fun clear(uid: String) =
    synchronized(lock) {
      val existing = loadLocked() ?: return
      check(existing.uid == uid) { "Another account deletion is pending" }
      if (!file.delete()) throw IOException("Unable to remove account deletion journal")
    }
}

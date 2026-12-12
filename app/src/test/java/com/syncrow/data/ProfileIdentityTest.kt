package com.syncrow.data

import com.syncrow.data.db.User
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileIdentityTest {
  private val chrisLegacy = User(id = 1, name = "Chris", cloudSyncEnabled = true)
  private val test = User(id = 2, name = "test", cloudSyncEnabled = true)

  @Test
  fun newProfileCannotReuseLegacyLoginWithoutStoredUid() {
    assertFalse(identityMatchesUid(test, "shared", listOf(chrisLegacy, test)))
    assertEquals("Chris", claimingProfile(test, "shared", listOf(chrisLegacy, test))?.name)
  }

  @Test
  fun legacyOwnerStillMatchesItsLogin() {
    assertTrue(identityMatchesUid(chrisLegacy, "shared", listOf(chrisLegacy, test)))
  }

  @Test
  fun newProfileCannotReuseLinkedProfilesUid() {
    val chris = chrisLegacy.copy(firebaseUid = "shared")
    assertFalse(identityMatchesUid(test, "shared", listOf(chris, test)))
    assertTrue(identityMatchesUid(test, "other", listOf(chris, test)))
  }

  @Test
  fun profileOnlyMatchesItsOwnStoredUid() {
    val chris = chrisLegacy.copy(firebaseUid = "a")
    assertFalse(identityMatchesUid(chris, "b", listOf(chris, test)))
    assertTrue(identityMatchesUid(chris, "a", listOf(chris, test)))
  }

  @Test
  fun syncDisabledLegacyProfileDoesNotBlockOthers() {
    val off = chrisLegacy.copy(cloudSyncEnabled = false)
    assertTrue(identityMatchesUid(test, "shared", listOf(off, test)))
  }
}

package com.syncrow.data

import com.syncrow.data.db.User

/**
 * Whether [uid] already belongs to another local profile. A profile that has no stored uid but has
 * cloud sync enabled and was created earlier is treated as the owner of the shared legacy login.
 */
fun claimingProfile(user: User, uid: String, all: List<User>): User? =
  all.firstOrNull {
    it.id != user.id &&
      (it.firebaseUid == uid || (it.firebaseUid == null && it.cloudSyncEnabled && it.id < user.id))
  }

fun identityMatchesUid(user: User, uid: String, all: List<User>): Boolean =
  if (user.firebaseUid != null) user.firebaseUid == uid else claimingProfile(user, uid, all) == null

package dev.phantomwatch.social

import dev.phantomwatch.data.Account

internal interface AccountRepository {
    val enabled: Boolean

    fun account(): Account?

    fun me(): String?

    fun handle(): String?

    fun avatarKey(): String?

    fun setAvatarKey(key: String, pending: Boolean = false)

    fun avatarPending(): Boolean

    fun setAvatarPending(pending: Boolean)

    fun cachedDeveloper(): Boolean

    fun setDisplayName(name: String)

    fun imageUrl(path: String): String

    suspend fun updateName(name: String): Boolean

    suspend fun loadRole(): Boolean

    suspend fun loadAvatarKey(): String?

    suspend fun saveAvatarKey(key: String): Boolean

    suspend fun loadDisplayName(): String?

    suspend fun loadNotifyPrefs(): Triple<Boolean, Boolean, Boolean>?

    suspend fun saveNotifyPref(all: Boolean? = null, replies: Boolean? = null, mentions: Boolean? = null)

    suspend fun unreadNotificationCount(): Int

    suspend fun signInWithGoogle(idToken: String): Boolean

    fun signOut()

    suspend fun uploadImage(jpeg: ByteArray): String?

    suspend fun sendAnnouncement(title: String, body: String, imageUrl: String): Boolean
}

package dev.phantomwatch.social

import dev.phantomwatch.data.Account

internal class DefaultAccountRepository : AccountRepository {
    override val enabled: Boolean
        get() = Social.enabled

    override fun account(): Account? = Social.account()

    override fun me(): String? = Social.me()

    override fun handle(): String? = Social.handle()

    override fun avatarKey(): String? = Social.avatarKey()

    override fun setAvatarKey(key: String, pending: Boolean) = Social.setAvatarKey(key, pending)

    override fun avatarPending(): Boolean = Social.avatarPending()

    override fun setAvatarPending(pending: Boolean) = Social.setAvatarPending(pending)

    override fun cachedDeveloper(): Boolean = Social.cachedDeveloper()

    override fun setDisplayName(name: String) = Social.setDisplayName(name)

    override fun imageUrl(path: String): String = Social.imageUrl(path)

    override suspend fun updateName(name: String): Boolean = Social.updateName(name)

    override suspend fun loadRole(): Boolean = Social.loadRole()

    override suspend fun loadAvatarKey(): String? = Social.loadAvatarKey()

    override suspend fun saveAvatarKey(key: String): Boolean = Social.saveAvatarKey(key)

    override suspend fun loadDisplayName(): String? = Social.loadDisplayName()

    override suspend fun loadNotifyPrefs(): Triple<Boolean, Boolean, Boolean>? = Social.loadNotifyPrefs()

    override suspend fun saveNotifyPref(all: Boolean?, replies: Boolean?, mentions: Boolean?) =
        Social.saveNotifyPref(all, replies, mentions)

    override suspend fun unreadNotificationCount(): Int = Social.unreadNotificationCount()

    override suspend fun signInWithGoogle(idToken: String): Boolean = Social.signInWithGoogle(idToken)

    override fun signOut() = Social.signOut()

    override suspend fun uploadImage(jpeg: ByteArray): String? = Social.uploadImage(jpeg)

    override suspend fun sendAnnouncement(title: String, body: String, imageUrl: String): Boolean =
        Social.sendAnnouncement(title, body, imageUrl)
}

package dev.phantomwatch.social

import dev.phantomwatch.data.Account

internal class DefaultAccountRepository(private val social: Social) : AccountRepository {
    override val enabled: Boolean
        get() = social.enabled

    override fun account(): Account? = social.account()

    override fun me(): String? = social.me()

    override fun handle(): String? = social.handle()

    override fun avatarKey(): String? = social.avatarKey()

    override fun setAvatarKey(key: String, pending: Boolean) = social.setAvatarKey(key, pending)

    override fun avatarPending(): Boolean = social.avatarPending()

    override fun setAvatarPending(pending: Boolean) = social.setAvatarPending(pending)

    override fun cachedDeveloper(): Boolean = social.cachedDeveloper()

    override fun setDisplayName(name: String) = social.setDisplayName(name)

    override fun imageUrl(path: String): String = social.imageUrl(path)

    override suspend fun updateName(name: String): Boolean = social.updateName(name)

    override suspend fun loadRole(): Boolean = social.loadRole()

    override suspend fun loadAvatarKey(): String? = social.loadAvatarKey()

    override suspend fun saveAvatarKey(key: String): Boolean = social.saveAvatarKey(key)

    override suspend fun loadDisplayName(): String? = social.loadDisplayName()

    override suspend fun loadNotifyPrefs(): Triple<Boolean, Boolean, Boolean>? = social.loadNotifyPrefs()

    override suspend fun saveNotifyPref(all: Boolean?, replies: Boolean?, mentions: Boolean?) =
        social.saveNotifyPref(all, replies, mentions)

    override suspend fun unreadNotificationCount(): Int = social.unreadNotificationCount()

    override suspend fun signInWithGoogle(idToken: String): Boolean = social.signInWithGoogle(idToken)

    override fun signOut() = social.signOut()

    override suspend fun uploadImage(jpeg: ByteArray): String? = social.uploadImage(jpeg)

    override suspend fun sendAnnouncement(title: String, body: String, imageUrl: String): Boolean =
        social.sendAnnouncement(title, body, imageUrl)
}

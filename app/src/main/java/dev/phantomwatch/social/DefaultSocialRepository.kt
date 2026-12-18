package dev.phantomwatch.social

internal class DefaultSocialRepository : SocialRepository {
    override val enabled: Boolean
        get() = Social.enabled

    override fun cachedPage(kind: String, id: Int): Social.Page? = Social.cachedPage(kind, id)

    override suspend fun comments(kind: String, id: Int): Social.Page? = Social.comments(kind, id)

    override suspend fun watchComments(kind: String, id: Int, knownIds: () -> Set<Long>, onChange: () -> Unit) =
        Social.watchComments(kind, id, knownIds, onChange)

    override suspend fun post(kind: String, id: Int, text: String, parent: Long, image: String?): Int? =
        Social.post(kind, id, text, parent, image)

    override suspend fun updateComment(id: Long, text: String): Int? = Social.updateComment(id, text)

    override suspend fun deleteComment(id: Long): Boolean = Social.deleteComment(id)

    override suspend fun reportComment(id: Long, reason: Social.ReportReason, details: String): Boolean =
        Social.reportComment(id, reason, details)

    override suspend fun commentVote(comment: Long, value: Int): Social.Stats? = Social.commentVote(comment, value)

    override suspend fun uploadImage(jpeg: ByteArray): String? = Social.uploadImage(jpeg)

    override suspend fun deleteImage(path: String): Boolean = Social.deleteImage(path)

    override fun handle(): String? = Social.handle()

    override fun avatarKey(): String? = Social.avatarKey()

    override fun reactionValue(index: Int): Int = Social.reactionValue(index)

    override fun ago(at: Long): String = Social.ago(at)

    override fun imageUrl(path: String): String = Social.imageUrl(path)

    override suspend fun fetchNotifications(limit: Int): List<InboxItem> = Social.fetchNotifications(limit)

    override suspend fun markNotificationRead(id: Long) = Social.markNotificationRead(id)

    override suspend fun markAllNotificationsRead() = Social.markAllNotificationsRead()
}

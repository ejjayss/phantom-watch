package dev.phantomwatch.social

internal interface SocialRepository {
    val enabled: Boolean

    fun cachedPage(kind: String, id: Int): Social.Page?

    suspend fun comments(kind: String, id: Int): Social.Page?

    suspend fun watchComments(kind: String, id: Int, knownIds: () -> Set<Long>, onChange: () -> Unit)

    suspend fun post(kind: String, id: Int, text: String, parent: Long = 0, image: String? = null): Int?

    suspend fun updateComment(id: Long, text: String): Int?

    suspend fun deleteComment(id: Long): Boolean

    suspend fun reportComment(id: Long, reason: Social.ReportReason, details: String = ""): Boolean

    suspend fun commentVote(comment: Long, value: Int): Social.Stats?

    suspend fun uploadImage(jpeg: ByteArray): String?

    suspend fun deleteImage(path: String): Boolean

    fun handle(): String?

    fun avatarKey(): String?

    fun reactionValue(index: Int): Int

    fun ago(at: Long): String

    fun imageUrl(path: String): String

    suspend fun fetchNotifications(limit: Int = 60): List<InboxItem>

    suspend fun markNotificationRead(id: Long)

    suspend fun markAllNotificationsRead()
}

package dev.phantomwatch.social

import dev.phantomwatch.BuildConfig
import dev.phantomwatch.core.AppLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

internal data class DevMessage(
    val id: Long,
    val threadUser: String,
    val sender: String,
    val body: String,
    val logs: String?,
    val read: Boolean,
    val at: Long,
    val senderAvatar: String? = null,
    val replyToId: Long? = null,
    val replyQuote: String? = null,
    val image: String? = null,
    val imageW: Int = 0,
    val imageH: Int = 0,
    val localImage: String? = null,
    val edited: Boolean = false,
)

internal data class DevThreadLogs(val text: String, val at: Long)

internal data class DevDraft(
    val body: String,
    val threadUser: String?,
    val attachLogs: Boolean = true,
    val replyToId: Long? = null,
    val replyQuote: String? = null,
    val image: String? = null,
    val imageW: Int = 0,
    val imageH: Int = 0,
)

internal object DevChatCache {
    var isDev: Boolean? = null
    var openThread: String? = null
    var logsPushAt: Long = 0
    var threads: List<DevThread> = emptyList()
    val messages = HashMap<String, List<DevMessage>>()
}

internal data class DevThread(
    val userId: String,
    val name: String,
    val preview: String,
    val at: Long,
    val unread: Int,
    val avatar: String? = null,
)

internal class DevChat(private val social: Social) {
    companion object {
        private const val LOG_LINES = 200
        private const val LOG_BUDGET = 30_000
        private val URL_RE = Regex("https?://\\S+")
    }

    fun logSnapshot(): String {
        val out = StringBuilder()
        out.append(AppLog.deviceLine()).append('\n')
        val picked = ArrayList<String>()
        var size = out.length
        for (line in AppLog.snapshot().asReversed()) {
            val clean = URL_RE.replace(line, "<url>")
            if (size + clean.length + 1 > LOG_BUDGET || picked.size >= LOG_LINES) break
            picked.add(clean)
            size += clean.length + 1
        }
        out.append(picked.asReversed().joinToString("\n"))
        return out.toString()
    }

    suspend fun pushLogs() {
        val now = System.currentTimeMillis()
        // the rpc refuses a push inside 30s, don't spend the request finding out
        if (now - DevChatCache.logsPushAt < 30_500) return
        val (at, _) = social.session() ?: return
        DevChatCache.logsPushAt = now
        val r = social.call(
            "/rest/v1/rpc/dev_logs_push", "POST", at,
            JSONObject().put("p_logs", logSnapshot()).toString(),
        )
        if (r.code !in 200..299) {
            DevChatCache.logsPushAt = 0
            AppLog.d("logs push ${r.code}")
        }
    }

    var throttled: Boolean = false
        private set

    suspend fun uploadImage(jpeg: ByteArray): String? {
        throttled = false
        return social.uploadImage(jpeg)
    }

    suspend fun send(draft: DevDraft): Long? {
        val (at, uid) = social.session() ?: return null
        val o = JSONObject()
            .put("sender_id", uid)
            .put("body", draft.body.trim())
        if (draft.attachLogs) o.put("logs", logSnapshot())
        social.avatarKey()?.let { o.put("sender_avatar", it) }
        if (!draft.threadUser.isNullOrBlank()) o.put("thread_user_id", draft.threadUser)
        draft.replyToId?.let { o.put("reply_to_id", it) }
        draft.replyQuote?.takeIf { it.isNotBlank() }?.let { o.put("reply_quote", it.take(240)) }
        draft.image?.let { o.put("image_path", it).put("image_w", draft.imageW).put("image_h", draft.imageH) }
        val r = social.call(
            "/rest/v1/dev_messages", "POST", at, o.toString(),
            mapOf("Prefer" to "return=representation"),
        )
        throttled = r.code >= 400 && r.body.contains("slow down")
        if (r.code !in 200..299) {
            AppLog.d("dev msg send ${r.code} ${r.body.take(120)}")
            return null
        }
        return runCatching { JSONArray(r.body).optJSONObject(0)?.optLong("id") }.getOrNull()?.takeIf { it > 0 }
    }

    suspend fun edit(id: Long, body: String): Boolean {
        val (at, uid) = social.session() ?: return false
        val r = social.call(
            "/rest/v1/dev_messages?id=eq.$id&sender_id=eq.$uid", "PATCH", at,
            JSONObject().put("body", body.trim()).toString(),
            mapOf("Prefer" to "return=minimal"),
        )
        if (r.code !in 200..299) AppLog.d("dev msg edit ${r.code} ${r.body.take(120)}")
        return r.code in 200..299
    }

    suspend fun delete(id: Long): Boolean {
        val (at, _) = social.session() ?: return false
        val r = social.call("/rest/v1/dev_messages?id=eq.$id", "DELETE", at)
        if (r.code !in 200..299) AppLog.d("dev msg del ${r.code} ${r.body.take(120)}")
        return r.code in 200..299
    }

    suspend fun avatarOf(uid: String): String? =
        social.avatarKeyOf(uid) ?: profiles(setOf(uid))[uid]?.second?.also { social.cacheAvatarKey(uid, it) }

    suspend fun reactions(ids: List<Long>): Map<Long, Map<String, Set<String>>> {
        if (ids.isEmpty()) return emptyMap()
        val (at, _) = social.session() ?: return emptyMap()
        val csv = ids.joinToString(",") { "\"$it\"" }
        val r = social.call(
            "/rest/v1/dev_message_reactions?message_id=in.($csv)&select=message_id,user_id,reaction",
            "GET", at,
        )
        if (r.code !in 200..299) return emptyMap()
        val a = runCatching { JSONArray(r.body) }.getOrDefault(JSONArray())
        val out = HashMap<Long, MutableMap<String, MutableSet<String>>>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val mid = o.optLong("message_id")
            val key = o.optInt("reaction").toString()
            out.getOrPut(mid) { HashMap() }.getOrPut(key) { HashSet() }.add(o.optString("user_id"))
        }
        return out
    }

    suspend fun setReaction(messageId: Long, uid: String, index: String, prev: String?): Boolean {
        val (at, _) = social.session() ?: return false
        val del = social.call(
            "/rest/v1/dev_message_reactions?message_id=eq.$messageId&user_id=eq.$uid",
            "DELETE", at,
        )
        if (del.code !in 200..299) return false
        if (prev == index) return true
        val o = JSONObject()
            .put("message_id", messageId)
            .put("user_id", uid)
            .put("reaction", index.toIntOrNull() ?: 0)
        val ins = social.call("/rest/v1/dev_message_reactions", "POST", at, o.toString())
        return ins.code in 200..299
    }

    suspend fun threadLogs(threadUser: String): DevThreadLogs {
        val (at, _) = social.session() ?: return DevThreadLogs("", 0)
        val r = social.call(
            "/rest/v1/dev_thread_logs?thread_user_id=eq.$threadUser&select=logs,updated_at",
            "GET", at,
        )
        if (r.code !in 200..299) return DevThreadLogs("", 0)
        val a = runCatching { JSONArray(r.body) }.getOrDefault(JSONArray())
        val o = a.optJSONObject(0) ?: return DevThreadLogs("", 0)
        return DevThreadLogs(o.optString("logs").orEmpty(), social.parseTime(o.optString("updated_at")))
    }

    suspend fun messages(threadUser: String): List<DevMessage> {
        val (at, _) = social.session() ?: return emptyList()
        val r = social.call(
            "/rest/v1/dev_messages?thread_user_id=eq.$threadUser&order=created_at.desc&limit=200",
            "GET", at,
        )
        if (r.code !in 200..299) return emptyList()
        val a = runCatching { JSONArray(r.body) }.getOrDefault(JSONArray())
        return (a.length() - 1 downTo 0).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            DevMessage(
                id = o.optLong("id"),
                threadUser = o.optString("thread_user_id"),
                sender = o.optString("sender_id"),
                body = o.optString("body"),
                logs = if (o.isNull("logs")) null else o.optString("logs").takeIf { it.isNotEmpty() },
                read = !o.isNull("read_at"),
                at = social.parseTime(o.optString("created_at")),
                senderAvatar = if (o.isNull("sender_avatar")) null else o.optString("sender_avatar").takeIf { it.isNotEmpty() },
                replyToId = if (o.isNull("reply_to_id")) null else o.optLong("reply_to_id").takeIf { it > 0 },
                replyQuote = if (o.isNull("reply_quote")) null else o.optString("reply_quote").takeIf { it.isNotEmpty() },
                image = if (o.isNull("image_path")) null else o.optString("image_path").takeIf { it.isNotEmpty() },
                imageW = o.optInt("image_w"),
                imageH = o.optInt("image_h"),
                edited = !o.isNull("edited_at"),
            )
        }
    }

    suspend fun threads(me: String?): List<DevThread> {
        val rows = threadRows() ?: return emptyList()
        val ids = rows.mapNotNull { it.optString("thread_user_id").takeIf { s -> s.isNotEmpty() } }.toSet()
        val infos = profiles(ids)
        val rowAvatar = rowAvatars(rows)
        val unread = unreadCounts(rows, me)
        val seen = LinkedHashSet<String>()
        return rows.mapNotNull { o ->
            val uid = o.optString("thread_user_id")
            if (uid.isEmpty() || !seen.add(uid)) return@mapNotNull null
            threadOf(o, uid, infos[uid], rowAvatar[uid], unread[uid] ?: 0)
        }
    }

    private suspend fun threadRows(): List<JSONObject>? {
        val (at, _) = social.session() ?: return null
        val r = social.call("/rest/v1/dev_messages?order=created_at.desc&limit=1000", "GET", at)
        if (r.code !in 200..299) return null
        val a = runCatching { JSONArray(r.body) }.getOrDefault(JSONArray())
        return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i) }
    }

    private fun rowAvatars(rows: List<JSONObject>): Map<String, String?> {
        val out = HashMap<String, String?>()
        for (o in rows) {
            val uid = o.optString("thread_user_id")
            if (uid.isEmpty() || o.optString("sender_id") != uid || out.containsKey(uid)) continue
            out[uid] = o.optString("sender_avatar").takeIf { it.isNotEmpty() }
        }
        return out
    }

    private fun unreadCounts(rows: List<JSONObject>, me: String?): Map<String, Int> {
        val out = HashMap<String, Int>()
        for (o in rows) {
            if (!o.isNull("read_at") || o.optString("sender_id") == me) continue
            val uid = o.optString("thread_user_id")
            if (uid.isNotEmpty()) out[uid] = (out[uid] ?: 0) + 1
        }
        return out
    }

    private fun threadOf(
        o: JSONObject,
        uid: String,
        info: Pair<String?, String?>?,
        rowAvatar: String?,
        unread: Int,
    ): DevThread =
        DevThread(
            userId = uid,
            name = info?.first ?: AnonNames.forId(uid),
            preview = o.optString("body").ifEmpty {
                when {
                    !o.isNull("image_path") -> "Photo"
                    o.isNull("logs") -> ""
                    else -> "logs"
                }
            },
            at = social.parseTime(o.optString("created_at")),
            unread = unread,
            avatar = (info?.second ?: rowAvatar)?.also { social.cacheAvatarKey(uid, it) }
                ?: social.avatarKeyOf(uid),
        )

    private suspend fun profiles(ids: Set<String>): Map<String, Pair<String?, String?>> {
        if (ids.isEmpty()) return emptyMap()
        val bits = social.profileBits(ids.toList())
        val avatars = HashMap(bits.avatars)
        avatars.putAll(missingAvatars(ids - avatars.keys))
        return ids.mapNotNull { uid ->
            val name = bits.names[uid] ?: bits.handles[uid]
            val avatar = avatars[uid]
            if (name != null || avatar != null) uid to (name to avatar) else null
        }.toMap()
    }

    private suspend fun missingAvatars(missing: Set<String>): Map<String, String> {
        if (missing.isEmpty()) return emptyMap()
        val (at, _) = social.session() ?: return emptyMap()
        val csv = missing.joinToString(",") { "\"$it\"" }
        val r = social.call(
            "/rest/v1/notifications?actor_id=in.($csv)&actor_avatar=not.is.null&select=actor_id,actor_avatar&order=created_at.desc",
            "GET", at,
        )
        if (r.code !in 200..299) return emptyMap()
        val a = runCatching { JSONArray(r.body) }.getOrDefault(JSONArray())
        val out = HashMap<String, String>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val uid = o.optString("actor_id")
            val avatar = o.optString("actor_avatar")
            if (uid.isNotEmpty() && avatar.isNotEmpty()) out.putIfAbsent(uid, avatar)
        }
        return out
    }

    suspend fun markRead(threadUser: String) {
        val (at, _) = social.session() ?: return
        social.call(
            "/rest/v1/rpc/dev_messages_mark_read", "POST", at,
            JSONObject().put("p_thread", threadUser).toString(),
        )
    }

    suspend fun watch(onInsert: () -> Unit) = social.realtimeDevMessages(onInsert)
}

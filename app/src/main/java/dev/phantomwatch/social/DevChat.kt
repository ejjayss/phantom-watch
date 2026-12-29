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
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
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
)

internal object DevChatCache {
    var isDev: Boolean? = null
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

        private val client by lazy {
            OkHttpClient.Builder()
                .pingInterval(20, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.SECONDS)
                .build()
        }
    }

    fun logSnapshot(): String {
        val picked = ArrayList<String>()
        var size = 0
        for (line in AppLog.snapshot().asReversed()) {
            if (size + line.length + 1 > LOG_BUDGET || picked.size >= LOG_LINES) break
            picked.add(line)
            size += line.length + 1
        }
        return picked.asReversed().joinToString("\n")
    }

    suspend fun send(body: String, threadUser: String?, attachLogs: Boolean = true): Boolean {
        val (at, uid) = social.session() ?: return false
        val o = JSONObject()
            .put("sender_id", uid)
            .put("body", body.trim())
        if (attachLogs) o.put("logs", logSnapshot())
        social.avatarKey()?.let { o.put("sender_avatar", it) }
        if (!threadUser.isNullOrBlank()) o.put("thread_user_id", threadUser)
        val r = social.call("/rest/v1/dev_messages", "POST", at, o.toString())
        if (r.code !in 200..299) AppLog.d("dev msg send ${r.code} ${r.body.take(120)}")
        return r.code in 200..299
    }

    suspend fun avatarOf(uid: String): String? = profiles(setOf(uid))[uid]?.second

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

    suspend fun threadLogs(threadUser: String): String {
        val (at, _) = social.session() ?: return ""
        val r = social.call(
            "/rest/v1/dev_thread_logs?thread_user_id=eq.$threadUser&select=logs",
            "GET", at,
        )
        if (r.code !in 200..299) return ""
        val a = runCatching { JSONArray(r.body) }.getOrDefault(JSONArray())
        return a.optJSONObject(0)?.optString("logs").orEmpty()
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
            )
        }
    }

    suspend fun threads(me: String?): List<DevThread> {
        val (at, _) = social.session() ?: return emptyList()
        val r = social.call("/rest/v1/dev_messages?order=created_at.desc&limit=1000", "GET", at)
        if (r.code !in 200..299) return emptyList()
        val a = runCatching { JSONArray(r.body) }.getOrDefault(JSONArray())
        val rows = (0 until a.length()).mapNotNull { i -> a.optJSONObject(i) }
        val infos = profiles(rows.mapNotNull { it.optString("thread_user_id").takeIf { s -> s.isNotEmpty() } }.toSet())
        val seen = LinkedHashSet<String>()
        val rowAvatar = HashMap<String, String?>()
        for (o in rows) {
            val uid = o.optString("thread_user_id")
            if (uid.isNotEmpty() && o.optString("sender_id") == uid && !rowAvatar.containsKey(uid)) {
                rowAvatar[uid] = if (o.isNull("sender_avatar")) null else o.optString("sender_avatar").takeIf { it.isNotEmpty() }
            }
        }
        val out = ArrayList<DevThread>()
        for (o in rows) {
            val uid = o.optString("thread_user_id")
            if (uid.isEmpty() || !seen.add(uid)) continue
            val unread = rows.count {
                it.optString("thread_user_id") == uid && it.isNull("read_at") && it.optString("sender_id") != me
            }
            out.add(
                DevThread(
                    userId = uid,
                    name = infos[uid]?.first ?: AnonNames.forId(uid),
                    preview = o.optString("body").ifEmpty { if (o.isNull("logs")) "" else "logs" },
                    at = social.parseTime(o.optString("created_at")),
                    unread = unread,
                    avatar = infos[uid]?.second ?: rowAvatar[uid],
                ),
            )
        }
        return out
    }

    private suspend fun profiles(ids: Set<String>): Map<String, Pair<String?, String?>> {
        if (ids.isEmpty()) return emptyMap()
        val bits = social.profileBits(ids.toList())
        val avatars = HashMap(bits.avatars)
        val missing = ids.filter { it !in avatars }
        if (missing.isNotEmpty()) {
            val (at, _) = social.session() ?: return emptyMap()
            val csv = missing.joinToString(",") { "\"$it\"" }
            val r = social.call(
                "/rest/v1/notifications?actor_id=in.($csv)&actor_avatar=not.is.null&select=actor_id,actor_avatar&order=created_at.desc",
                "GET", at,
            )
            if (r.code in 200..299) {
                val a = runCatching { JSONArray(r.body) }.getOrDefault(JSONArray())
                for (i in 0 until a.length()) {
                    val o = a.optJSONObject(i) ?: continue
                    val uid = o.optString("actor_id")
                    if (uid.isNotEmpty() && uid !in avatars) {
                        o.optString("actor_avatar").takeIf { it.isNotEmpty() }?.let { avatars[uid] = it }
                    }
                }
            }
        }
        val out = HashMap<String, Pair<String?, String?>>()
        for (uid in ids) {
            val name = bits.names[uid] ?: bits.handles[uid]
            val avatar = avatars[uid]
            if (name != null || avatar != null) out[uid] = name to avatar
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

    suspend fun watch(onInsert: () -> Unit) {
        val wsUrl = BuildConfig.SUPABASE_URL.trimEnd('/').replaceFirst("https://", "wss://") +
            "/realtime/v1/websocket?apikey=" + BuildConfig.SUPABASE_ANON_KEY + "&vsn=1.0.0"
        var backoff = 1_000L
        while (currentCoroutineContext().isActive) {
            val (at, _) = social.session() ?: return
            val changed = Channel<Unit>(Channel.CONFLATED)
            val closed = CompletableDeferred<Unit>()
            val ref = AtomicLong(1)
            val listener = object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val payload = JSONObject()
                        .put("access_token", at)
                        .put("config", JSONObject()
                            .put("postgres_changes", JSONArray().put(JSONObject()
                                .put("event", "INSERT")
                                .put("schema", "public")
                                .put("table", "dev_messages"))))
                    webSocket.send(JSONObject()
                        .put("topic", "realtime:public:dev_messages")
                        .put("event", "phx_join")
                        .put("payload", payload)
                        .put("ref", "1")
                        .put("join_ref", "1")
                        .toString())
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    val o = runCatching { JSONObject(text) }.getOrNull() ?: return
                    if (o.optString("event") == "postgres_changes" &&
                        o.optJSONObject("payload")?.optJSONObject("data")?.optString("type") == "INSERT"
                    ) changed.trySend(Unit)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    closed.complete(Unit)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    AppLog.d("dev rt fail ${t.javaClass.simpleName} ${response?.code ?: 0}")
                    closed.complete(Unit)
                }
            }
            val socket = client.newWebSocket(Request.Builder().url(wsUrl).build(), listener)
            try {
                coroutineScope {
                    val collector = launch {
                        while (isActive) {
                            changed.receive()
                            while (true) {
                                kotlinx.coroutines.withTimeoutOrNull(300) { changed.receive() } ?: break
                            }
                            onInsert()
                        }
                    }
                    val heartbeat = launch {
                        while (isActive) {
                            delay(20_000)
                            socket.send(JSONObject()
                                .put("topic", "phoenix")
                                .put("event", "heartbeat")
                                .put("payload", JSONObject())
                                .put("ref", ref.incrementAndGet().toString())
                                .toString())
                        }
                    }
                    closed.await()
                    collector.cancel()
                    heartbeat.cancel()
                }
            } finally {
                socket.cancel()
            }
            if (!currentCoroutineContext().isActive) break
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(30_000L)
        }
    }
}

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
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

private val realtimeClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .build()
}

private fun rtChanged(text: String, knownIds: () -> Set<Long>): Boolean {
    val o = runCatching { JSONObject(text) }.getOrNull() ?: return false
    return when (o.optString("event")) {
        "postgres_changes" -> {
            val data = o.optJSONObject("payload")?.optJSONObject("data")
            val table: String = data?.optString("table") ?: ""
            when {
                table.isEmpty() || table == "comments" -> true
                table == "comment_likes" -> {
                    val record = data?.optJSONObject("record") ?: data?.optJSONObject("old_record")
                    val cid = record?.optLong("comment_id", 0L) ?: 0L
                    cid in knownIds()
                }
                else -> false
            }
        }
        "phx_reply" -> {
            if (!o.optString("topic").startsWith("realtime:")) {
                false
            } else {
                val payload = o.optJSONObject("payload")
                val status = payload?.optString("status").orEmpty()
                if (status == "ok") {
                    true
                } else {
                    AppLog.d("rt join $status ${payload?.optJSONObject("response")?.optString("error").orEmpty().take(80)}")
                    false
                }
            }
        }
        else -> false
    }
}

internal suspend fun Social.realtimeComments(kind: String, id: Int, knownIds: () -> Set<Long>, onChange: () -> Unit) { if (!enabled) return
    val wsUrl = BuildConfig.SUPABASE_URL.trimEnd('/').replaceFirst("https://", "wss://") +
        "/realtime/v1/websocket?apikey=" + BuildConfig.SUPABASE_ANON_KEY + "&vsn=1.0.0"
    var backoffMs = 1_000L
    while (currentCoroutineContext().isActive) {
        val (at, _) = session() ?: return
        val changed = Channel<Unit>(Channel.CONFLATED)
        val closed = CompletableDeferred<Unit>()
        val openedAt = AtomicLong(0)
        val ref = AtomicLong(1)
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                openedAt.set(System.currentTimeMillis())
                val payload = JSONObject()
                    .put("access_token", at)
                    .put("config", JSONObject()
                        .put("broadcast", JSONObject().put("ack", false).put("self", false))
                        .put("presence", JSONObject().put("enabled", false))
                        .put("postgres_changes", JSONArray()
                            .put(JSONObject()
                                .put("event", "*")
                                .put("schema", "public")
                                .put("table", "comments")
                                .put("filter", "kind=eq.$kind,tmdb_id=eq.$id"))
                            .put(JSONObject()
                                .put("event", "*")
                                .put("schema", "public")
                                .put("table", "comment_likes"))))
                webSocket.send(JSONObject()
                    .put("topic", "realtime:public:comments")
                    .put("event", "phx_join")
                    .put("payload", payload)
                    .put("ref", ref.get().toString())
                    .put("join_ref", ref.get().toString())
                    .toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (rtChanged(text, knownIds)) changed.trySend(Unit)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                AppLog.d("rt close $code")
                closed.complete(Unit)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                AppLog.d("rt fail ${t.javaClass.simpleName} ${response?.code ?: 0}")
                closed.complete(Unit)
            }
        }
        val socket = realtimeClient.newWebSocket(Request.Builder().url(wsUrl).build(), listener)
        try {
            coroutineScope {
                val collector = launch {
                    while (isActive) {
                        changed.receive()
                        while (true) {
                            withTimeoutOrNull(300) { changed.receive() } ?: break
                        }
                        onChange()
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
        if (openedAt.get() > 0 && System.currentTimeMillis() - openedAt.get() > 10_000) backoffMs = 1_000L
        delay(backoffMs)
        backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
    }
}

private fun rtDevChanged(text: String): Boolean {
    val o = runCatching { JSONObject(text) }.getOrNull() ?: return false
    return when (o.optString("event")) {
        "postgres_changes" -> {
            val table = o.optJSONObject("payload")?.optJSONObject("data")?.optString("table").orEmpty()
            table.isEmpty() || table == "dev_messages" ||
                table == "dev_message_reactions" || table == "dev_thread_logs"
        }
        "phx_reply" -> {
            if (!o.optString("topic").startsWith("realtime:")) false
            else {
                val payload = o.optJSONObject("payload")
                val status = payload?.optString("status").orEmpty()
                if (status == "ok") true
                else {
                    AppLog.d("dev rt join $status ${payload?.optJSONObject("response")?.optString("error").orEmpty().take(80)}")
                    false
                }
            }
        }
        else -> false
    }
}

internal suspend fun Social.realtimeDevMessages(onChange: () -> Unit) {
    if (!enabled) return
    val wsUrl = BuildConfig.SUPABASE_URL.trimEnd('/').replaceFirst("https://", "wss://") +
        "/realtime/v1/websocket?apikey=" + BuildConfig.SUPABASE_ANON_KEY + "&vsn=1.0.0"
    var backoffMs = 1_000L
    while (currentCoroutineContext().isActive) {
        val (at, _) = session() ?: return
        val changed = Channel<Unit>(Channel.CONFLATED)
        val closed = CompletableDeferred<Unit>()
        val openedAt = AtomicLong(0)
        val ref = AtomicLong(1)
        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                openedAt.set(System.currentTimeMillis())
                val payload = JSONObject()
                    .put("access_token", at)
                    .put("config", JSONObject()
                        .put("broadcast", JSONObject().put("ack", false).put("self", false))
                        .put("presence", JSONObject().put("enabled", false))
                        .put("postgres_changes", JSONArray()
                            .put(JSONObject()
                                .put("event", "*")
                                .put("schema", "public")
                                .put("table", "dev_messages"))
                            .put(JSONObject()
                                .put("event", "*")
                                .put("schema", "public")
                                .put("table", "dev_message_reactions"))
                            .put(JSONObject()
                                .put("event", "*")
                                .put("schema", "public")
                                .put("table", "dev_thread_logs"))))
                webSocket.send(JSONObject()
                    .put("topic", "realtime:public:dev_messages")
                    .put("event", "phx_join")
                    .put("payload", payload)
                    .put("ref", ref.get().toString())
                    .put("join_ref", ref.get().toString())
                    .toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (rtDevChanged(text)) changed.trySend(Unit)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                AppLog.d("dev rt close $code")
                closed.complete(Unit)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                AppLog.d("dev rt fail ${t.javaClass.simpleName} ${response?.code ?: 0}")
                closed.complete(Unit)
            }
        }
        val socket = realtimeClient.newWebSocket(Request.Builder().url(wsUrl).build(), listener)
        try {
            coroutineScope {
                val collector = launch {
                    while (isActive) {
                        changed.receive()
                        while (true) {
                            withTimeoutOrNull(300) { changed.receive() } ?: break
                        }
                        onChange()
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
        if (openedAt.get() > 0 && System.currentTimeMillis() - openedAt.get() > 10_000) backoffMs = 1_000L
        delay(backoffMs)
        backoffMs = (backoffMs * 2).coerceAtMost(30_000L)
    }
}

package dev.phantomwatch.social

import android.content.Context
import android.content.SharedPreferences
import dev.phantomwatch.BuildConfig
import dev.phantomwatch.R
import dev.phantomwatch.core.AppLog
import dev.phantomwatch.core.Http
import androidx.compose.ui.graphics.ImageBitmap
import dev.phantomwatch.data.Account
import java.time.OffsetDateTime
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject

internal object Social {
    const val LIKE = 1
    const val DISLIKE = -1
    const val REACTION = 2

    fun reactionValue(index: Int): Int = REACTION + index

    data class Stats(
        val likes: Int = 0,
        val dislikes: Int = 0,
        val mine: Int = 0,
        val comments: Int = 0,
        val reactions: List<Int> = emptyList(),
        val reactionCounts: Map<Int, Int> = emptyMap(),
    ) {
        val reactionTotal: Int get() = reactionCounts.values.sum()

        fun toggled(value: Int): Stats {
            fun up(v: Int) = if (v > 0) 1 else 0
            fun down(v: Int) = if (v < 0) 1 else 0
            val counts = reactionCounts.toMutableMap()
            fun dec(v: Int) {
                if (v !in REACTION..8) return
                val n = (counts[v] ?: 0) - 1
                if (n > 0) counts[v] = n else counts.remove(v)
            }
            fun inc(v: Int) {
                if (v in REACTION..8) counts[v] = (counts[v] ?: 0) + 1
            }
            if (value == mine) dec(value) else {
                dec(mine)
                inc(value)
            }
            val nextCounts = counts.toMap()
            val nextReactions = if (reactions.isEmpty() || reactionCounts.isNotEmpty()) {
                StatsCodec.topReactions(nextCounts)
            } else {
                reactions
            }
            return if (value == mine) copy(
                mine = 0,
                likes = (likes - up(value)).coerceAtLeast(0),
                dislikes = (dislikes - down(value)).coerceAtLeast(0),
                reactions = nextReactions,
                reactionCounts = nextCounts,
            ) else copy(
                mine = value,
                likes = (likes + up(value) - up(mine)).coerceAtLeast(0),
                dislikes = (dislikes + down(value) - down(mine)).coerceAtLeast(0),
                reactions = nextReactions,
                reactionCounts = nextCounts,
            )
        }
    }

    data class Reactor(val userId: String, val name: String, val reaction: Int, val avatar: String? = null)

    data class Comment(
        val id: Long,
        val body: String,
        val at: Long,
        val author: String,
        val parent: Long,
        val mine: Boolean = false,
        val likes: Int = 0,
        val reaction: Int = 0,
        val avatar: String? = null,
        val image: String? = null,
        val edited: Boolean = false,
        val developer: Boolean = false,
        val reactions: List<Int> = emptyList(),
        val pending: Boolean = false,
        val localImage: ImageBitmap? = null,
        val handle: String? = null,
    )

    enum class ReportReason(val wire: String) {
        SPAM("spam"), HARASSMENT("harassment"), SPOILER("spoiler"), OTHER("other"),
    }
    data class Page(val items: List<Comment>, val total: Int)

    internal class Resp(val code: Int, val body: String, val headers: Map<String, String>)

    private val json = "application/json".toMediaType()
    private val lock = Mutex()
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val statsCache = java.util.concurrent.ConcurrentHashMap<String, Stats>()
    private val statsSeq = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val commentsCache = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val statsFetchedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val countFetchedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val pageCache: MutableMap<String, Page> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, Page>(16, 0.75f, true) {
            override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Page>?): Boolean {
                if (size <= 8) return false
                e?.key?.let { StatsCodec.evictStoredPage(it) }
                return true
            }
        },
    )
    internal var prefs: SharedPreferences? = null

    private fun putStats(key: String, s: Stats) {
        statsCache[key] = s
        statsFetchedAt[key] = android.os.SystemClock.elapsedRealtime()
        prefs?.edit()?.putString("stats_$key", StatsCodec.toJson(s))?.apply()
    }

    private fun loadStats(key: String): Stats? {
        val s = prefs?.getString("stats_$key", null)?.let { StatsCodec.fromJson(it) } ?: return null
        statsCache[key] = s
        return s
    }

    fun cachedStats(kind: String, id: Int): Stats? {
        val s = statsCache["$kind:$id"] ?: loadStats("$kind:$id") ?: return null
        return commentsCache["$kind:$id"]?.let { s.copy(comments = it) } ?: s
    }

    fun cachedCommentCount(kind: String, id: Int): Int? = commentsCache["$kind:$id"]

    suspend fun preloadCounts(kind: String, id: Int) {
        if (!enabled || id <= 0) return
        if (cachedStats(kind, id) == null) stats(kind, id)
        commentCount(kind, id)
    }

    val enabled: Boolean
        get() = BuildConfig.SUPABASE_URL.startsWith("https://") && BuildConfig.SUPABASE_ANON_KEY.isNotEmpty()

    fun init(ctx: Context) {
        prefs = ctx.applicationContext.getSharedPreferences("community", Context.MODE_PRIVATE)
        StatsCodec.prefs = prefs
        if (prefs?.getString("anon_id", null).isNullOrEmpty()) {
            prefs?.edit()?.putString("anon_id", java.util.UUID.randomUUID().toString())?.apply()
        }
    }

    fun me(): String? = prefs?.getString("uid", null)

    fun handle(): String? {
        prefs?.getString("display_name", null)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        return AnonNames.forId(me() ?: prefs?.getString("anon_id", null) ?: return null)
    }

    private fun avatarPref(uid: String? = me()): String = "avatar_key_" + (uid ?: "local")

    fun avatarKey(): String? = prefs?.getString(avatarPref(), null)?.takeIf { it.isNotEmpty() }

    fun setAvatarKey(key: String, pending: Boolean = false) {
        prefs?.edit()?.putString(avatarPref(), key)?.putBoolean(avatarPendingPref(), pending)?.apply()
    }

    // a pick made offline stays on this device until the row accepts it; remote must not win
    fun avatarPending(): Boolean = prefs?.getBoolean(avatarPendingPref(), false) == true

    fun setAvatarPending(pending: Boolean) {
        prefs?.edit()?.putBoolean(avatarPendingPref(), pending)?.apply()
    }

    private fun avatarPendingPref(): String = "avatar_pending_" + (me() ?: "local")

    suspend fun loadAvatarKey(): String? {
        val (at, uid) = session() ?: return null
        val r = call("/rest/v1/profiles?user_id=eq.$uid&select=avatar_key", "GET", at)
        if (r.code !in 200..299) return null
        return runCatching {
            val row = org.json.JSONArray(r.body).optJSONObject(0) ?: return null
            if (row.isNull("avatar_key")) null else row.optString("avatar_key").takeIf { it.isNotEmpty() }
        }.getOrDefault(null)
    }

    suspend fun updateName(name: String): Boolean {
        val (at, uid) = session() ?: return false
        val clean = name.trim()
        if (clean.length > 30) return false
        val body = JSONObject().put("data", JSONObject().put("full_name", clean)).toString()
        val r = call("/auth/v1/user", "PUT", at, body)
        if (r.code !in 200..299) {
            AppLog.d("community name ${r.code}")
            return false
        }
        val profileBody = JSONObject().put("user_id", uid)
            .put("display_name", if (clean.isEmpty()) JSONObject.NULL else clean).toString()
        val pr = call(
            "/rest/v1/profiles", "POST", at, profileBody,
            mapOf("Prefer" to "resolution=merge-duplicates,return=minimal"),
        )
        if (pr.code !in 200..299) {
            AppLog.d("community profile name ${pr.code}")
            return false
        }
        val edit = prefs?.edit()
        if (clean.isEmpty()) edit?.remove("display_name") else edit?.putString("display_name", clean)
        edit?.apply()
        return true
    }

    fun setDisplayName(name: String) {
        prefs?.edit()?.putString("display_name", name)?.apply()
    }

    suspend fun loadDisplayName(): String? {
        val (at, uid) = session() ?: return null
        val r = call("/rest/v1/profiles?user_id=eq.$uid&select=display_name", "GET", at)
        if (r.code !in 200..299) return null
        return runCatching {
            val o = JSONArray(r.body).optJSONObject(0) ?: return null
            if (o.isNull("display_name")) null else o.optString("display_name").trim().takeIf { it.isNotEmpty() }
        }.getOrDefault(null)
    }

    suspend fun saveAvatarKey(key: String): Boolean {
        val (at, uid) = session() ?: return false
        val body = JSONObject().put("user_id", uid).put("avatar_key", key).toString()
        val r = call(
            "/rest/v1/profiles", "POST", at, body,
            mapOf("Prefer" to "resolution=merge-duplicates,return=minimal"),
        )
        return r.code in 200..299
    }

    fun account(): Account? {
        val p = prefs ?: return null
        val email = p.getString("email", null)?.takeIf { it.isNotEmpty() } ?: return null
        return Account(
            name = p.getString("display_name", null).orEmpty(),
            email = email,
        )
    }

    suspend fun signInWithGoogle(idToken: String): Boolean {
        val p = prefs ?: return false
        val current = session()
        var oldToken = ""
        if (current != null) {
            oldToken = deletePushRegistration()
            val linked = anonLinkResult(current, idToken)
            if (linked != null) {
                if (linked && oldToken.isNotEmpty()) registerPushToken(oldToken)
                return linked
            }
        }
        val r = call(
            "/auth/v1/token?grant_type=id_token", "POST", null,
            JSONObject().put("provider", "google").put("id_token", idToken).toString(),
        )
        if (r.code !in 200..299) {
            AppLog.d("community google ${r.code} ${r.body.take(160)}")
            return false
        }
        val signed = runCatching { saveSession(p, JSONObject(r.body)) != null }.getOrDefault(false)
        if (signed && oldToken.isNotEmpty()) registerPushToken(oldToken)
        return signed
    }

    // null means not an anonymous session, or the link call itself failed and
    // the caller falls through to a plain sign-in; boolean once google answered
    private suspend fun anonLinkResult(current: Pair<String, String>, idToken: String): Boolean? {
        val (at, _) = current
        val me = call("/auth/v1/user", "GET", at)
        val anon = me.code in 200..299 &&
            runCatching { JSONObject(me.body).optBoolean("is_anonymous", false) }.getOrDefault(false)
        if (!anon) return null
        return linkGoogle(at, idToken)
    }

    private suspend fun linkGoogle(at: String, idToken: String): Boolean? {
        val linkBody = JSONObject().put("provider", "google").put("id_token", idToken)
            .put("link_identity", true).toString()
        val lr = call("/auth/v1/token?grant_type=id_token", "POST", at, linkBody)
        if (lr.code !in 200..299) {
            AppLog.d("community link ${lr.code} ${lr.body.take(160)}")
            return null
        }
        val p = prefs ?: return false
        return runCatching { saveSession(p, JSONObject(lr.body)) != null }.getOrDefault(false)
    }

    fun signOut() {
        val token = prefs?.getString("push_token", null).orEmpty()
        val at = prefs?.getString("at", null).orEmpty()
        if (token.isNotEmpty() && at.isNotEmpty()) {
            bgScope.launch {
                runCatching {
                    call(
                        "/rest/v1/device_tokens?token=eq.${android.net.Uri.encode(token)}",
                        "DELETE", at,
                    )
                }
            }
        }
        prefs?.edit()
            ?.remove("at")?.remove("rt")?.remove("uid")?.remove("exp")
            ?.remove("name")?.remove("email")?.remove("display_name")?.remove("role")
            ?.remove("push_token")?.remove("push_uid")?.apply()
        statsCache.clear()
        statsSeq.clear()
        commentsCache.clear()
        statsFetchedAt.clear()
        countFetchedAt.clear()
        pageCache.clear()
        StatsCodec.clearReactors()
        prefs?.edit()?.apply { prefs?.all?.keys?.filter { it.startsWith("stats_") || it.startsWith("reactors_") || it.startsWith("page_") }?.forEach { remove(it) } }?.apply()
    }

    internal fun validCommentBody(body: String): Boolean = body.isNotBlank() && body.trim().length <= 500

    fun ago(at: Long): String {
        if (at <= 0) return ""
        val d = System.currentTimeMillis() - at
        return when {
            d < 60_000 -> "now"
            d < 3_600_000 -> "${d / 60_000}m"
            d < 86_400_000 -> "${d / 3_600_000}h"
            d < 7 * 86_400_000 -> "${d / 86_400_000}d"
            else -> "${d / (7 * 86_400_000)}w"
        }
    }

    private fun rowStats(row: JSONObject): Stats {
        val counts = StatsCodec.parseReactionCounts(row.optJSONArray("reactions"))
        return Stats(
            row.optInt("likes"), row.optInt("dislikes"), row.optInt("mine"),
            reactions = StatsCodec.topReactions(counts), reactionCounts = counts,
        )
    }

    suspend fun stats(kind: String, id: Int): Stats? {
        val key = "$kind:$id"
        val at0 = statsFetchedAt[key]
        if (at0 != null && android.os.SystemClock.elapsedRealtime() - at0 < 60_000L) {
            cachedStats(kind, id)?.let { return it }
        }
        val seq0 = statsSeq[key] ?: 0
        val (at, _) = session() ?: return null
        val r = call(
            "/rest/v1/rpc/title_stats", "POST", at,
            JSONObject().put("p_kind", kind).put("p_tmdb", id).toString(),
        )
        if (r.code !in 200..299) return null
        if ((statsSeq[key] ?: 0) != seq0) return cachedStats(kind, id)
        val row = runCatching { JSONArray(r.body).optJSONObject(0) }.getOrNull() ?: return null
        val prevComments = commentsCache[key] ?: statsCache[key]?.comments ?: 0
        val merged = rowStats(row).copy(comments = prevComments)
        putStats(key, merged)
        return merged
    }

    suspend fun vote(kind: String, id: Int, value: Int): Stats? {
        val (at, meId) = session() ?: return null
        val r = call(
            "/rest/v1/rpc/cast_vote", "POST", at,
            JSONObject().put("p_kind", kind).put("p_tmdb", id).put("p_value", value).toString(),
        )
        if (r.code !in 200..299) return null
        val row = runCatching { JSONArray(r.body).optJSONObject(0) }.getOrNull() ?: return null
        val key = "$kind:$id"
        val prevComments = commentsCache[key] ?: statsCache[key]?.comments ?: 0
        val merged = rowStats(row).copy(comments = prevComments)
        putStats(key, merged)
        statsSeq[key] = (statsSeq[key] ?: 0) + 1
        StatsCodec.cachedReactors(kind, id)?.let { StatsCodec.putReactors(kind, id, StatsCodec.withMine(it, meId, merged.mine, avatarKey())) }
        return merged
    }

    fun preloadReactors(kind: String, id: Int) { if (enabled && id > 0 && StatsCodec.cachedReactors(kind, id) == null) bgScope.launch { titleReactors(kind, id) } }

    suspend fun titleReactors(kind: String, id: Int): List<Reactor>? {
        if (kind !in setOf("movie", "tv") || id <= 0) return null
        val (at, meId) = session() ?: return null
        val r = call(
            "/rest/v1/rpc/title_reactors", "POST", at,
            JSONObject().put("p_kind", kind).put("p_tmdb", id).toString(),
        )
        if (r.code !in 200..299) return null
        val raw = runCatching {
            val a = JSONArray(r.body)
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val uid = o.optString("user_id").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val v = o.optInt("value")
                if (v !in REACTION..8) return@mapNotNull null
                uid to v
            }
        }.getOrNull() ?: return null
        if (raw.isEmpty()) { StatsCodec.putReactors(kind, id, emptyList()); return emptyList() }
        val profiles = profileBits(raw.map { it.first }.distinct())
        val result = raw.map { (uid, v) ->
            Reactor(
                uid,
                if (uid == meId) "You"
                else profiles.names[uid]?.takeIf { it.isNotBlank() } ?: AnonNames.forId(uid),
                v,
                profiles.avatars[uid],
            )
        }
        StatsCodec.putReactors(kind, id, result)
        return result
    }

    suspend fun commentVote(comment: Long, value: Int): Stats? {
        val (at, _) = session() ?: return null
        if (comment <= 0 || value == 0 || value !in -1..8) return null
        val r = call(
            "/rest/v1/rpc/cast_comment_vote", "POST", at,
            JSONObject().put("p_comment", comment).put("p_value", value).toString(),
        )
        if (r.code !in 200..299) return null
        val row = runCatching { JSONArray(r.body).optJSONObject(0) }.getOrNull() ?: return null
        return Stats(row.optInt("likes"), row.optInt("dislikes"), row.optInt("mine"))
    }

    suspend fun commentCount(kind: String, id: Int): Int? {
        if (kind !in setOf("movie", "tv") || id <= 0) return null
        val cat = countFetchedAt["$kind:$id"]
        if (cat != null && android.os.SystemClock.elapsedRealtime() - cat < 60_000L) {
            commentsCache["$kind:$id"]?.let { return it }
        }
        val (at, _) = session() ?: return null
        val r = call(
            "/rest/v1/comments?kind=eq.$kind&tmdb_id=eq.$id&hidden=eq.false&moderation_status=eq.visible&select=id&limit=0",
            "GET", at, headers = mapOf("Prefer" to "count=exact"),
        )
        if (r.code !in 200..299) return null
        val total = r.headers["content-range"]?.substringAfter('/')?.toIntOrNull()
            ?: if (r.body == "[]") 0 else null
        if (total != null) {
            commentsCache["$kind:$id"] = total
            countFetchedAt["$kind:$id"] = android.os.SystemClock.elapsedRealtime()
            (statsCache["$kind:$id"] ?: loadStats("$kind:$id"))?.let { putStats("$kind:$id", it.copy(comments = total)) }
        }
        return total
    }

    fun cachedPage(kind: String, id: Int): Page? = pageCache["$kind:$id"] ?: StatsCodec.storedPage(kind, id)?.also { pageCache["$kind:$id"] = it }
    fun preloadComments(kind: String, id: Int) { if (enabled && id > 0 && cachedPage(kind, id) == null) bgScope.launch { comments(kind, id) } }

    suspend fun comments(kind: String, id: Int): Page? {
        val (at, _) = session() ?: return null
        val base = "/rest/v1/comments?kind=eq.$kind&tmdb_id=eq.$id" +
            "&hidden=eq.false&moderation_status=eq.visible&order=created_at.desc&limit=200"
        val headers = mapOf("Prefer" to "count=exact")
        // parent_id absent before reply migration; use flat shape
        val r = call("$base&select=id,body,created_at,user_id,parent_id,moderation_status,image_path,edited_at", "GET", at, headers = headers)
            .takeIf { it.code in 200..299 }
            ?: call("$base&select=id,body,created_at,user_id,image_path", "GET", at, headers = headers)
        if (r.code !in 200..299) return null
        val arr = runCatching { JSONArray(r.body) }.getOrNull() ?: return null
        val raw = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val uid = o.optString("user_id")
            Comment(
                id = o.optLong("id"),
                body = o.optString("body"),
                at = parseTime(o.optString("created_at")),
                author = if (uid == me()) handle().orEmpty() else AnonNames.forId(uid),
                parent = o.optLong("parent_id"),
                mine = uid == me(),
                image = if (o.isNull("image_path")) null else o.optString("image_path").takeIf { it.isNotEmpty() },
                edited = !o.isNull("edited_at") && o.optString("edited_at").isNotBlank(),
            ) to uid
        }
        val mineKey = avatarKey()
        val deferred = coroutineScope { async { profileBits(raw.map { it.second }.distinct()) } to async { commentStats(kind, id, at) } }
        val (profiles, votes) = deferred.first.await() to deferred.second.await()
        val items = commentItems(raw, profiles, mineKey, votes)
        val total = r.headers["content-range"]?.substringAfter('/')?.toIntOrNull() ?: items.size
        // a fresh fetch knows the real total, so the cached count refreshed here
        // instead of staying stale on player and clips until restart
        commentsCache["$kind:$id"] = total
        countFetchedAt["$kind:$id"] = android.os.SystemClock.elapsedRealtime()
        (statsCache["$kind:$id"] ?: loadStats("$kind:$id"))?.let { putStats("$kind:$id", it.copy(comments = total)) }
        return Page(items, total).also { pageCache["$kind:$id"] = it; StatsCodec.storePage(kind, id, it) }
    }

    private fun commentItems(
        raw: List<Pair<Comment, String>>,
        profiles: ProfileBits,
        mineKey: String?,
        votes: Map<Long, Stats>,
    ): List<Comment> = raw.map { (c, uid) ->
        val v = votes[c.id]
        c.copy(
            author = profiles.names[uid]?.takeIf { it.isNotBlank() } ?: c.author,
            handle = profiles.handles[uid],
            avatar = if (c.mine) mineKey ?: profiles.avatars[uid] else profiles.avatars[uid],
            likes = v?.likes ?: 0,
            reaction = v?.mine ?: 0,
            developer = uid in profiles.developers,
            reactions = v?.reactions ?: c.reactions,
        )
    }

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

    suspend fun watchComments(kind: String, id: Int, knownIds: () -> Set<Long>, onChange: () -> Unit) {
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

    private suspend fun commentStats(kind: String, id: Int, at: String): Map<Long, Stats> {
        val r = call(
            "/rest/v1/rpc/comment_stats", "POST", at,
            JSONObject().put("p_kind", kind).put("p_tmdb", id).toString(),
        )
        if (r.code !in 200..299) return emptyMap()
        return runCatching {
            val a = JSONArray(r.body)
            val out = HashMap<Long, Stats>()
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val top = o.optJSONArray("top_reactions")
                val reactions = if (top == null) emptyList() else (0 until top.length()).mapNotNull { i ->
                    top.optJSONObject(i)?.optInt("v")?.takeIf { it in REACTION..8 }
                }
                out[o.optLong("comment_id")] = Stats(
                    likes = o.optInt("likes"),
                    dislikes = o.optInt("dislikes"),
                    mine = o.optInt("mine"),
                    reactions = reactions,
                )
            }
            out
        }.getOrDefault(emptyMap())
    }

    internal data class ProfileBits(
        val avatars: Map<String, String> = emptyMap(),
        val developers: Set<String> = emptySet(),
        val names: Map<String, String> = emptyMap(),
        val handles: Map<String, String> = emptyMap(),
    )

    private suspend fun profileBits(ids: List<String>): ProfileBits {
        if (ids.isEmpty()) return ProfileBits()
        val (at, _) = session() ?: return ProfileBits()
        val csv = ids.joinToString(",") { "\"$it\"" }
        val full = call("/rest/v1/profiles?user_id=in.($csv)&select=user_id,avatar_key,role,display_name,handle", "GET", at)
        val withRole = if (full.code in 200..299) full
        else call("/rest/v1/profiles?user_id=in.($csv)&select=user_id,avatar_key,role,handle", "GET", at)
        val r = if (withRole.code in 200..299) withRole
        else call("/rest/v1/profiles?user_id=in.($csv)&select=user_id,avatar_key", "GET", at)
        if (r.code !in 200..299) return ProfileBits()
        return parseProfileBits(r.body)
    }

    internal fun parseProfileBits(body: String): ProfileBits = runCatching {
        val avatars = HashMap<String, String>()
        val developers = HashSet<String>()
        val names = HashMap<String, String>()
        val handles = HashMap<String, String>()
        val a = JSONArray(body)
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val uid = o.optString("user_id")
            if (!o.isNull("avatar_key")) {
                o.optString("avatar_key").takeIf { it.isNotEmpty() }?.let { avatars[uid] = it }
            }
            if (!o.isNull("role") && o.optString("role") == "developer") developers.add(uid)
            if (!o.isNull("display_name")) {
                o.optString("display_name").trim().takeIf { it.isNotEmpty() }?.let { names[uid] = it }
            }
            if (!o.isNull("handle")) {
                o.optString("handle").trim().takeIf { it.isNotEmpty() }?.let { handles[uid] = it }
            }
        }
        ProfileBits(avatars, developers, names, handles)
    }.getOrDefault(ProfileBits())

    fun imageUrl(path: String): String =
        BuildConfig.SUPABASE_URL.trimEnd('/') + "/storage/v1/object/public/comment-images/" + path

    suspend fun uploadImage(jpeg: ByteArray): String? {
        val (at, uid) = session() ?: return null
        val path = "$uid/${java.util.UUID.randomUUID()}.jpg"
        return withContext(Dispatchers.IO) {
            repeat(2) { attempt ->
                try {
                    val req = Request.Builder()
                        .url(BuildConfig.SUPABASE_URL.trimEnd('/') + "/storage/v1/object/comment-images/$path")
                        .header("apikey", BuildConfig.SUPABASE_ANON_KEY)
                        .header("Authorization", "Bearer $at")
                        .post(jpeg.toRequestBody("image/jpeg".toMediaType()))
                        .build()
                    val ok = Http.client.newCall(req).execute().use { it.isSuccessful }
                    if (ok) return@withContext path
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLog.d("community upload ${e.javaClass.simpleName}")
                }
                if (attempt == 0) delay(600)
            }
            null
        }
    }

    suspend fun deleteImage(path: String): Boolean {
        val (at, _) = session() ?: return false
        val r = call("/storage/v1/object/comment-images/$path", "DELETE", at)
        return r.code in 200..299
    }

    suspend fun post(kind: String, id: Int, text: String, parent: Long = 0, image: String? = null): Int? {
        val (at, _) = session() ?: return R.string.social_signin_unavailable
        val body = text.trim()
        if (kind !in setOf("movie", "tv") || id <= 0) return R.string.social_invalid_title
        if (!validCommentBody(body) && image == null) return R.string.social_bad_body
        if (body.length > 500) return R.string.social_bad_body
        val payload = JSONObject()
            .put("kind", kind).put("tmdb_id", id).put("body", body)
        if (parent > 0) payload.put("parent_id", parent)
        if (image != null) payload.put("image_path", image)
        val r = call(
            "/rest/v1/comments", "POST", at, payload.toString(),
            mapOf("Prefer" to "return=minimal"),
        )
        if (r.code in 200..299) bumpCommentCount(kind, id)
        return postError(r)
    }

    private fun bumpCommentCount(kind: String, id: Int) {
        val key = "$kind:$id"
        commentsCache[key]?.let { n -> commentsCache[key] = n + 1; statsCache[key]?.let { putStats(key, it.copy(comments = n + 1)) } }
    }

    private fun postError(r: Resp): Int? = when {
        r.code in 200..299 -> null
        r.body.contains("rate limit") || r.body.contains("wait before posting") || r.body.contains("slow down") -> R.string.social_rate_limited
        r.body.contains("invalid reply") -> R.string.social_reply_gone
        r.body.contains("invalid title") -> R.string.social_invalid_title
        r.body.contains("comment must be") -> R.string.social_bad_body
        else -> R.string.social_post_failed
    }

    suspend fun updateComment(id: Long, text: String): Int? {
        val (at, _) = session() ?: return R.string.social_signin_unavailable
        val body = text.trim()
        if (body.length > 500) return R.string.social_bad_body
        val payload = JSONObject().put("body", body)
        val r = call("/rest/v1/comments?id=eq.$id", "PATCH", at, payload.toString(), mapOf("Prefer" to "return=minimal"))
        return when {
            r.code in 200..299 -> null
            r.body.contains("only body") || r.body.contains("comment must be") -> R.string.social_bad_body
            else -> R.string.social_post_failed
        }
    }

    suspend fun deleteComment(id: Long): Boolean {
        val (at, _) = session() ?: return false
        if (id <= 0) return false
        val r = call(
            "/rest/v1/comments?id=eq.$id", "DELETE", at,
            headers = mapOf("Prefer" to "return=representation"),
        )
        if (r.code !in 200..299) return false
        val gone = r.body.isBlank() || r.body.trim() != "[]"
        if (gone) { commentsCache.clear(); pageCache.clear(); statsCache.keys.toList().forEach { k -> statsCache[k]?.let { putStats(k, it.copy(comments = 0)) } } }
        return gone
    }

    suspend fun reportComment(id: Long, reason: ReportReason, details: String = ""): Boolean {
        val (at, _) = session() ?: return false
        if (id <= 0 || details.length > 300) return false
        val r = call(
            "/rest/v1/rpc/report_comment", "POST", at,
            JSONObject().put("p_comment", id).put("p_reason", reason.wire)
                .put("p_details", details.trim()).toString(),
        )
        return r.code in 200..299
    }

    internal suspend fun session(): Pair<String, String>? {
        if (!enabled) return null
        val p = prefs ?: return null
        return lock.withLock {
            val now = System.currentTimeMillis()
            val at = p.getString("at", null)
            val uid = p.getString("uid", null)
            if (at != null && uid != null && p.getLong("exp", 0) - 60_000 > now) {
                return@withLock at to uid
            }
            p.getString("rt", null)?.let { refresh(it, p) }?.let { return@withLock it }
            signup(p)
        }
    }

    private suspend fun signup(p: SharedPreferences): Pair<String, String>? {
        val r = call("/auth/v1/signup", "POST", null, "{}")
        if (r.code !in 200..299) {
            AppLog.d("community signup ${r.code}")
            return null
        }
        return runCatching { saveSession(p, JSONObject(r.body)) }.getOrNull()
    }

    private suspend fun refresh(rt: String, p: SharedPreferences): Pair<String, String>? {
        val r = call(
            "/auth/v1/token?grant_type=refresh_token", "POST", null,
            JSONObject().put("refresh_token", rt).toString(),
        )
        if (r.code !in 200..299) return null
        return runCatching { saveSession(p, JSONObject(r.body)) }.getOrNull()
    }

    private fun saveSession(p: SharedPreferences, o: JSONObject): Pair<String, String>? {
        val at = o.optString("access_token").takeIf { it.isNotEmpty() } ?: return null
        val user = o.optJSONObject("user") ?: return null
        val uid = user.optString("id").takeIf { it.isNotEmpty() } ?: return null
        val exp = o.optLong("expires_at", 0).takeIf { it > 0 }
            ?: (System.currentTimeMillis() / 1000 + o.optLong("expires_in", 3600))
        val edit = p.edit()
            .putString("at", at)
            .putString("rt", o.optString("refresh_token"))
            .putString("uid", uid)
            .putLong("exp", exp * 1000)
        val email = user.optString("email").orEmpty()
        // google full name stays out of prefs; only an explicit rename is a display name
        if (email.isNotEmpty()) {
            edit.putString("email", email)
        }
        edit.apply()
        p.getString("avatar_key_local", null)?.let { guest ->
            if (p.getString(avatarPref(uid), null).isNullOrEmpty()) {
                p.edit().putString(avatarPref(uid), guest)
                    .putBoolean("avatar_pending_$uid", true)
                    .apply()
            }
            p.edit().remove("avatar_key_local").apply()
        }
        return at to uid
    }

    internal suspend fun call(
        path: String,
        method: String,
        bearer: String?,
        body: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): Resp = withContext(Dispatchers.IO) {
        try {
            val b = Request.Builder()
                .url(BuildConfig.SUPABASE_URL.trimEnd('/') + path)
                .header("apikey", BuildConfig.SUPABASE_ANON_KEY)
            if (bearer != null) b.header("Authorization", "Bearer $bearer")
            headers.forEach { (k, v) -> b.header(k, v) }
            when (method) {
                "POST" -> b.post((body ?: "{}").toRequestBody(json))
                "PATCH" -> b.patch((body ?: "{}").toRequestBody(json))
                "PUT" -> b.put((body ?: "{}").toRequestBody(json))
                "DELETE" -> b.delete()
                else -> b.get()
            }
            Http.client.newCall(b.build()).execute().use { r ->
                val h = r.headers.names().associate { it.lowercase() to r.header(it).orEmpty() }
                Resp(r.code, r.body?.string().orEmpty(), h)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.d("community ${e.javaClass.simpleName}")
            Resp(0, "", emptyMap())
        }
    }

    internal fun parseTime(s: String): Long =
        runCatching { OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrDefault(0L)
}

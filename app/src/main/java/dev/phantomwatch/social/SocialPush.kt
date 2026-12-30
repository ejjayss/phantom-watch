package dev.phantomwatch.social

import dev.phantomwatch.core.AppLog
import org.json.JSONArray
import org.json.JSONObject

internal val MentionHandle = Regex("^[A-Za-z0-9_]{3,30}$")

internal suspend fun Social.registerPushToken(token: String) {
    if (token.isBlank()) return
    val (at, uid) = session() ?: return
    val p = prefs ?: return
    if (p.getString("push_token", null) == token && p.getString("push_uid", null) == uid) {
        syncHandle()
        return
    }

    suspend fun postToken() = call(
        "/rest/v1/device_tokens", "POST", at,
        JSONObject()
            .put("token", token)
            .put("user_id", uid)
            .put("platform", "android")
            .toString(),
        mapOf("Prefer" to "resolution=merge-duplicates,return=minimal"),
    )
    var r = postToken()
    if (r.code !in 200..299) {
        // stranded by an earlier account switch: the row is owned by the old
        // uid, or prefs were cleared so we no longer know it, claim server
        // side (caller names the token) and retry the upsert once
        call(
            "/rest/v1/rpc/claim_push_token", "POST", at,
            JSONObject().put("p_token", token).toString(),
        )
        r = postToken()
    }
    if (r.code in 200..299) {
        p.edit()?.putString("push_token", token)?.putString("push_uid", uid)?.apply()
        syncHandle()
    }
}

// must run while the current session still owns the token row, otherwise
// the update rule rejects the delete after the account switches
internal suspend fun Social.deletePushRegistration(): String {
    val p = prefs ?: return ""
    val token = p.getString("push_token", null).orEmpty()
    if (token.isNotEmpty()) {
        session()?.let { (at, _) ->
            call(
                "/rest/v1/device_tokens?token=eq.${android.net.Uri.encode(token)}",
                "DELETE", at,
            )
        }
    }
    p.edit()?.remove("push_token")?.remove("push_uid")?.apply()
    return token
}

// server side mention matching needs a unique address: a valid display name
// when there is one, else the pseudonym salted with the uid prefix
internal suspend fun Social.syncHandle() {
    val (at, uid) = session() ?: return
    val name = prefs?.getString("display_name", null)?.trim().orEmpty()
    val fallback = AnonNames.forId(uid) + "_" + uid.take(4)
    val h = if (MentionHandle.matches(name)) name else fallback

    suspend fun postHandle(handle: String) = call(
        "/rest/v1/profiles", "POST", at,
        JSONObject().put("user_id", uid).put("handle", handle).toString(),
        mapOf("Prefer" to "resolution=merge-duplicates,return=minimal"),
    )
    val r = postHandle(h)
    // display name already taken as another user handle: keep the unique
    // pseudonym instead of silently staying mention less
    if (r.code !in 200..299 && h != fallback) postHandle(fallback)
}

internal suspend fun Social.loadNotifyPrefs(): Triple<Boolean, Boolean, Boolean>? {
    val (at, uid) = session() ?: return null
    val r = call(
        "/rest/v1/profiles?user_id=eq.$uid&select=notify_enabled,notify_replies,notify_mentions",
        "GET", at,
    )
    if (r.code !in 200..299) return null
    val o = runCatching { JSONArray(r.body).optJSONObject(0) }.getOrNull() ?: return null
    if (o.isNull("notify_replies")) return null
    return Triple(
        o.optBoolean("notify_enabled", true),
        o.optBoolean("notify_replies", true),
        o.optBoolean("notify_mentions", true),
    )
}

internal suspend fun Social.saveNotifyPref(
    all: Boolean? = null,
    replies: Boolean? = null,
    mentions: Boolean? = null,
) {
    val (at, uid) = session() ?: return
    val body = JSONObject().put("user_id", uid)
    if (all != null) body.put("notify_enabled", all)
    if (replies != null) body.put("notify_replies", replies)
    if (mentions != null) body.put("notify_mentions", mentions)
    call(
        "/rest/v1/profiles", "POST", at, body.toString(),
        mapOf("Prefer" to "resolution=merge-duplicates,return=minimal"),
    )
}

data class InboxItem(
    val id: Long,
    val kind: String,
    val title: String,
    val body: String,
    val avatarKey: String?,
    val mediaKind: String,
    val tmdbId: Int,
    val commentId: Long,
    val rootId: Long,
    val at: Long,
    val read: Boolean,
    val actorId: String? = null,
    val threadUser: String? = null,
)

internal suspend fun Social.fetchNotificationsRemote(limit: Int = 60): List<InboxItem> {
    val (at, _) = session() ?: return emptyList()
    val r = call(
        "/rest/v1/notifications?select=id,kind,title,body,actor_id,actor_avatar,media_kind,tmdb_id,comment_id" +
            ",root_id,created_at,read_at,thread_user_id&order=created_at.desc&limit=$limit",
        "GET", at,
    )
    if (r.code !in 200..299) return emptyList()
    val arr = runCatching { JSONArray(r.body) }.getOrDefault(JSONArray())
    return (0 until arr.length()).mapNotNull { i ->
        val o = arr.optJSONObject(i) ?: return@mapNotNull null
        InboxItem(
            id = o.optLong("id"),
            kind = o.optString("kind"),
            title = o.optString("title"),
            body = o.optString("body"),
            avatarKey = if (o.isNull("actor_avatar")) null
            else o.optString("actor_avatar").takeIf { it.isNotEmpty() },
            mediaKind = o.optString("media_kind"),
            tmdbId = o.optInt("tmdb_id"),
            commentId = o.optLong("comment_id"),
            rootId = o.optLong("root_id"),
            at = parseTime(o.optString("created_at")),
            read = !o.isNull("read_at"),
            actorId = o.optString("actor_id").takeIf { it.isNotBlank() && it != "null" },
            threadUser = o.optString("thread_user_id").takeIf { it.isNotBlank() && it != "null" },
        )
    }
}

internal suspend fun Social.markNotificationReadRemote(id: Long) {
    val (at, _) = session() ?: return
    call(
        "/rest/v1/notifications?id=eq.$id", "PATCH", at,
        JSONObject().put("read_at", java.time.Instant.now().toString()).toString(),
    )
}

internal fun Social.cachedDeveloper(): Boolean = prefs?.getString("role", null) == "developer"

internal suspend fun Social.loadRole(): Boolean {
    val (at, uid) = session() ?: return false
    val r = call("/rest/v1/profiles?user_id=eq.$uid&select=role", "GET", at)
    if (r.code !in 200..299) return cachedDeveloper()
    val o = runCatching { JSONArray(r.body).optJSONObject(0) }.getOrNull() ?: return false
    val role = if (o.isNull("role")) null else o.optString("role").takeIf { it.isNotEmpty() }
    prefs?.edit()?.putString("role", role ?: "")?.apply()
    return role == "developer"
}

internal suspend fun Social.sendAnnouncement(title: String, body: String, imageUrl: String): Boolean {
    val (at, _) = session() ?: return false
    val payload = JSONObject()
        .put("title", title.trim())
        .put("body", body.trim())
        .put("image_url", imageUrl.trim())
    val r = call("/functions/v1/broadcast", "POST", at, payload.toString())
    if (r.code !in 200..299) AppLog.d("broadcast ${r.code} ${r.body.take(120)}")
    return r.code in 200..299
}

internal suspend fun Social.markNotificationReadForComment(commentId: Long) {
    val (at, _) = session() ?: return
    call(
        "/rest/v1/notifications?comment_id=eq.$commentId&read_at=is.null", "PATCH", at,
        JSONObject().put("read_at", java.time.Instant.now().toString()).toString(),
    )
}

internal suspend fun Social.markDevNotificationsRead() {
    val (at, _) = session() ?: return
    call(
        "/rest/v1/notifications?kind=in.(dev_message,dev_reaction)&read_at=is.null", "PATCH", at,
        JSONObject().put("read_at", java.time.Instant.now().toString()).toString(),
    )
}

internal suspend fun Social.markAllNotificationsReadRemote() {
    val (at, uid) = session() ?: return
    call(
        "/rest/v1/notifications?user_id=eq.$uid&read_at=is.null", "PATCH", at,
        JSONObject().put("read_at", java.time.Instant.now().toString()).toString(),
    )
}

internal suspend fun Social.unreadNotificationCount(): Int {
    val (at, _) = session() ?: return 0
    val r = call(
        "/rest/v1/notifications?read_at=is.null&select=id&limit=0",
        "GET", at, headers = mapOf("Prefer" to "count=exact"),
    )
    if (r.code !in 200..299) return 0
    return r.headers["content-range"]?.substringAfter('/')?.toIntOrNull() ?: 0
}

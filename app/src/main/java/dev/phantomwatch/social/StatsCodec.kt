package dev.phantomwatch.social

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

internal object StatsCodec {
    fun parseReactionCounts(arr: JSONArray?): Map<Int, Int> {
        if (arr == null) return emptyMap()
        val out = LinkedHashMap<Int, Int>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val v = o.optInt("v")
            val n = o.optInt("n")
            if (v in Social.REACTION..8 && n > 0) out[v] = n
        }
        return out
    }

    fun sortedReactionCounts(counts: Map<Int, Int>): List<Pair<Int, Int>> = counts.entries
        .sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key })
        .map { it.key to it.value }

    fun topReactions(counts: Map<Int, Int>): List<Int> =
        sortedReactionCounts(counts).take(3).map { it.first }

    fun toJson(s: Social.Stats): String {
        val rc = JSONObject()
        s.reactionCounts.forEach { (v, n) -> rc.put(v.toString(), n) }
        return JSONObject()
            .put("likes", s.likes).put("dislikes", s.dislikes).put("mine", s.mine)
            .put("comments", s.comments)
            .put("reactions", rc)
            .toString()
    }

    fun fromJson(body: String): Social.Stats? = runCatching {
        val o = JSONObject(body)
        val rc = o.optJSONObject("reactions") ?: JSONObject()
        val counts = rc.keys().asSequence().mapNotNull { k ->
            val v = k.toIntOrNull() ?: return@mapNotNull null
            val n = rc.optInt(k)
            if (v in Social.REACTION..8 && n > 0) v to n else null
        }.toMap()
        Social.Stats(
            o.optInt("likes"), o.optInt("dislikes"), o.optInt("mine"), o.optInt("comments"),
            reactions = topReactions(counts), reactionCounts = counts,
        )
    }.getOrNull()

    private val reactors: MutableMap<String, List<Social.Reactor>> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, List<Social.Reactor>>(16, 0.75f, true) {
            override fun removeEldestEntry(e: MutableMap.MutableEntry<String, List<Social.Reactor>>?): Boolean {
                if (size <= 20) return false
                e?.key?.let { k ->
                    prefs?.edit()?.remove("reactors_${k.substringBeforeLast(":")}_${k.substringAfterLast(":")}")?.apply()
                }
                return true
            }
        },
    )

    var prefs: SharedPreferences? = null

    fun cachedReactors(kind: String, id: Int): List<Social.Reactor>? {
        val key = "$kind:$id"
        reactors[key]?.let { return it }
        val rows = prefs?.getString("reactors_${kind}_$id", null)?.let { reactorsFromJson(it) } ?: return null
        reactors[key] = rows
        return rows
    }

    fun putReactors(kind: String, id: Int, rows: List<Social.Reactor>) {
        reactors["$kind:$id"] = rows
        prefs?.edit()?.putString("reactors_${kind}_$id", reactorsToJson(rows))?.apply()
    }

    fun reactorsToJson(rows: List<Social.Reactor>): String {
        val a = JSONArray()
        rows.take(100).forEach { r -> a.put(JSONObject().put("u", r.userId).put("n", r.name).put("r", r.reaction).put("a", r.avatar.orEmpty())) }
        return a.toString()
    }

    fun reactorsFromJson(body: String): List<Social.Reactor>? = runCatching {
        val a = JSONArray(body)
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val uid = o.optString("u").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val v = o.optInt("r")
            if (v !in Social.REACTION..8) return@mapNotNull null
            Social.Reactor(uid, o.optString("n").takeIf { it.isNotEmpty() } ?: AnonNames.forId(uid), v, o.optString("a").takeIf { it.isNotEmpty() })
        }
    }.getOrNull()

    fun pageToJson(p: Social.Page): String {
        val items = JSONArray()
        p.items.forEach { c ->
            items.put(
                JSONObject()
                    .put("i", c.id).put("b", c.body).put("t", c.at).put("a", c.author)
                    .put("p", c.parent).put("m", c.mine).put("l", c.likes).put("r", c.reaction)
                    .put("v", c.avatar.orEmpty()).put("im", c.image.orEmpty())
                    .put("e", c.edited).put("d", c.developer)
                    .put("rs", JSONArray(c.reactions)).put("h", c.handle.orEmpty()),
            )
        }
        return JSONObject().put("n", p.total).put("items", items).toString()
    }

    fun pageFromJson(body: String): Social.Page? = runCatching {
        val o = JSONObject(body)
        val a = o.optJSONArray("items") ?: return null
        val items = (0 until a.length()).mapNotNull { idx ->
            val c = a.optJSONObject(idx) ?: return@mapNotNull null
            val rs = c.optJSONArray("rs")
            Social.Comment(
                id = c.optLong("i"), body = c.optString("b"), at = c.optLong("t"),
                author = c.optString("a"), parent = c.optLong("p"),
                mine = c.optBoolean("m"), likes = c.optInt("l"), reaction = c.optInt("r"),
                avatar = c.optString("v").takeIf { it.isNotEmpty() },
                image = c.optString("im").takeIf { it.isNotEmpty() },
                edited = c.optBoolean("e"), developer = c.optBoolean("d"),
                reactions = if (rs == null) emptyList() else (0 until rs.length()).map { rs.optInt(it) },
                handle = c.optString("h").takeIf { it.isNotEmpty() },
            )
        }
        Social.Page(items, o.optInt("n", items.size))
    }.getOrNull()

    fun storePage(kind: String, id: Int, page: Social.Page) {
        val body = pageToJson(page)
        if (body.length <= 512_000) prefs?.edit()?.putString("page_${kind}_$id", body)?.apply()
    }

    fun storedPage(kind: String, id: Int): Social.Page? =
        prefs?.getString("page_${kind}_$id", null)?.let { pageFromJson(it) }

    fun evictStoredPage(key: String) {
        prefs?.edit()?.remove("page_${key.substringBeforeLast(":")}_${key.substringAfterLast(":")}")?.apply()
    }

    fun clearReactors() = reactors.clear()

    fun withMine(rows: List<Social.Reactor>, uid: String?, mine: Int, avatar: String? = null): List<Social.Reactor> {
        if (uid == null) return rows
        val rest = rows.filter { it.userId != uid }
        return if (mine in Social.REACTION..8) listOf(Social.Reactor(uid, "You", mine, avatar)) + rest else rest
    }
}

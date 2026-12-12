package dev.phantomwatch.social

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
}

package dev.phantomwatch.data

import org.json.JSONArray
import org.json.JSONObject

object Downloads {
    internal const val PHANTOM_PREFIX = "Phantom Watch"

    internal fun encode(list: List<Recent>): String {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id)
                    .put("kind", it.kind)
                    .put("title", it.title)
                    .put("poster", it.poster.orEmpty())
                    .put("s", it.season)
                    .put("e", it.episode)
                    .put("uri", it.localUri.orEmpty())
                    .put("pos", it.positionMs)
                    .put("dur", it.durationMs),
            )
        }
        return arr.toString()
    }

    internal fun decode(raw: String?): List<Recent> = runCatching {
        val arr = JSONArray(raw ?: return emptyList())
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val uri = o.optString("uri")
            if (uri.isBlank()) return@mapNotNull null
            val s = o.optString("s")
            val e = o.optString("e")
            Recent(
                kind = o.optString("kind").ifBlank { if (s.isNotBlank()) "tv" else "movie" },
                id = o.optString("id"),
                title = o.optString("title"),
                poster = o.optString("poster").ifBlank { null },
                season = s,
                episode = e,
                positionMs = o.optLong("pos"),
                durationMs = o.optLong("dur"),
                localUri = uri,
            )
        }
    }.getOrDefault(emptyList())

    internal fun phantomDownload(name: String): Triple<String, Int, Int>? {
        if (!name.startsWith(PHANTOM_PREFIX, ignoreCase = true)) return null
        val stem = name.substringBeforeLast('.')
        val ep = Regex("""\sS(\d+)E(\d+)$""").find(stem)
        val title = (ep?.let { stem.removeRange(it.range) } ?: stem)
            .removePrefix("$PHANTOM_PREFIX - ")
            .removePrefix(PHANTOM_PREFIX)
            .trim().ifBlank { return null }
        return Triple(
            title,
            ep?.groupValues?.get(1)?.toIntOrNull() ?: 0,
            ep?.groupValues?.get(2)?.toIntOrNull() ?: 0,
        )
    }
}

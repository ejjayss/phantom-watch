package dev.phantomwatch.data

import dev.phantomwatch.json.JSONArray
import dev.phantomwatch.json.JSONObject

object ResumePolicy {
    const val MIN_MS = 10_000L
    const val END_SLACK_MS = 30_000L
    const val RECENT_MAX = 12

    // position at the very end reopens the episode at STATE_ENDED
    fun shouldClear(positionMs: Long, durationMs: Long): Boolean =
        positionMs < MIN_MS || (durationMs > 0 && positionMs >= durationMs - END_SLACK_MS)

    fun startAt(positionMs: Long, durationMs: Long): Long =
        if (shouldClear(positionMs, durationMs)) 0L else positionMs

    fun mergeRecent(list: List<Recent>, entry: Recent): List<Recent> =
        (listOf(entry) + list.filterNot { it.kind == entry.kind && it.id == entry.id }).take(RECENT_MAX)

    fun dropRecent(
        list: List<Recent>,
        kind: String,
        id: String,
        season: String,
        episode: String,
    ): List<Recent> =
        list.filterNot { it.kind == kind && it.id == id && it.season == season && it.episode == episode }

    fun encodeEntries(list: List<Recent>): JSONArray {
        val arr = JSONArray()
        list.forEach {
            arr.put(
                JSONObject()
                    .put("kind", it.kind)
                    .put("id", it.id)
                    .put("title", it.title)
                    .put("poster", it.poster.orEmpty())
                    .put("s", it.season)
                    .put("e", it.episode)
                    .put("pos", it.positionMs)
                    .put("dur", it.durationMs),
            )
        }
        return arr
    }

    fun decodeEntries(raw: String?): List<Recent> = runCatching {
        decodeEntries(JSONArray(raw ?: return emptyList()))
    }.getOrDefault(emptyList())

    fun decodeEntries(arr: JSONArray?): List<Recent> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            Recent(
                kind = o.optString("kind"),
                id = o.optString("id"),
                title = o.optString("title"),
                poster = o.optString("poster").ifBlank { null },
                season = o.optString("s"),
                episode = o.optString("e"),
                positionMs = o.optLong("pos"),
                durationMs = o.optLong("dur"),
            )
        }
    }
}

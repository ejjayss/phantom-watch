package dev.phantomwatch.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

// remembers where each title and episode was left
object Resume {
    private const val PREFS = "phantom_resume"
    private const val RECENT = "recent"

    // player saves on dispose after home read the list so the list has
    // to follow the store not load once
    var rev by mutableIntStateOf(0)
        private set

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun key(kind: String, id: String, season: String, episode: String) =
        "$kind|$id|$season|$episode"

    internal fun shouldClear(positionMs: Long, durationMs: Long): Boolean =
        ResumePolicy.shouldClear(positionMs, durationMs)

    internal fun startAt(positionMs: Long, durationMs: Long): Long =
        ResumePolicy.startAt(positionMs, durationMs)

    internal fun mergeRecent(list: List<Recent>, entry: Recent): List<Recent> =
        ResumePolicy.mergeRecent(list, entry)

    internal fun dropRecent(
        list: List<Recent>,
        kind: String,
        id: String,
        season: String,
        episode: String,
    ): List<Recent> =
        ResumePolicy.dropRecent(list, kind, id, season, episode)

    private fun encode(list: List<Recent>): String =
        ResumePolicy.encodeEntries(list).toString()

    internal fun decode(raw: String?): List<Recent> =
        ResumePolicy.decodeEntries(raw)

    internal fun recent(ctx: Context): List<Recent> =
        decode(prefs(ctx).getString(RECENT, null))

    fun position(ctx: Context, kind: String, id: String, season: String, episode: String): Long =
        prefs(ctx).getLong(key(kind, id, season, episode), 0L)

    @Synchronized
    fun clear(ctx: Context) {
        prefs(ctx).edit().clear().apply()
        rev++
    }

    @Synchronized
    fun remove(ctx: Context, kind: String, id: String, season: String, episode: String) {
        val p = prefs(ctx)
        p.edit()
            .remove(key(kind, id, season, episode))
            .putString(RECENT, encode(dropRecent(decode(p.getString(RECENT, null)), kind, id, season, episode)))
            .apply()
        rev++
    }

    @Synchronized
    internal fun restore(ctx: Context, list: List<Recent>) {
        val edit = prefs(ctx).edit()
        list.forEach { edit.putLong(key(it.kind, it.id, it.season, it.episode), it.positionMs) }
        edit.putString(RECENT, encode(list)).apply()
        rev++
    }

    @Synchronized
    fun save(
        ctx: Context,
        media: Title,
        season: String,
        episode: String,
        positionMs: Long,
        durationMs: Long = 0L,
    ) {
        val p = prefs(ctx)
        val k = key(media.kind, media.id, season, episode)
        val old = decode(p.getString(RECENT, null))
        if (shouldClear(positionMs, durationMs)) {
            p.edit()
                .remove(k)
                .putString(RECENT, encode(dropRecent(old, media.kind, media.id, season, episode)))
                .apply()
            rev++
            return
        }
        val entry = Recent(media.kind, media.id, media.title, media.poster, season, episode, positionMs, durationMs)
        p.edit()
            .putLong(k, positionMs)
            .putString(RECENT, encode(mergeRecent(old, entry)))
            .apply()
        rev++
    }
}

package dev.phantomwatch.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

// remembers where each title and episode was left
class ResumeRepository(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    init {
        StoreMigrations.stamp(prefs, "resume")
    }

    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version

    private fun key(kind: String, id: String, season: String, episode: String) =
        "$kind|$id|$season|$episode"

    fun recent(): List<Recent> = ResumePolicy.decodeEntries(prefs.getString(RECENT, null))

    fun position(kind: String, id: String, season: String, episode: String): Long =
        prefs.getLong(key(kind, id, season, episode), 0L)

    fun duration(kind: String, id: String, season: String, episode: String): Long =
        recent().firstOrNull {
            it.kind == kind && it.id == id && it.season == season && it.episode == episode
        }?.durationMs ?: 0L

    @Synchronized
    fun clear() {
        prefs.edit().clear().apply()
        _version.value++
    }

    @Synchronized
    fun remove(kind: String, id: String, season: String, episode: String) {
        val dropped = ResumePolicy.encodeEntries(ResumePolicy.dropRecent(recent(), kind, id, season, episode)).toString()
        prefs.edit()
            .remove(key(kind, id, season, episode))
            .putString(RECENT, dropped)
            .apply()
        _version.value++
    }

    @Synchronized
    fun restore(list: List<Recent>) {
        val edit = prefs.edit()
        list.forEach { edit.putLong(key(it.kind, it.id, it.season, it.episode), it.positionMs) }
        edit.putString(RECENT, ResumePolicy.encodeEntries(list).toString()).apply()
        _version.value++
    }

    @Synchronized
    fun save(
        media: Title,
        season: String,
        episode: String,
        positionMs: Long,
        durationMs: Long = 0L,
    ) {
        val k = key(media.kind, media.id, season, episode)
        val old = recent()
        if (ResumePolicy.shouldClear(positionMs, durationMs)) {
            prefs.edit()
                .remove(k)
                .putString(RECENT, ResumePolicy.encodeEntries(ResumePolicy.dropRecent(old, media.kind, media.id, season, episode)).toString())
                .apply()
            _version.value++
            return
        }
        val entry = Recent(media.kind, media.id, media.title, media.poster, season, episode, positionMs, durationMs)
        prefs.edit()
            .putLong(k, positionMs)
            .putString(RECENT, ResumePolicy.encodeEntries(ResumePolicy.mergeRecent(old, entry)).toString())
            .apply()
        _version.value++
    }

    private companion object {
        const val PREFS = "phantom_resume"
        const val RECENT = "recent"
    }
}

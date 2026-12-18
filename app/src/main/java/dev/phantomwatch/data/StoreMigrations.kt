package dev.phantomwatch.data

import android.content.SharedPreferences
import dev.phantomwatch.core.AppLog

// version stamp only for now: legacy stores read 0 and get stamped, shape changes add a step here with a fixture test
// newer store than the app reads tolerantly and keeps its stamp, stamping down would hide the downgrade from a newer build
object StoreMigrations {
    const val VERSION = 1
    const val KEY = "schema_v"

    enum class Decision { Current, Stamp, NewerThanApp }

    fun decision(stored: Int): Decision = when {
        stored == VERSION -> Decision.Current
        stored > VERSION -> Decision.NewerThanApp
        else -> Decision.Stamp
    }

    fun stamp(prefs: SharedPreferences, store: String) {
        val stored = prefs.getInt(KEY, 0)
        when (decision(stored)) {
            Decision.Current -> Unit
            Decision.Stamp -> prefs.edit().putInt(KEY, VERSION).apply()
            Decision.NewerThanApp -> AppLog.d("$store schema v$stored newer than app v$VERSION, reading tolerantly")
        }
    }
}

package dev.phantomwatch.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class SettingsRepository(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes

    // prefs holds listeners weakly, field keeps this one alive
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> _changes.value++ }

    init {
        StoreMigrations.stamp(prefs, "settings")
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun on(key: String, fallback: Boolean): Boolean =
        runCatching { prefs.getBoolean(key, fallback) }.getOrDefault(fallback)

    fun setOn(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    fun choice(key: String, fallback: Int): Int =
        runCatching { prefs.getInt(key, fallback) }.getOrDefault(fallback)

    fun setChoice(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
    }

    fun shareUsage(): Boolean = !prefs.getBoolean(TELEMETRY_OFF, false)

    fun setShareUsage(on: Boolean) {
        prefs.edit().putBoolean(TELEMETRY_OFF, !on).apply()
    }

    fun snapshot(): Map<String, Int> = mapOf(
        Settings.SUBS_ON to if (on(Settings.SUBS_ON, true)) 1 else 0,
        Settings.SUBS_SIZE to choice(Settings.SUBS_SIZE, Settings.SIZE_MEDIUM),
        Settings.SEEK_STEP to choice(Settings.SEEK_STEP, 1),
        Settings.NEXT_COUNT to choice(Settings.NEXT_COUNT, 1),
        Settings.STREAM_SOURCE to choice(Settings.STREAM_SOURCE, 0),
        Settings.SOURCE_AUDIO to choice(Settings.SOURCE_AUDIO, 0),
        Settings.SOURCE_SUB_LANG to choice(Settings.SOURCE_SUB_LANG, 0),
        Settings.SOURCE_AUDIO_LANG to choice(Settings.SOURCE_AUDIO_LANG, 0),
        SettingsKeys.SOURCE_SUB_LANGS to choice(SettingsKeys.SOURCE_SUB_LANGS, 0),
        SettingsKeys.SOURCE_AUDIO_LANGS to choice(SettingsKeys.SOURCE_AUDIO_LANGS, 0),
        Settings.SOURCE_QUALITY to choice(Settings.SOURCE_QUALITY, 0),
        Settings.SUBS_BG to choice(Settings.SUBS_BG, Settings.BG_DIM),
        Settings.SUBS_STYLE to choice(Settings.SUBS_STYLE, Settings.STYLE_OUTLINED),
        Settings.SAVE_HISTORY to if (on(Settings.SAVE_HISTORY, true)) 1 else 0,
        Settings.CONTINUE_WATCHING to if (on(Settings.CONTINUE_WATCHING, true)) 1 else 0,
        Settings.AUTOPLAY to if (on(Settings.AUTOPLAY, true)) 1 else 0,
        Settings.SKIP_INTRO to if (on(Settings.SKIP_INTRO, true)) 1 else 0,
        Settings.SHARE_USAGE to if (shareUsage()) 1 else 0,
        SettingsKeys.COUNTRY to choice(SettingsKeys.COUNTRY, 0),
        SettingsKeys.NOTIFY_REPLIES to if (on(SettingsKeys.NOTIFY_REPLIES, true)) 1 else 0,
        SettingsKeys.NOTIFY_MENTIONS to if (on(SettingsKeys.NOTIFY_MENTIONS, true)) 1 else 0,
        SettingsKeys.NOTIFY_ALL to if (on(SettingsKeys.NOTIFY_ALL, true)) 1 else 0,
        SettingsKeys.NOTIFY_RELEASES to if (on(SettingsKeys.NOTIFY_RELEASES, true)) 1 else 0,
        SettingsKeys.APP_LANG to choice(SettingsKeys.APP_LANG, 0),
    )

    fun applyValue(key: String, value: Int) {
        when (key) {
            Settings.SUBS_SIZE, Settings.SUBS_BG, Settings.SUBS_STYLE, Settings.SEEK_STEP,
            Settings.NEXT_COUNT, Settings.STREAM_SOURCE, Settings.SOURCE_AUDIO, Settings.SOURCE_QUALITY,
            Settings.SOURCE_SUB_LANG, Settings.SOURCE_AUDIO_LANG, SettingsKeys.COUNTRY,
            SettingsKeys.SOURCE_SUB_LANGS, SettingsKeys.SOURCE_AUDIO_LANGS, SettingsKeys.APP_LANG,
            -> setChoice(key, value)
            Settings.SHARE_USAGE -> setShareUsage(value != 0)
            else -> setOn(key, value != 0)
        }
    }

    private companion object {
        const val PREFS = "phantom_settings"
        const val TELEMETRY_OFF = "telemetry_off"
    }
}

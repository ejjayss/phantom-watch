package dev.phantomwatch.data

import android.content.Context
import dev.phantomwatch.ui.Geo

object Settings {
    private const val PREFS = "phantom_settings"

    const val SUBS_ON = SettingsKeys.SUBS_ON
    const val SUBS_SIZE = SettingsKeys.SUBS_SIZE
    const val SUBS_BG = SettingsKeys.SUBS_BG
    const val SUBS_STYLE = SettingsKeys.SUBS_STYLE
    const val SAVE_HISTORY = SettingsKeys.SAVE_HISTORY
    const val CONTINUE_WATCHING = SettingsKeys.CONTINUE_WATCHING
    const val AUTOPLAY = SettingsKeys.AUTOPLAY
    const val SKIP_INTRO = SettingsKeys.SKIP_INTRO
    const val SHARE_USAGE = SettingsKeys.SHARE_USAGE
    const val SEEK_STEP = SettingsKeys.SEEK_STEP
    const val NEXT_COUNT = SettingsKeys.NEXT_COUNT
    const val STREAM_SOURCE = SettingsKeys.STREAM_SOURCE
    const val SOURCE_AUDIO = SettingsKeys.SOURCE_AUDIO
    const val SOURCE_SUB_LANG = SettingsKeys.SOURCE_SUB_LANG
    const val SOURCE_AUDIO_LANG = SettingsKeys.SOURCE_AUDIO_LANG
    const val SOURCE_QUALITY = SettingsKeys.SOURCE_QUALITY

    const val SIZE_SMALL = 0
    const val SIZE_MEDIUM = 1
    const val SIZE_LARGE = 2

    val STEP_SECONDS = listOf(5, 10, 15, 30)
    val NEXT_SECONDS = listOf(5, 10, 15)

    // picker stores the row it got not the number on it
    fun seekSeconds(index: Int): Int = STEP_SECONDS.getOrElse(index) { 10 }

    fun nextSeconds(index: Int): Int = NEXT_SECONDS.getOrElse(index) { 10 }

    const val BG_OFF = 0
    const val BG_DIM = 1
    const val BG_SOLID = 2

    const val STYLE_BOXED = SettingsKeys.STYLE_BOXED
    const val STYLE_OUTLINED = SettingsKeys.STYLE_OUTLINED

    // applicationContext is null while the application is still being attached and the locale is read there
    fun prefs(ctx: Context) =
        (ctx.applicationContext ?: ctx).getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun langOrder(ctx: Context, listKey: String, primaryKey: String): List<Int> =
        initialLanguageOrder(
            choice(ctx, listKey, 0),
            choice(ctx, primaryKey, 0),
            regionLanguage(ctx),
            localeLanguageIndex(java.util.Locale.getDefault().toLanguageTag()),
        )

    private fun regionLanguage(ctx: Context): Int? {
        val code = Geo.overrideCode.takeIf { it.length == 2 } ?: run {
            val tm = ctx.getSystemService(Context.TELEPHONY_SERVICE) as? android.telephony.TelephonyManager
            sequenceOf(
                tm?.networkCountryIso,
                tm?.simCountryIso,
                android.content.res.Resources.getSystem().configuration.locales[0].country,
            )
                .firstOrNull { it != null && it.length == 2 }
        }
        return code?.let { regionLanguageIndex(it) }
    }

    fun subLangCodes(ctx: Context): List<String> =
        langOrder(ctx, SettingsKeys.SOURCE_SUB_LANGS, SOURCE_SUB_LANG).map { Languages.code(it) }

    fun audioLangCodes(ctx: Context): List<String> =
        langOrder(ctx, SettingsKeys.SOURCE_AUDIO_LANGS, SOURCE_AUDIO_LANG).map { Languages.code(it) }

    fun audioLangNames(ctx: Context): List<String> =
        langOrder(ctx, SettingsKeys.SOURCE_AUDIO_LANGS, SOURCE_AUDIO_LANG).map { Languages.name(it) }

    fun on(ctx: Context, key: String, fallback: Boolean): Boolean =
        runCatching { prefs(ctx).getBoolean(key, fallback) }.getOrDefault(fallback)

    fun setOn(ctx: Context, key: String, value: Boolean) {
        prefs(ctx).edit().putBoolean(key, value).apply()
    }

    // a pref stored under the wrong type must not take the process down on every launch
    fun choice(ctx: Context, key: String, fallback: Int): Int =
        runCatching { prefs(ctx).getInt(key, fallback) }.getOrDefault(fallback)

    fun setChoice(ctx: Context, key: String, value: Int) {
        prefs(ctx).edit().putInt(key, value).apply()
    }

    // a fraction of the picture lands under legibility floor on phone which
    // made all three sizes the same so the choice scales the size player picks
    const val SUBS_BASE_FRACTION = 0.0533f

    internal fun sizeScale(choice: Int): Float = when (choice) {
        SIZE_SMALL -> 0.82f
        SIZE_LARGE -> 1.22f
        else -> 1f
    }

    internal fun bgAlpha(choice: Int): Float = when (choice) {
        BG_OFF -> 0f
        BG_SOLID -> 0.95f
        else -> 0.80f
    }

    internal fun subsStyleScale(choice: Int): Float = if (choice == STYLE_OUTLINED) 1.14f else 1f
}

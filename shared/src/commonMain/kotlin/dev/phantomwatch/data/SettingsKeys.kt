package dev.phantomwatch.data

// one list for the store and setting ui: the two drifted apart once and every toggle
// silently wrote a key nothing read
object SettingsKeys {
    const val SUBS_ON = "subs_on"
    const val SUBS_SIZE = "subs_size"
    const val SUBS_BG = "subs_bg"
    const val SUBS_STYLE = "subs_style"
    const val STYLE_BOXED = 0
    const val STYLE_OUTLINED = 1
    const val SAVE_HISTORY = "save_history"
    const val CONTINUE_WATCHING = "continue_watching"
    const val AUTOPLAY = "autoplay"
    const val SKIP_INTRO = "skip_intro"
    const val SHARE_USAGE = "share_usage"
    const val SEEK_STEP = "seek_step"
    const val NEXT_COUNT = "next_count"
    const val STREAM_SOURCE = "stream_source"

    const val SOURCE_AUDIO = "source_audio"
    const val SOURCE_SUB_LANG = "source_sub_lang"
    const val SOURCE_AUDIO_LANG = "source_audio_lang"

    // packed preference lists for language screen, auxiliary state not catalog controls so they stay out of ALL
    const val SOURCE_SUB_LANGS = "source_sub_langs"
    const val SOURCE_AUDIO_LANGS = "source_audio_langs"
    const val SOURCE_QUALITY = "source_quality"
    const val COUNTRY = "country"
    const val NOTIFY_REPLIES = "notify_replies"
    const val NOTIFY_MENTIONS = "notify_mentions"
    const val NOTIFY_ALL = "notify_all"
    const val NOTIFY_RELEASES = "notify_releases"
    const val APP_LANG = "app_lang"

    val ALL = setOf(
        SUBS_ON, SUBS_SIZE, SUBS_BG, SUBS_STYLE, SAVE_HISTORY, CONTINUE_WATCHING,
        AUTOPLAY, SKIP_INTRO, SHARE_USAGE, SEEK_STEP, NEXT_COUNT, STREAM_SOURCE,
        SOURCE_AUDIO, SOURCE_SUB_LANG, SOURCE_AUDIO_LANG, SOURCE_QUALITY, COUNTRY,
        NOTIFY_REPLIES, NOTIFY_MENTIONS, NOTIFY_ALL, NOTIFY_RELEASES, APP_LANG,
    )
}

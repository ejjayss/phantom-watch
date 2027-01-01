package dev.phantomwatch.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import dev.phantomwatch.data.SettingsKeys
import dev.phantomwatch.res.Res
import dev.phantomwatch.res.app_lang_de
import dev.phantomwatch.res.app_lang_en
import dev.phantomwatch.res.app_lang_es
import dev.phantomwatch.res.app_lang_fr
import dev.phantomwatch.res.app_lang_hi
import dev.phantomwatch.res.app_lang_id
import dev.phantomwatch.res.app_lang_pt
import dev.phantomwatch.res.app_lang_ru
import dev.phantomwatch.res.app_lang_system
import dev.phantomwatch.res.app_lang_tl
import dev.phantomwatch.res.country_au
import dev.phantomwatch.res.country_auto
import dev.phantomwatch.res.country_ca
import dev.phantomwatch.res.country_gb
import dev.phantomwatch.res.country_id
import dev.phantomwatch.res.country_in
import dev.phantomwatch.res.country_jp
import dev.phantomwatch.res.country_kr
import dev.phantomwatch.res.country_my
import dev.phantomwatch.res.country_ph
import dev.phantomwatch.res.country_sg
import dev.phantomwatch.res.country_us
import dev.phantomwatch.res.dev_ann_section
import dev.phantomwatch.res.dev_ann_section_note
import dev.phantomwatch.res.ic_cat_about
import dev.phantomwatch.res.ic_cat_library
import dev.phantomwatch.res.ic_cat_notifications
import dev.phantomwatch.res.ic_cat_playback
import dev.phantomwatch.res.ic_cat_subtitles
import dev.phantomwatch.res.ic_cat_support
import dev.phantomwatch.res.ic_comment
import dev.phantomwatch.res.ic_history
import dev.phantomwatch.res.ic_lang
import dev.phantomwatch.res.ic_logs
import dev.phantomwatch.res.ic_quality
import dev.phantomwatch.res.ic_row_analytics
import dev.phantomwatch.res.ic_row_announce
import dev.phantomwatch.res.ic_row_caption_bg
import dev.phantomwatch.res.ic_row_cc
import dev.phantomwatch.res.ic_row_clock
import dev.phantomwatch.res.ic_row_countdown
import dev.phantomwatch.res.ic_row_country
import dev.phantomwatch.res.ic_row_download
import dev.phantomwatch.res.ic_row_forward
import dev.phantomwatch.res.ic_row_globe
import dev.phantomwatch.res.ic_row_lang
import dev.phantomwatch.res.ic_row_mention
import dev.phantomwatch.res.ic_row_message
import dev.phantomwatch.res.ic_row_open
import dev.phantomwatch.res.ic_row_play
import dev.phantomwatch.res.ic_row_refresh
import dev.phantomwatch.res.ic_row_seek
import dev.phantomwatch.res.ic_row_shield
import dev.phantomwatch.res.ic_row_tag
import dev.phantomwatch.res.ic_row_text
import dev.phantomwatch.res.ic_source_code
import dev.phantomwatch.res.ic_sources
import dev.phantomwatch.res.ic_stream_source
import dev.phantomwatch.res.ic_style
import dev.phantomwatch.res.ic_trash
import dev.phantomwatch.res.ic_version
import dev.phantomwatch.res.ic_whats_new
import dev.phantomwatch.res.you_about_licences
import dev.phantomwatch.res.you_about_licences_note
import dev.phantomwatch.res.you_about_logs
import dev.phantomwatch.res.you_about_logs_note
import dev.phantomwatch.res.you_about_update_now
import dev.phantomwatch.res.you_about_updates
import dev.phantomwatch.res.you_about_updates_note
import dev.phantomwatch.res.you_about_version
import dev.phantomwatch.res.you_about_whats_new
import dev.phantomwatch.res.you_about_whats_new_note
import dev.phantomwatch.res.you_app_lang
import dev.phantomwatch.res.you_app_lang_note
import dev.phantomwatch.res.you_library_clear
import dev.phantomwatch.res.you_library_continue
import dev.phantomwatch.res.you_library_continue_note
import dev.phantomwatch.res.you_library_history
import dev.phantomwatch.res.you_library_history_note
import dev.phantomwatch.res.you_notify_all
import dev.phantomwatch.res.you_notify_all_note
import dev.phantomwatch.res.you_notify_mentions
import dev.phantomwatch.res.you_notify_mentions_note
import dev.phantomwatch.res.you_notify_releases
import dev.phantomwatch.res.you_notify_releases_note
import dev.phantomwatch.res.you_notify_replies
import dev.phantomwatch.res.you_notify_replies_note
import dev.phantomwatch.res.you_playback_autoplay
import dev.phantomwatch.res.you_playback_autoplay_note
import dev.phantomwatch.res.you_playback_skip
import dev.phantomwatch.res.you_playback_skip_note
import dev.phantomwatch.res.you_playback_source
import dev.phantomwatch.res.you_playback_source_note
import dev.phantomwatch.res.you_player_countdown
import dev.phantomwatch.res.you_player_countdown_10
import dev.phantomwatch.res.you_player_countdown_15
import dev.phantomwatch.res.you_player_countdown_5
import dev.phantomwatch.res.you_player_countdown_note
import dev.phantomwatch.res.you_player_seek
import dev.phantomwatch.res.you_player_seek_10
import dev.phantomwatch.res.you_player_seek_15
import dev.phantomwatch.res.you_player_seek_30
import dev.phantomwatch.res.you_player_seek_5
import dev.phantomwatch.res.you_player_seek_note
import dev.phantomwatch.res.you_region_country
import dev.phantomwatch.res.you_region_country_note
import dev.phantomwatch.res.you_section_about
import dev.phantomwatch.res.you_section_about_blurb
import dev.phantomwatch.res.you_section_library
import dev.phantomwatch.res.you_section_library_blurb
import dev.phantomwatch.res.you_section_notifications
import dev.phantomwatch.res.you_section_notifications_blurb
import dev.phantomwatch.res.you_section_player
import dev.phantomwatch.res.you_section_player_blurb
import dev.phantomwatch.res.you_section_region
import dev.phantomwatch.res.you_section_region_blurb
import dev.phantomwatch.res.you_section_sources
import dev.phantomwatch.res.you_section_sources_blurb
import dev.phantomwatch.res.you_section_subtitles
import dev.phantomwatch.res.you_section_subtitles_blurb
import dev.phantomwatch.res.you_section_support
import dev.phantomwatch.res.you_section_support_blurb
import dev.phantomwatch.res.you_sources_footer
import dev.phantomwatch.res.you_sources_language
import dev.phantomwatch.res.you_sources_language_note
import dev.phantomwatch.res.you_sources_quality
import dev.phantomwatch.res.you_sources_quality_note
import dev.phantomwatch.res.you_sources_version
import dev.phantomwatch.res.you_sources_version_auto
import dev.phantomwatch.res.you_sources_version_dub
import dev.phantomwatch.res.you_sources_version_note
import dev.phantomwatch.res.you_sources_version_sub
import dev.phantomwatch.res.you_subs_background
import dev.phantomwatch.res.you_subs_bg_dim
import dev.phantomwatch.res.you_subs_bg_note
import dev.phantomwatch.res.you_subs_bg_off
import dev.phantomwatch.res.you_subs_bg_solid
import dev.phantomwatch.res.you_subs_on
import dev.phantomwatch.res.you_subs_on_note
import dev.phantomwatch.res.you_subs_size
import dev.phantomwatch.res.you_subs_size_large
import dev.phantomwatch.res.you_subs_size_medium
import dev.phantomwatch.res.you_subs_size_small
import dev.phantomwatch.res.you_subs_style
import dev.phantomwatch.res.you_subs_style_boxed
import dev.phantomwatch.res.you_subs_style_outlined
import dev.phantomwatch.res.you_support_get_phantom
import dev.phantomwatch.res.you_support_get_phantom_note
import dev.phantomwatch.res.you_support_open_phantom
import dev.phantomwatch.res.you_support_privacy
import dev.phantomwatch.res.you_support_privacy_note
import dev.phantomwatch.res.you_support_report
import dev.phantomwatch.res.you_support_report_note
import dev.phantomwatch.res.you_support_share
import dev.phantomwatch.res.you_support_share_note
import dev.phantomwatch.ui.countryChoiceCode
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource

sealed interface SettingItem {
    val title: StringResource
    val icon: DrawableResource
    val note: StringResource?

    data class Toggle(
        val key: String,
        override val title: StringResource,
        override val icon: DrawableResource,
        override val note: StringResource? = null,
        val default: Boolean = true,
    ) : SettingItem

    data class Choice(
        val key: String,
        override val title: StringResource,
        override val icon: DrawableResource,
        override val note: StringResource? = null,
        val options: List<StringResource>,
        val shortLabels: List<String>? = null,
        val default: Int = 0,
        val preview: Boolean = false,
    ) : SettingItem

    data class Value(
        override val title: StringResource,
        override val icon: DrawableResource,
        override val note: StringResource? = null,
        val value: String,
    ) : SettingItem

    data class Action(
        val action: SettingsAction,
        override val title: StringResource,
        override val icon: DrawableResource,
        override val note: StringResource? = null,
        val destructive: Boolean = false,
        val noteText: String? = null,
        val badge: Boolean = false,
        val animate: Boolean = false,
    ) : SettingItem
}

enum class SettingsAction {
    ClearHistory,
    WhatsNew,
    Updates,
    Licences,
    Privacy,
    ReportProblem,
    MessageDeveloper,
    GetPhantom,
    Announcements,
    PreferredLanguage,
    PreferredQuality,
    StreamSource,
    Logs,
}

data class SettingCategory(
    val id: String,
    val icon: DrawableResource,
    val title: StringResource,
    val blurb: StringResource,
    val items: List<SettingItem>,
    val iconScale: Float = 1f,
    val badge: Boolean = false,
    val footer: StringResource? = null,
)

fun settingsCatalog(
    version: String,
    update: String? = null,
    badgeAbout: Boolean = false,
    badgeUpdate: Boolean = false,
    phantomInstalled: Boolean = false,
    developer: Boolean = false,
    sourcePrefs: Boolean = true,
    logs: Boolean = true,
    appLanguage: Boolean = true,
): List<SettingCategory> = listOf(
    SettingCategory(
        id = "playback",
        icon = Res.drawable.ic_cat_playback,
        title = Res.string.you_section_player,
        blurb = Res.string.you_section_player_blurb,
        items = listOf(
            SettingItem.Toggle(
                SettingsKeys.AUTOPLAY,
                Res.string.you_playback_autoplay,
                Res.drawable.ic_row_play,
                Res.string.you_playback_autoplay_note,
            ),
            SettingItem.Toggle(
                SettingsKeys.SKIP_INTRO,
                Res.string.you_playback_skip,
                Res.drawable.ic_row_forward,
                Res.string.you_playback_skip_note,
            ),
            SettingItem.Choice(
                SettingsKeys.SEEK_STEP,
                Res.string.you_player_seek,
                Res.drawable.ic_row_seek,
                Res.string.you_player_seek_note,
                options = listOf(
                    Res.string.you_player_seek_5,
                    Res.string.you_player_seek_10,
                    Res.string.you_player_seek_15,
                    Res.string.you_player_seek_30,
                ),
                default = 1,
            ),
            SettingItem.Choice(
                SettingsKeys.NEXT_COUNT,
                Res.string.you_player_countdown,
                Res.drawable.ic_row_countdown,
                Res.string.you_player_countdown_note,
                options = listOf(
                    Res.string.you_player_countdown_5,
                    Res.string.you_player_countdown_10,
                    Res.string.you_player_countdown_15,
                ),
                default = 1,
            ),
        ),
        iconScale = 1.06f,
    ),
    SettingCategory(
        id = "subtitles",
        icon = Res.drawable.ic_cat_subtitles,
        title = Res.string.you_section_subtitles,
        blurb = Res.string.you_section_subtitles_blurb,
        items = listOf(
            SettingItem.Choice(
                SettingsKeys.SUBS_STYLE,
                Res.string.you_subs_style,
                Res.drawable.ic_style,
                options = listOf(
                    Res.string.you_subs_style_boxed,
                    Res.string.you_subs_style_outlined,
                ),
                default = 1,
                preview = true,
            ),
            SettingItem.Toggle(
                SettingsKeys.SUBS_ON,
                Res.string.you_subs_on,
                Res.drawable.ic_row_cc,
                Res.string.you_subs_on_note,
            ),
            SettingItem.Choice(
                SettingsKeys.SUBS_SIZE,
                Res.string.you_subs_size,
                Res.drawable.ic_row_text,
                options = listOf(
                    Res.string.you_subs_size_small,
                    Res.string.you_subs_size_medium,
                    Res.string.you_subs_size_large,
                ),
                default = 1,
            ),
            SettingItem.Choice(
                SettingsKeys.SUBS_BG,
                Res.string.you_subs_background,
                Res.drawable.ic_row_caption_bg,
                Res.string.you_subs_bg_note,
                options = listOf(
                    Res.string.you_subs_bg_off,
                    Res.string.you_subs_bg_dim,
                    Res.string.you_subs_bg_solid,
                ),
                default = 1,
            ),
        ),
    ),
    SettingCategory(
        id = "sources",
        icon = Res.drawable.ic_sources,
        title = Res.string.you_section_sources,
        blurb = Res.string.you_section_sources_blurb,
        footer = Res.string.you_sources_footer,
        items = buildList {
            if (sourcePrefs) {
                add(
                    SettingItem.Action(
                        SettingsAction.StreamSource,
                        Res.string.you_playback_source,
                        Res.drawable.ic_stream_source,
                        Res.string.you_playback_source_note,
                    ),
                )
                add(
                    SettingItem.Action(
                        SettingsAction.PreferredLanguage,
                        Res.string.you_sources_language,
                        Res.drawable.ic_lang,
                        Res.string.you_sources_language_note,
                    ),
                )
                add(
                    SettingItem.Choice(
                        SettingsKeys.SOURCE_AUDIO,
                        Res.string.you_sources_version,
                        Res.drawable.ic_version,
                        Res.string.you_sources_version_note,
                        options = listOf(
                            Res.string.you_sources_version_auto,
                            Res.string.you_sources_version_sub,
                            Res.string.you_sources_version_dub,
                        ),
                        default = 0,
                    ),
                )
                add(
                    SettingItem.Action(
                        SettingsAction.PreferredQuality,
                        Res.string.you_sources_quality,
                        Res.drawable.ic_quality,
                        Res.string.you_sources_quality_note,
                    ),
                )
            }
        },
    ),
    SettingCategory(
        id = "library",
        icon = Res.drawable.ic_cat_library,
        title = Res.string.you_section_library,
        blurb = Res.string.you_section_library_blurb,
        items = listOf(
            SettingItem.Toggle(
                SettingsKeys.CONTINUE_WATCHING,
                Res.string.you_library_continue,
                Res.drawable.ic_row_clock,
                Res.string.you_library_continue_note,
            ),
            SettingItem.Toggle(
                SettingsKeys.SAVE_HISTORY,
                Res.string.you_library_history,
                Res.drawable.ic_history,
                Res.string.you_library_history_note,
            ),
            SettingItem.Action(
                SettingsAction.ClearHistory,
                Res.string.you_library_clear,
                Res.drawable.ic_trash,
                destructive = true,
            ),
        ),
    ),
    SettingCategory(
        id = "notifications",
        icon = Res.drawable.ic_cat_notifications,
        title = Res.string.you_section_notifications,
        blurb = Res.string.you_section_notifications_blurb,
        iconScale = 1.18f,
        items = buildList {
            if (developer) {
                add(
                    SettingItem.Action(
                        SettingsAction.Announcements,
                        Res.string.dev_ann_section,
                        Res.drawable.ic_row_announce,
                        Res.string.dev_ann_section_note,
                    ),
                )
            }
            addAll(
                listOf(
                    SettingItem.Toggle(
                        SettingsKeys.NOTIFY_ALL,
                        Res.string.you_notify_all,
                        Res.drawable.ic_cat_notifications,
                        Res.string.you_notify_all_note,
                    ),
                    SettingItem.Toggle(
                        SettingsKeys.NOTIFY_REPLIES,
                        Res.string.you_notify_replies,
                        Res.drawable.ic_comment,
                        Res.string.you_notify_replies_note,
                    ),
                    SettingItem.Toggle(
                        SettingsKeys.NOTIFY_MENTIONS,
                        Res.string.you_notify_mentions,
                        Res.drawable.ic_row_mention,
                        Res.string.you_notify_mentions_note,
                    ),
                    SettingItem.Toggle(
                        SettingsKeys.NOTIFY_RELEASES,
                        Res.string.you_notify_releases,
                        Res.drawable.ic_row_tag,
                        Res.string.you_notify_releases_note,
                    ),
                ),
            )
        },
    ),
    SettingCategory(
        id = "region",
        icon = Res.drawable.ic_row_globe,
        title = Res.string.you_section_region,
        blurb = Res.string.you_section_region_blurb,
        items = listOfNotNull(
            if (appLanguage) {
                SettingItem.Choice(
                    SettingsKeys.APP_LANG,
                    Res.string.you_app_lang,
                    Res.drawable.ic_row_lang,
                    Res.string.you_app_lang_note,
                    options = listOf(
                        Res.string.app_lang_system, Res.string.app_lang_en, Res.string.app_lang_ru,
                        Res.string.app_lang_es, Res.string.app_lang_pt, Res.string.app_lang_fr,
                        Res.string.app_lang_de, Res.string.app_lang_id, Res.string.app_lang_tl,
                        Res.string.app_lang_hi,
                    ),
                    shortLabels = listOf("auto", "EN", "RU", "ES", "PT", "FR", "DE", "ID", "FIL", "HI"),
                    default = 0,
                )
            } else {
                null
            },
            SettingItem.Choice(
                SettingsKeys.COUNTRY,
                Res.string.you_region_country,
                Res.drawable.ic_row_country,
                Res.string.you_region_country_note,
                options = listOf(
                    Res.string.country_auto, Res.string.country_ph, Res.string.country_us,
                    Res.string.country_gb, Res.string.country_jp, Res.string.country_kr,
                    Res.string.country_au, Res.string.country_ca, Res.string.country_in,
                    Res.string.country_id, Res.string.country_sg, Res.string.country_my,
                ),
                shortLabels = (0 until 12).map(::countryChoiceCode),
            ),
        ),
    ),
    SettingCategory(
        id = "support",
        icon = Res.drawable.ic_cat_support,
        title = Res.string.you_section_support,
        blurb = Res.string.you_section_support_blurb,
        items = listOf(
            SettingItem.Action(
                SettingsAction.Privacy,
                Res.string.you_support_privacy,
                Res.drawable.ic_row_shield,
                Res.string.you_support_privacy_note,
            ),
            SettingItem.Toggle(
                SettingsKeys.SHARE_USAGE,
                Res.string.you_support_share,
                Res.drawable.ic_row_analytics,
                Res.string.you_support_share_note,
            ),
            SettingItem.Action(
                SettingsAction.ReportProblem,
                Res.string.you_support_report,
                Res.drawable.ic_row_message,
                Res.string.you_support_report_note,
            ),
            SettingItem.Action(
                SettingsAction.GetPhantom,
                if (phantomInstalled) Res.string.you_support_open_phantom else Res.string.you_support_get_phantom,
                if (phantomInstalled) Res.drawable.ic_row_open else Res.drawable.ic_row_download,
                Res.string.you_support_get_phantom_note,
                animate = true,
            ),
        ),
        iconScale = 1.1f,
    ),
    SettingCategory(
        id = "about",
        icon = Res.drawable.ic_cat_about,
        title = Res.string.you_section_about,
        blurb = Res.string.you_section_about_blurb,
        badge = badgeAbout,
        items = buildList {
            add(SettingItem.Value(Res.string.you_about_version, Res.drawable.ic_cat_about, value = version))
            add(
                SettingItem.Action(
                    SettingsAction.Updates,
                    if (update != null) Res.string.you_about_update_now else Res.string.you_about_updates,
                    Res.drawable.ic_row_refresh,
                    if (update != null) null else Res.string.you_about_updates_note,
                    noteText = update?.let { "Version $it is available" },
                    badge = badgeUpdate,
                ),
            )
            add(
                SettingItem.Action(
                    SettingsAction.WhatsNew,
                    Res.string.you_about_whats_new,
                    Res.drawable.ic_whats_new,
                    Res.string.you_about_whats_new_note,
                ),
            )
            if (logs) {
                add(
                    SettingItem.Action(
                        SettingsAction.Logs,
                        Res.string.you_about_logs,
                        Res.drawable.ic_logs,
                        Res.string.you_about_logs_note,
                    ),
                )
            }
            add(
                SettingItem.Action(
                    SettingsAction.Licences,
                    Res.string.you_about_licences,
                    Res.drawable.ic_source_code,
                    Res.string.you_about_licences_note,
                ),
            )
        },
        iconScale = 1.06f,
    ),
)

// the comments action sheet in the app module draws this same trash
val trashIcon: DrawableResource get() = Res.drawable.ic_trash

@Composable
fun trashPainter(): Painter = painterResource(Res.drawable.ic_trash)

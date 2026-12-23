package dev.phantomwatch.ui.settings

import dev.phantomwatch.data.SettingsKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCatalogTest {
    private val catalog = settingsCatalog(version = "1.0 (1)")

    private fun keys(): List<String> = catalog.flatMap { it.items }.flatMap { item ->
        when (item) {
            is SettingItem.Toggle -> listOf(item.key)
            is SettingItem.Choice -> listOf(item.key)
            // action opens language screen that writes these keys, stream source opens its order screen
            is SettingItem.Action -> when (item.action) {
                SettingsAction.PreferredLanguage -> listOf(SettingsKeys.SOURCE_SUB_LANG, SettingsKeys.SOURCE_AUDIO_LANG)
                SettingsAction.PreferredQuality -> listOf(SettingsKeys.SOURCE_QUALITY)
                SettingsAction.StreamSource -> listOf(SettingsKeys.STREAM_SOURCE)
                else -> emptyList()
            }
            else -> emptyList()
        }
    }

    @Test
    fun everyControlWritesAKnownKey() {
        val keys = keys()
        assertTrue(keys.isNotEmpty())
        assertEquals(emptySet<String>(), keys.toSet() - SettingsKeys.ALL)
    }

    @Test
    fun everyKnownKeyHasAControl() {
        assertEquals(SettingsKeys.ALL, keys().toSet())
    }

    @Test
    fun noKeyIsShownTwice() {
        val keys = keys()
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun categoriesKeepTheirOrder() {
        assertEquals(
            listOf("playback", "subtitles", "sources", "library", "notifications", "region", "support", "about"),
            catalog.map { it.id },
        )
    }

    @Test
    fun searchFindsByKeyWords() {
        val hits = settingsHits(catalog, "subs size")
        assertTrue(hits.any { it.category.id == "subtitles" && (it.item as? SettingItem.Choice)?.key == SettingsKeys.SUBS_SIZE })
    }

    @Test
    fun searchFindsActionByNameWords() {
        val hits = settingsHits(catalog, "clear history")
        assertTrue(hits.any { (it.item as? SettingItem.Action)?.action == SettingsAction.ClearHistory })
    }

    @Test
    fun searchBlankAndNonsenseFindNothing() {
        assertTrue(settingsHits(catalog, "  ").isEmpty())
        assertTrue(settingsHits(catalog, "zzqqx").isEmpty())
    }

    @Test
    fun webHidesUnsupportedSourceActions() {
        val items = settingsCatalog(version = "1.0 (1)", sourcePrefs = false).flatMap { it.items }
        assertTrue(items.none { (it as? SettingItem.Action)?.action == SettingsAction.StreamSource })
    }

    @Test
    fun webHidesLogs() {
        val items = settingsCatalog(version = "1.0 (1)", logs = false).flatMap { it.items }
        assertTrue(items.none { (it as? SettingItem.Action)?.action == SettingsAction.Logs })
    }

    @Test
    fun versionReachesTheScreen() {
        val values = catalog.flatMap { it.items }.filterIsInstance<SettingItem.Value>()
        assertTrue(values.any { it.value == "1.0 (1)" })
    }
}

package dev.phantomwatch.ui.settings

import dev.phantomwatch.data.SettingsKeys
import dev.phantomwatch.res.Res
import dev.phantomwatch.res.you_subs_size
import kotlin.test.Test
import kotlin.test.assertTrue

class SettingHitTest {
    @Test
    fun visibleLabelMatches() {
        val catalog = settingsCatalog(version = "1.0")
        val labels = mapOf(Res.string.you_subs_size.key to "Text size")
        val hits = settingsHits(catalog, "text size", labels)
        assertTrue(hits.any { (it.item as? SettingItem.Choice)?.key == SettingsKeys.SUBS_SIZE })
    }
}

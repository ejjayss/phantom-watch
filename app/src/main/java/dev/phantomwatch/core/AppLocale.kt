package dev.phantomwatch.core

import android.content.Context
import android.content.res.Configuration
import dev.phantomwatch.data.AppLanguages
import dev.phantomwatch.data.Settings
import dev.phantomwatch.data.SettingsKeys
import java.util.Locale

internal object AppLocale {
    // the activity hands over the only way to pick up a fresh configuration
    var reload: (() -> Unit)? = null

    fun wrap(base: Context): Context {
        val tag = AppLanguages.tagOf(Settings.choice(base, SettingsKeys.APP_LANG, 0))
        if (tag.isEmpty()) return base
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(locale)
        return base.createConfigurationContext(cfg)
    }
}

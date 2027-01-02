package dev.phantomwatch.core

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import dev.phantomwatch.data.AppLanguages
import dev.phantomwatch.data.Settings
import dev.phantomwatch.data.SettingsKeys
import dev.phantomwatch.data.TmdbHost
import java.util.Locale

internal object AppLocale {
    // the activity hands over the only way to pick up a fresh configuration
    var reload: (() -> Unit)? = null

    // notification builders run on the app context and keep the language it attached with
    fun of(base: Context): Context {
        val tag = AppLanguages.tagOf(Settings.choice(base, SettingsKeys.APP_LANG, 0))
        val locale = if (tag.isEmpty()) Resources.getSystem().configuration.locales[0] else Locale.forLanguageTag(tag)
        // blank so the override stays locale-only and rotation/size keep updating
        val cfg = Configuration()
        cfg.setLocale(locale)
        return base.createConfigurationContext(cfg)
    }

    fun wrap(base: Context): Context {
        val tag = AppLanguages.tagOf(Settings.choice(base, SettingsKeys.APP_LANG, 0))
        TmdbHost.lang = AppLanguages.tmdbLang(tag.ifEmpty { Resources.getSystem().configuration.locales[0].language })
        // compose resources read the qualifier off the jvm default
        Locale.setDefault(
            if (tag.isEmpty()) Resources.getSystem().configuration.locales[0] else Locale.forLanguageTag(tag),
        )
        return of(base)
    }
}

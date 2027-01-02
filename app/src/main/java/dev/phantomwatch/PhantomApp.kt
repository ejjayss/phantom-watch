package dev.phantomwatch

import android.app.Application
import com.google.firebase.crashlytics.FirebaseCrashlytics
import dev.phantomwatch.core.AppLog
import dev.phantomwatch.core.Log
import dev.phantomwatch.core.RemoteConfig
import dev.phantomwatch.data.Chart
import dev.phantomwatch.data.SettingsKeys
import dev.phantomwatch.data.TmdbHost
import dev.phantomwatch.di.AppContainer
import dev.phantomwatch.player.TrailerBridge
import dev.phantomwatch.provider.JsProviders
import dev.phantomwatch.provider.TorrentEngine
import dev.phantomwatch.ui.Geo
import dev.phantomwatch.ui.countryChoiceCode

class PhantomApp : Application() {
    internal val container: AppContainer by lazy { AppContainer(this) }

    // as good as the language on screen at process start, later switch refreshes it through AppLocale.of
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(dev.phantomwatch.core.AppLocale.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        // app wide not per activity, an appfunction call wakes service with no activity
        RemoteConfig.load(this)
        runCatching {
            FirebaseCrashlytics.getInstance().setCustomKey("cfg", RemoteConfig.version().toString())
        }
        TorrentEngine.init(this)
        Log.sink = AppLog::d
        TmdbHost.key = RemoteConfig.tmdbKey()
        TmdbHost.bases = RemoteConfig.tmdbBases()
        TmdbHost.base = TmdbHost.bases.first()
        TmdbHost.image = RemoteConfig.tmdbImage()
        Chart.url = BuildConfig.TELEMETRY_URL.removeSuffix("/e")
        Chart.key = BuildConfig.TELEMETRY_KEY
        // region override before the first feed, the you screen is not composed on a cold start
        Geo.overrideCode = countryChoiceCode(container.settings.choice(SettingsKeys.COUNTRY, 0))
        JsProviders.init(this)
        TrailerBridge.init(this)
        container.social
        // the signed config carries the provider legs, so a stale one means dead sources
        Thread {
            RemoteConfig.refresh(this)
            JsProviders.resetScriptIfStale()
        }.start()
    }
}

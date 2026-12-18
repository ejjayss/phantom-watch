package dev.phantomwatch.di

import android.app.Application
import dev.phantomwatch.data.DownloadsRepository
import dev.phantomwatch.data.ResumeRepository
import dev.phantomwatch.data.SettingsRepository
import dev.phantomwatch.social.AccountRepository
import dev.phantomwatch.social.DefaultAccountRepository
import dev.phantomwatch.social.DefaultSocialRepository
import dev.phantomwatch.social.SocialRepository

internal class AppContainer(app: Application) {
    val settings: SettingsRepository by lazy { SettingsRepository(app) }

    val resume: ResumeRepository by lazy { ResumeRepository(app) }

    val downloads: DownloadsRepository by lazy { DownloadsRepository(app, resume) }

    val social: SocialRepository by lazy { DefaultSocialRepository() }

    val account: AccountRepository by lazy { DefaultAccountRepository() }

    val push: PushGateway by lazy { DefaultPushGateway() }
}

internal fun android.content.Context.appContainer(): AppContainer =
    (applicationContext as dev.phantomwatch.PhantomApp).container

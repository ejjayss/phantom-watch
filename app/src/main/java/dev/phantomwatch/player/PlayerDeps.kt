package dev.phantomwatch.player

import android.content.Context
import dev.phantomwatch.data.DownloadsRepository
import dev.phantomwatch.data.ResumeRepository
import dev.phantomwatch.data.SettingsRepository

internal class PlayerDeps(
    val context: Context,
    val settings: SettingsRepository,
    val resume: ResumeRepository,
    val downloads: DownloadsRepository,
)

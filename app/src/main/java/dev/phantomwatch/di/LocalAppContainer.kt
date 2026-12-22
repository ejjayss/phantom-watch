package dev.phantomwatch.di

import androidx.compose.runtime.staticCompositionLocalOf

internal val LocalAppContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer not provided") }

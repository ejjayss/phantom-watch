package dev.phantomwatch.player

import dev.phantomwatch.data.Title
import dev.phantomwatch.provider.Providers
import dev.phantomwatch.provider.VideoFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal object PlayerLateLegs {
    private var active: Job? = null

    fun collect(
        scope: CoroutineScope,
        media: Title,
        season: String,
        episode: String,
        onFormats: (List<VideoFormat>) -> Unit,
    ) {
        active?.cancel()
        active = scope.launch {
            Providers.lateLegs.collect { leg ->
                if (matches(leg, media, season, episode)) onFormats(leg.formats)
            }
        }
    }

    private fun matches(leg: Providers.LateLeg, media: Title, season: String, episode: String): Boolean {
        if (leg.tmdbId != media.id || leg.kind != media.kind) return false
        return leg.season == season && leg.episode == episode
    }
}

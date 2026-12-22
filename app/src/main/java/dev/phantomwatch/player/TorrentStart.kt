package dev.phantomwatch.player

import dev.phantomwatch.data.DetailCache
import dev.phantomwatch.data.ResumeRepository
import dev.phantomwatch.data.Title
import dev.phantomwatch.provider.TorrentSession
import dev.phantomwatch.provider.TorrentStage

@Suppress("LongParameterList")
internal fun torrentSession(
    onStage: (TorrentStage) -> Unit,
    failedInputs: MutableSet<String>,
    media: Title,
    season: String,
    episode: String,
    resume: ResumeRepository,
    seekMs: Long,
    owner: Long = 0L,
): TorrentSession {
    val startMs = seekMs.takeIf { it >= 0 } ?: resume.position(media.kind, media.id, season, episode)
    val durationMs = if (startMs <= 0) {
        0L
    } else {
        resume.duration(media.kind, media.id, season, episode)
            .takeIf { it > 0 }
            ?: (DetailCache.detail(media.kind, media.id)?.runtime?.toLong()?.times(60_000) ?: 0L)
    }
    return TorrentSession(onStage, failedInputs, startMs, durationMs, owner)
}

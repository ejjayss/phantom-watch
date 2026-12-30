package dev.phantomwatch.player

import dev.phantomwatch.data.Sub
import dev.phantomwatch.subs.Subtitles

internal object SubtitlePolicy {
    fun sourceSkip(
        dub: String?,
        enSubs: Boolean,
        subs: List<Sub>,
        preferred: List<String> = listOf("en"),
    ): String? = when {
        dub != null -> "os skipped, dub cut"
        preferred.any { code -> if (code == "en") reliableSubs(enSubs, subs) else hasSubFor(subs, code) } ->
            "os skipped, stream subs"
        else -> null
    }

    fun trackSkip(aiOn: Boolean, embedEnglish: Boolean, hls: Boolean): String? = when {
        aiOn -> "os skipped, ai subs on"
        embedEnglish -> "os skipped, embed subs"
        // hls has no hash, imdb fallback picked sub timed for another release
        hls -> "os skipped, hls has no hash"
        else -> null
    }
}

private fun hasSubFor(subs: List<Sub>, code: String): Boolean =
    subs.any { it.src != "love" && Subtitles.langCodeFor(it.label) == code }

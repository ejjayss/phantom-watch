package dev.phantomwatch.player

import dev.phantomwatch.data.Sub

internal object SubtitlePolicy {
    fun sourceSkip(dub: String?, enSubs: Boolean, subs: List<Sub>): String? = when {
        dub != null -> "os skipped, dub cut"
        reliableSubs(enSubs, subs) -> "os skipped, stream subs"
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

package dev.phantomwatch.player

import dev.phantomwatch.data.Sub
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubtitlePolicyTest {
    private val sub = Sub("English", "https://x/en.vtt", "videasy")

    @Test
    fun dubCutSkipsOpenSubtitles() {
        assertEquals("os skipped, dub cut", SubtitlePolicy.sourceSkip("English", true, listOf(sub)))
    }

    @Test
    fun reliableStreamSubsSkipOpenSubtitles() {
        assertEquals("os skipped, stream subs", SubtitlePolicy.sourceSkip(null, true, listOf(sub)))
    }

    @Test
    fun loveSubsAreNotReliable() {
        assertNull(SubtitlePolicy.sourceSkip(null, false, listOf(Sub("English", "https://x/en.vtt", "love"))))
    }

    @Test
    fun hlsWithoutEmbedOrStreamSubsHasNoHash() {
        assertEquals("os skipped, hls has no hash", SubtitlePolicy.trackSkip(false, false, true))
        assertNull(SubtitlePolicy.trackSkip(false, false, false))
    }

    @Test
    fun embeddedEnglishSubsWinOverHashAndAiWinsOverAll() {
        assertEquals("os skipped, embed subs", SubtitlePolicy.trackSkip(false, true, true))
        assertEquals("os skipped, ai subs on", SubtitlePolicy.trackSkip(true, true, true))
    }
}

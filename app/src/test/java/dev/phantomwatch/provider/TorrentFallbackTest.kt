package dev.phantomwatch.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentFallbackTest {
    @Test
    fun streamSourceModeMapping() {
        // ordinals mirror the settings picker order
        assertEquals(StreamSourceMode.AUTOMATIC, streamSourceModeOf(0))
        assertEquals(StreamSourceMode.TORRENT_FIRST, streamSourceModeOf(1))
        assertEquals(StreamSourceMode.TORRENT_ONLY, streamSourceModeOf(2))
        assertEquals(StreamSourceMode.PROVIDERS_ONLY, streamSourceModeOf(3))
        assertEquals(StreamSourceMode.AUTOMATIC, streamSourceModeOf(99))
        assertEquals(StreamSourceMode.AUTOMATIC, streamSourceModeOf(-1))
    }

    @Test
    fun probeWaitsForLivePeerOrBytes() {
        assertFalse(TorrentFallback.probeReady(null))
        assertFalse(TorrentFallback.probeReady(TorrentStatus(0f, 0, 0, "live")))
        assertFalse(TorrentFallback.probeReady(TorrentStatus(null, 0, 0, "live")))
        assertTrue(TorrentFallback.probeReady(TorrentStatus(0f, 0, 1, "live")))
        assertTrue(TorrentFallback.probeReady(TorrentStatus(0.001f, 0, 0, "live")))
    }

    @Test
    fun deadSwarmFailsFast() {
        val dead = TorrentStatus(0f, 0, 0, "live")
        assertFalse(TorrentFallback.swarmGone(dead, 5_000_000_000L))
        assertTrue(TorrentFallback.swarmGone(dead, 10_000_000_000L))
        assertFalse(TorrentFallback.swarmGone(TorrentStatus(0f, 0, 1, "live"), 30_000_000_000L))
        assertTrue(TorrentFallback.swarmGone(TorrentStatus(0f, 0, 1, "live", 0, 1000), 10_000_000_000L))
        assertFalse(TorrentFallback.swarmGone(TorrentStatus(0f, 0, 1, "live", 500, 1000), 10_000_000_000L))
    }

    @Test
    fun subLabelsFromFileNames() {
        assertEquals("English", TorrentFallback.subLabel("Show.S01E05.en.srt"))
        assertEquals("English", TorrentFallback.subLabel("Show.S01E05.ENG.ass"))
        assertEquals("Japanese", TorrentFallback.subLabel("Show.S01E05.ja.vtt"))
        assertEquals("Spanish", TorrentFallback.subLabel("subs/Show.S01E05.es.srt"))
        assertEquals("Spanish", TorrentFallback.subLabel("Show.S01E05.Español.srt"))
        assertEquals("French", TorrentFallback.subLabel("Show.S01E05.Français.srt"))
        assertEquals("German", TorrentFallback.subLabel("Show.S01E05.deu.srt"))
        assertEquals("Korean", TorrentFallback.subLabel("Show.S01E05.kor.srt"))
        assertEquals("Movie.2024", TorrentFallback.subLabel("Movie.2024.srt"))
        assertEquals("movie", TorrentFallback.subLabel("Subs/movie.ass"))
    }

    @Test
    fun titleWordsAreNotLanguages() {
        // "it" and "hi" are title words here, tag trails name
        assertEquals("English", TorrentFallback.subLabel("It.2017.en.srt"))
        assertEquals("English", TorrentFallback.subLabel("Hi.Nanna.2023.en.srt"))
        assertEquals("English", TorrentFallback.subLabel("English/Show.S01E05.srt"))
        assertEquals("It.2017", TorrentFallback.subLabel("It.2017.srt"))
    }

    @Test
    fun torrentProviderNameIsFriendly() {
        assertEquals(
            "Torrent 1080p",
            Providers.providerName(VideoFormat("http://127.0.0.1:1/s/t/stream.mkv", false, "torrent-1080", 1080)),
        )
        assertEquals(
            "Torrent",
            Providers.providerName(VideoFormat("http://127.0.0.1:1/s/t/stream.mkv", false, "torrent", 0)),
        )
        assertEquals(
            "HiAnime",
            Providers.providerName(VideoFormat("https://x/y.m3u8", true, "hianime-1080", 1080)),
        )
    }
}

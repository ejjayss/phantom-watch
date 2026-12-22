package dev.phantomwatch.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentSourceTest {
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
        assertFalse(TorrentSource.probeReady(null))
        assertFalse(TorrentSource.probeReady(TorrentStatus(0f, 0, 0, "live")))
        assertFalse(TorrentSource.probeReady(TorrentStatus(null, 0, 0, "live")))
        assertTrue(TorrentSource.probeReady(TorrentStatus(0f, 0, 1, "live")))
        assertTrue(TorrentSource.probeReady(TorrentStatus(0.001f, 0, 0, "live")))
    }

    @Test
    fun deadSwarmFailsFast() {
        val dead = TorrentStatus(0f, 0, 0, "live")
        assertFalse(TorrentSource.swarmGone(dead, 5_000_000_000L))
        assertTrue(TorrentSource.swarmGone(dead, 10_000_000_000L))
        assertTrue(TorrentSource.swarmGone(TorrentStatus(0f, 0, 1, "live"), 30_000_000_000L))
        assertTrue(TorrentSource.swarmGone(TorrentStatus(0f, 0, 1, "live", 0, 1000), 10_000_000_000L))
        assertFalse(TorrentSource.swarmGone(TorrentStatus(0f, 0, 1, "live", 500, 1000), 10_000_000_000L))
        assertFalse(TorrentSource.swarmGone(TorrentStatus(0f, 0, 0, "live", 0, 1000, 8), 15_000_000_000L))
    }

    @Test
    fun playFromKeepsResumeWhenOffsetIsUnknown() {
        assertEquals(90_000L, TorrentSource.playFromMs(90_000L, 0L, 0L))
        assertEquals(90_000L, TorrentSource.playFromMs(90_000L, 1234L, 1234L))
        assertEquals(0L, TorrentSource.playFromMs(90_000L, 0L, 1234L))
        assertEquals(0L, TorrentSource.playFromMs(0L, 0L, 0L))
    }

    @Test
    fun subLabelsFromFileNames() {
        assertEquals("English", TorrentSource.subLabel("Show.S01E05.en.srt"))
        assertEquals("English", TorrentSource.subLabel("Show.S01E05.ENG.ass"))
        assertEquals("Japanese", TorrentSource.subLabel("Show.S01E05.ja.vtt"))
        assertEquals("Spanish", TorrentSource.subLabel("subs/Show.S01E05.es.srt"))
        assertEquals("Spanish", TorrentSource.subLabel("Show.S01E05.Español.srt"))
        assertEquals("French", TorrentSource.subLabel("Show.S01E05.Français.srt"))
        assertEquals("German", TorrentSource.subLabel("Show.S01E05.deu.srt"))
        assertEquals("Korean", TorrentSource.subLabel("Show.S01E05.kor.srt"))
        assertEquals("Movie.2024", TorrentSource.subLabel("Movie.2024.srt"))
        assertEquals("movie", TorrentSource.subLabel("Subs/movie.ass"))
    }

    @Test
    fun torrentSubsFollowPreferredLanguageOrder() {
        val subs = listOf(
            dev.phantomwatch.data.Sub("English", "http://x/en.srt", "torrent"),
            dev.phantomwatch.data.Sub("Spanish", "http://x/es.srt", "torrent"),
            dev.phantomwatch.data.Sub("Japanese", "http://x/ja.srt", "torrent"),
        )
        val ranked = TorrentSource.rankTorrentSubs(subs, listOf("es"))
        assertEquals(listOf("Spanish", "English", "Japanese"), ranked.map { it.label })
    }

    @Test
    fun titleWordsAreNotLanguages() {
        // "it" and "hi" are title words here, tag trails name
        assertEquals("English", TorrentSource.subLabel("It.2017.en.srt"))
        assertEquals("English", TorrentSource.subLabel("Hi.Nanna.2023.en.srt"))
        assertEquals("English", TorrentSource.subLabel("English/Show.S01E05.srt"))
        assertEquals("It.2017", TorrentSource.subLabel("It.2017.srt"))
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

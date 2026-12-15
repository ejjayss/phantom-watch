package dev.phantomwatch.provider

import org.junit.Assert.assertEquals
import org.junit.Test

class TorrentFallbackTest {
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

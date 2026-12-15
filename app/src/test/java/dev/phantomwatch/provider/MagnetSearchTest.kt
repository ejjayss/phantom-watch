package dev.phantomwatch.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MagnetSearchTest {
    private fun cand(name: String, size: Long = 2_000_000_000L, seeds: Int = 50) =
        MagnetSearch.Candidate(name, "magnet:?xt=urn:btih:${name.hashCode()}", size, seeds, MagnetSearch.heightOf(name), "test")

    @Test
    fun parsesHeightAndSize() {
        assertEquals(1080, MagnetSearch.heightOf("Movie 2021 1080p WEB"))
        assertEquals(2160, MagnetSearch.heightOf("Movie 2160p"))
        assertEquals(720, MagnetSearch.heightOf("show 720p"))
        assertEquals(0, MagnetSearch.heightOf("Movie 2021"))
        assertEquals(1L shl 30, MagnetSearch.sizeBytesOf("1.0 GiB"))
        assertEquals(500L shl 20, MagnetSearch.sizeBytesOf("500 MiB"))
        assertEquals(0L, MagnetSearch.sizeBytesOf("junk"))
    }

    @Test
    fun magnetCarriesTrackers() {
        val m = MagnetSearch.magnetFor("ABCDEF0123456789ABCDEF0123456789ABCDEF01")
        assertTrue(m.startsWith("magnet:?xt=urn:btih:abcdef0123456789abcdef0123456789abcdef01"))
        assertTrue(m.contains("&tr="))
        assertTrue(m.contains("opentrackr"))
    }

    @Test
    fun episodeMatching() {
        assertTrue(MagnetSearch.episodeMatches("Show S01E02 1080p", 1, 2))
        assertFalse(MagnetSearch.episodeMatches("Show S01E02 1080p", 1, 3))
        assertTrue(MagnetSearch.episodeMatches("[Group] Sousou no Frieren - 01 [1080p]", 1, 1))
        assertFalse(MagnetSearch.episodeMatches("[Group] Sousou no Frieren - 01 [1080p]", 1, 2))
        assertTrue(MagnetSearch.episodeMatches("Show E12 720p", 2, 12))
        assertFalse(MagnetSearch.episodeMatches("[Group] Frieren 2nd Season batch 1080p", 2, 1))
    }

    @Test
    fun rankFiltersAndPrefers1080() {
        val p2160 = cand("Movie 2160p", seeds = 400)
        val p1080 = cand("Movie 1080p", seeds = 20)
        val dead = cand("Movie 720p", seeds = 1)
        val tiny = cand("Movie 1080p tiny", size = 10_000_000L, seeds = 99)
        val ranked = MagnetSearch.rank(listOf(p2160, dead, tiny, p1080), "", "", movie = true)
        assertEquals(listOf(p1080, p2160), ranked)
    }

    @Test
    fun seasonPackDetection() {
        assertTrue(MagnetSearch.isSeasonPack("[Group] Frieren S01 1080p pack", 1))
        assertTrue(MagnetSearch.isSeasonPack("Frieren Season 1 complete", 1))
        assertTrue(MagnetSearch.isSeasonPack("Sousou no Frieren 2nd Season", 2))
        assertFalse(MagnetSearch.isSeasonPack("Frieren S01E01 1080p", 1))
        assertFalse(MagnetSearch.isSeasonPack("Frieren S02E01 1080p", 1))
        assertFalse(MagnetSearch.isSeasonPack("Movie 1080p", 1))
    }

    @Test
    fun rankPrefersExactEpisodeOverPack() {
        val pack = cand("Frieren S01 1080p complete pack", size = 12_000_000_000L, seeds = 400)
        val exact = cand("[Group] Frieren - 01 [1080p]", seeds = 10)
        val ranked = MagnetSearch.rank(listOf(pack, exact), "1", "1", movie = false)
        assertEquals(listOf(exact, pack), ranked)
    }

    @Test
    fun rankRequiresEpisodeForTv() {
        val right = cand("Show S02E03 1080p")
        val wrong = cand("Show S02E04 1080p")
        val ranked = MagnetSearch.rank(listOf(wrong, right), "2", "3", movie = false)
        assertEquals(listOf(right), ranked)
    }
}

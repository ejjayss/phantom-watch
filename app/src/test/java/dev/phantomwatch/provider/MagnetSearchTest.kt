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
        // https opentrackr revoked cert, announce there always fails tls
        assertFalse(m.contains("https%3A%2F%2Ftracker.opentrackr"))
    }

    @Test
    fun moviePacksRankBelowSingleMovies() {
        val pack = cand("Avengers Infinity War 2018 Marvel Cinematic Film Collection 23 Movie Set 1080p", seeds = 500)
        val single = cand("Avengers Infinity War 2018 1080p", seeds = 20)
        val ranked = MagnetSearch.rank(listOf(pack, single), "", "", movie = true, title = "Avengers Infinity War")
        assertEquals(listOf(single, pack), ranked)
    }

    @Test
    fun episodeMatching() {
        assertTrue(MagnetSearch.episodeMatches("Show S01E02 1080p", 1, 2))
        assertFalse(MagnetSearch.episodeMatches("Show S01E02 1080p", 1, 3))
        assertTrue(MagnetSearch.episodeMatches("[Group] Sousou no Frieren - 01 [1080p]", 1, 1))
        assertFalse(MagnetSearch.episodeMatches("[Group] Sousou no Frieren - 01 [1080p]", 1, 2))
        assertTrue(MagnetSearch.episodeMatches("Show E12 720p", 1, 12))
        assertFalse(MagnetSearch.episodeMatches("[Group] Frieren 2nd Season batch 1080p", 2, 1))
        // bare numbering must not cross seasons
        assertFalse(MagnetSearch.episodeMatches("[Group] Show - 05 [1080p]", 2, 5))
        assertFalse(MagnetSearch.episodeMatches("Show E05 720p", 2, 5))
        assertTrue(MagnetSearch.episodeMatches("Season 2/Show - 05.mkv", 2, 5))
        assertFalse(MagnetSearch.episodeMatches("Season 1/Show - 05.mkv", 2, 5))
        assertTrue(MagnetSearch.episodeMatches("[Group] Show 2nd Season - 05 [1080p]", 2, 5))
        assertFalse(MagnetSearch.episodeMatches("[Group] Show 2nd Season - 05 [1080p]", 1, 5))
        assertTrue(MagnetSearch.episodeMatches("Show Season 2 Episode 5 1080p", 2, 5))
        assertFalse(MagnetSearch.episodeMatches("Show Season 2 Episode 5 1080p", 2, 6))
        assertTrue(MagnetSearch.episodeMatches("Show Season 2 Ep. 5 1080p", 2, 5))
        assertTrue(MagnetSearch.episodeMatches("Show Season 2 05 1080p", 2, 5))
        // plain number, no dash or tag
        assertTrue(MagnetSearch.episodeMatches("[FU] Dragon Ball Super 069 [1080p]", 1, 69))
        assertFalse(MagnetSearch.episodeMatches("[FU] Dragon Ball Super 069 [1080p]", 1, 70))
        // resolution and hash tokens are not episode numbers
        assertFalse(MagnetSearch.episodeMatches("Show 1080p [ABCD1234]", 1, 234))
    }

    @Test
    fun rankFiltersAndPrefersBestAuto() {
        val p2160 = cand("Movie 2160p", seeds = 400)
        val p1080 = cand("Movie 1080p", seeds = 20)
        val dead = cand("Movie 720p", seeds = 1)
        val tiny = cand("Movie 1080p tiny", size = 10_000_000L, seeds = 99)
        val ranked = MagnetSearch.rank(listOf(p2160, dead, tiny, p1080), "", "", movie = true)
        assertEquals(listOf(p2160, p1080), ranked)
    }

    @Test
    fun seasonPackDetection() {
        assertTrue(MagnetSearch.isSeasonPack("[Group] Frieren S01 1080p pack", 1))
        assertTrue(MagnetSearch.isSeasonPack("Frieren Season 1 complete", 1))
        assertTrue(MagnetSearch.isSeasonPack("Sousou no Frieren 2nd Season", 2))
        assertFalse(MagnetSearch.isSeasonPack("Frieren S01E01 1080p", 1))
        assertFalse(MagnetSearch.isSeasonPack("Frieren S02E01 1080p", 1))
        assertFalse(MagnetSearch.isSeasonPack("Movie 1080p", 1))
        assertTrue(MagnetSearch.isSeasonPack("Show S01E01-E12 1080p", 1))
        assertTrue(MagnetSearch.isSeasonPack("Show S01E01 - E12 batch", 1))
        assertFalse(MagnetSearch.isSeasonPack("Show S01E01-E12 1080p", 2))
        assertTrue(MagnetSearch.isSeasonPack("[Group] Frieren 2nd Season batch 1080p", 2))
        assertFalse(MagnetSearch.isSeasonPack("[Group] Frieren 2nd Season batch 1080p", 1))
        // one episode of season is not pack for whole season
        assertFalse(MagnetSearch.isSeasonPack("Show Season 2 - 05 1080p", 2))
        assertFalse(MagnetSearch.isSeasonPack("Show Season 2 E05 1080p", 2))
        assertFalse(MagnetSearch.isSeasonPack("Show S02E05 1080p", 2))
        assertFalse(MagnetSearch.isSeasonPack("Show Season 2 Episode 5", 2))
        assertFalse(MagnetSearch.isSeasonPack("Show Season 2 Ep. 5", 2))
        assertFalse(MagnetSearch.isSeasonPack("Show Season 2 05", 2))
        assertTrue(MagnetSearch.isSeasonPack("Show Season 2", 2))
        assertTrue(MagnetSearch.isSeasonPack("Show Season 2 1080p", 2))
        // E range must belong to requested season
        assertFalse(MagnetSearch.isSeasonPack("Show Season 2 E01-E12 1080p", 3))
        assertTrue(MagnetSearch.isSeasonPack("Show Season 2 E01-E12 1080p", 2))
        assertFalse(MagnetSearch.isSeasonPack("Show E01-E12 1080p", 2))
        assertTrue(MagnetSearch.isSeasonPack("Show E01-E12 1080p", 1))
        // bare numbered range packs
        assertTrue(MagnetSearch.isSeasonPack("[Judas] Dragon Ball Super 001-131 (Seasons 1-5) [BD 1080p]", 1))
        assertFalse(MagnetSearch.isSeasonPack("Dragon Ball Super 001-131", 2))
    }

    @Test
    fun rankAllowsLargePacks() {
        val pack = cand(
            "[Judas] Dragon Ball Super 001-131 (Seasons 1-5) [BD 1080p][HEVC x265 10bit]",
            size = 40_000_000_000L, seeds = 82,
        )
        val exact = cand("[KaiDubs] Dragon Ball Super - 131 END [Dual Audio] [1080p] [x264]", size = 1_600_000_000L, seeds = 3)
        val ranked = MagnetSearch.rank(listOf(pack, exact), "1", "131", movie = false, title = "Dragon Ball Super")
        // living pack (82 seeds) outranks 3 seed exact
        assertEquals(listOf(pack, exact), ranked)
        val hugeMovie = cand("Movie 1080p", size = 40_000_000_000L, seeds = 99)
        assertTrue(MagnetSearch.rank(listOf(hugeMovie), "", "", movie = true).isEmpty())
    }

    @Test
    fun rankPrefersLivingExactThenLivingPack() {
        val deadExact = cand("[HorribleSubs] Dragon Ball Super - 69 [1080p].mkv", seeds = 3)
        val livingPack = cand(
            "[Judas] Dragon Ball Super 001-131 (Seasons 1-5) [BD 1080p][HEVC x265 10bit][Dual-Audio][Eng-Subs]",
            size = 40_000_000_000L, seeds = 65,
        )
        val livingExact = cand("[SubsPlease] Dragon Ball Super - 69 [1080p]", seeds = 50)
        val ranked = MagnetSearch.rank(listOf(deadExact, livingPack, livingExact), "1", "69", movie = false, title = "Dragon Ball Super")
        assertEquals(listOf(livingExact, livingPack, deadExact), ranked)
    }

    @Test
    fun rankDemotesWrongShowPacks() {
        val heroes = cand(
            "[Desu is dead] Super Dragon Ball Heroes - Meteor Mission (Batch) (Complete)",
            size = 1_500_000_000L, seeds = 24,
        )
        val pack = cand(
            "[AnimeRG] Dragon Ball Super (Complete Series) EP 001-131 [1080p] [HEVC] [x265] [Batch] [pseudo]",
            size = 37_200_000_000L, seeds = 8,
        )
        val ranked = MagnetSearch.rank(listOf(heroes, pack), "1", "77", movie = false, title = "Dragon Ball Super")
        assertEquals(listOf(pack, heroes), ranked)
    }

    @Test
    fun titleAcceptsPossessives() {
        assertTrue(MagnetSearch.titleMatches("Grey's Anatomy", "Greys.Anatomy.S01E05.1080p"))
        assertTrue(MagnetSearch.titleMatches("Grey's Anatomy", "Grey's Anatomy S01E05 1080p"))
        assertTrue(MagnetSearch.titleMatches("JoJo's Bizarre Adventure", "JoJos Bizarre Adventure S01E01"))
        assertFalse(MagnetSearch.titleMatches("Grey's Anatomy", "One Piece 1080p"))
        assertFalse(MagnetSearch.titleMatches("JoJo's Bizarre Adventure", "Bizarre Cooking Show 1080p"))
    }

    @Test
    fun titleVerification() {
        assertTrue(MagnetSearch.titleMatches("Sousou no Frieren", "[Group] Sousou no Frieren - 01 [1080p]"))
        assertTrue(MagnetSearch.titleMatches("The Witcher", "Witcher.2023.2160p.WEB"))
        assertFalse(MagnetSearch.titleMatches("Frieren", "One Piece 1080p"))
        val wrong = cand("One Piece 1080p", seeds = 400)
        val right = cand("[Group] Frieren - 01 [1080p]", seeds = 10)
        val ranked = MagnetSearch.rank(listOf(wrong, right), "1", "1", movie = false, title = "Frieren")
        assertEquals(listOf(right), ranked)
    }

    @Test
    fun codecPreferenceAndSmallEpisode() {
        val h264 = cand("Movie 2024 1080p x264", seeds = 10)
        val tenBit = cand("Movie 2024 1080p HEVC 10bit", seeds = 400)
        val ranked = MagnetSearch.rank(listOf(tenBit, h264), "", "", movie = true)
        assertEquals(listOf(h264, tenBit), ranked)
        // normal 24 minute episode fits under old 300MB floor
        val small = cand("[Group] Frieren - 01 [720p]", size = 150_000_000L, seeds = 20)
        val rankedEp = MagnetSearch.rank(listOf(small), "1", "1", movie = false, title = "Frieren")
        assertEquals(listOf(small), rankedEp)
    }

    @Test
    fun rankPrefersExactEpisodeOverPack() {
        val pack = cand("Frieren S01 1080p complete pack", size = 12_000_000_000L, seeds = 400)
        val exact = cand("[Group] Frieren - 01 [1080p]", seeds = 10)
        val ranked = MagnetSearch.rank(listOf(pack, exact), "1", "1", movie = false)
        assertEquals(listOf(exact, pack), ranked)
    }

    @Test
    fun nyaaQueriesIncludeEpisodeTerms() {
        assertEquals(
            listOf("Dragon Ball Super", "Dragon Ball Super 131", "Dragon Ball Super S01E131", "Dragon Ball Super batch"),
            MagnetSearch.nyaaQueries("Dragon Ball Super", "1", "131"),
        )
        assertEquals(listOf("Movie"), MagnetSearch.nyaaQueries("Movie", "", ""))
        assertEquals(listOf("Show", "Show 5", "Show batch"), MagnetSearch.nyaaQueries("Show", "0", "5"))
    }

    @Test
    fun parsesTorrentioStreams() {
        val body = """
            {"streams":[
              {"name":"Torrentio\n4k","title":"Breaking Bad S01E01 1080p x264\n👤 312 💾 1.50 GB ⚙️ 1337x","infoHash":"2849211f150e966ef7924f43aec22727a644e10d","behaviorHints":{"filename":"Breaking.Bad.S01E01.mkv"}},
              {"name":"Torrentio\n4k","title":"Show S01 1080p pack\n👤 85 💾 9.53 GB ⚙️ ThePirateBay\n🇬🇧","infoHash":"a584351126afcf50d32be068f3c9a62550d41ecc","behaviorHints":{"filename":"Show.S01E01.mkv"}},
              {"name":"Torrentio\n720p","title":"Raw show 01\n👤 5 💾 600 MB ⚙️ NyaaSi","infoHash":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","behaviorHints":{"filename":"raw.mp4"}},
              {"name":"Torrentio","title":"debrid only\n👤 9 💾 1 GB","url":"https://example.invalid/x"}
            ]}
        """.trimIndent()
        val c = MagnetSearch.parseTorrentio(body)
        assertEquals(3, c.size)
        val episode = c[0]
        assertEquals("torrentio", episode.source)
        assertEquals(312, episode.seeders)
        assertEquals(1_500_000_000L, episode.sizeBytes)
        assertEquals(1080, episode.height)
        assertTrue(episode.input.contains("2849211f150e966ef7924f43aec22727a644e10d"))
        assertTrue(MagnetSearch.episodeMatches(episode.name, 1, 1))
        val pack = c[1]
        assertEquals("Show S01 1080p pack", pack.name)
        assertEquals(85, pack.seeders)
        assertEquals(9_530_000_000L, pack.sizeBytes)
        assertTrue(MagnetSearch.isSeasonPack(pack.name, 1))
        assertEquals(720, c[2].height)
    }

    @Test
    fun parsesMediaFusionStreams() {
        val body = javaClass.getResourceAsStream("/mediafusion_s1e77.json")!!
            .bufferedReader().use { it.readText() }
        val c = MagnetSearch.parseMediaFusion(body)
        // 7 streams in fixture, pack has 32 char hash and must drop
        assertEquals(6, c.size)
        assertTrue(c.all { it.source == "mediafusion" })
        val uindex = c[0]
        assertEquals("[Judas] Dragon Ball Super - 077.mkv", uindex.name)
        assertEquals(111, uindex.seeders)
        assertEquals(38_030_000_000L, uindex.sizeBytes)
        assertEquals(1080, uindex.height)
        assertTrue(uindex.input.contains("4b79590bac5a00926bc1e1e06926034e57d184f6"))
        assertTrue(uindex.input.contains("gbitt.info"))
        assertFalse(c.any { it.input.contains("492ead54d1af48ed7aba4d062816216d") })
        assertTrue(MagnetSearch.episodeMatches(c[1].name, 1, 77))
        assertEquals(0, c[1].seeders)
        assertTrue(MagnetSearch.episodeMatches(c[2].name, 1, 77))
        assertEquals(10, c[2].seeders)
        assertTrue(MagnetSearch.episodeMatches(c[3].name, 1, 77))
        assertEquals(19, c[3].seeders)
        assertEquals(1080, c[4].height)
        assertEquals(720, c[5].height)
        assertTrue(c.all { it.packSize })
        val mixed = """
            {"streams":[
              {"name":"MediaFusion","description":"📦 1.50 GB 👤 12","infoHash":"2849211f150e966ef7924f43aec22727a644e10d","behaviorHints":{"filename":"Show.S01E01.1080p.mkv"}},
              {"name":"MediaFusion","description":"debrid only","url":"https://example.invalid/x"}
            ]}
        """.trimIndent()
        val one = MagnetSearch.parseMediaFusion(mixed)
        assertEquals(1, one.size)
        assertEquals(12, one[0].seeders)
        assertEquals(1_500_000_000L, one[0].sizeBytes)
        assertFalse(one[0].input.contains("dht"))
    }

    @Test
    fun rankAllowsLargeEpisodeInsidePack() {
        val packEp = cand("[Judas] Dragon Ball Super - 077.mkv", size = 38_000_000_000L, seeds = 111).copy(packSize = true)
        val ranked = MagnetSearch.rank(listOf(packEp), "1", "77", movie = false, title = "Dragon Ball Super")
        assertEquals(listOf(packEp), ranked)
        val plainer = packEp.copy(packSize = false)
        assertTrue(MagnetSearch.rank(listOf(plainer), "1", "77", movie = false, title = "Dragon Ball Super").isEmpty())
    }

    @Test
    fun audioPreferenceFlipsSubAndDubTiers() {
        val subOnly = cand("Show S01E01 1080p ENG SUB x264", seeds = 20)
        val audioOnly = cand("Show S01E01 1080p English Audio x264", seeds = 20)
        val auto = MagnetSearch.rank(listOf(subOnly, audioOnly), "1", "1", movie = false, title = "Show")
        assertEquals(listOf(subOnly, audioOnly), auto)
        val dub = MagnetSearch.rank(listOf(subOnly, audioOnly), "1", "1", movie = false, title = "Show", prefAudio = 2)
        assertEquals(listOf(audioOnly, subOnly), dub)
        assertEquals(5, MagnetSearch.langTier("Movie 1080p ENG SUB Dual Audio", "", prefAudio = 2))
    }

    @Test
    fun qualityPreferencePuts720RungFirst() {
        val f1080 = cand("Show S01E01 1080p x264", seeds = 20)
        val f720 = cand("Show S01E01 720p x264", seeds = 20)
        assertEquals(listOf(f1080, f720), MagnetSearch.rank(listOf(f1080, f720), "1", "1", movie = false, title = "Show"))
        val ranked = MagnetSearch.rank(listOf(f1080, f720), "1", "1", movie = false, title = "Show", prefQuality = 1)
        assertEquals(listOf(f720, f1080), ranked)
        val f2160 = cand("Show S01E01 2160p x264", seeds = 20)
        val lone = MagnetSearch.rank(listOf(f2160), "1", "1", movie = false, title = "Show", prefQuality = 1)
        assertEquals(listOf(f2160), lone)
    }

    @Test
    fun audioLanguagePrefPullsMatchingReleaseUp() {
        val jp = cand("Show S01E01 1080p Japanese x264", seeds = 20)
        val en = cand("Show S01E01 1080p English x264", seeds = 20)
        val ranked = MagnetSearch.rank(
            listOf(en, jp), "1", "1", movie = false, title = "Show",
            prefAudioLangs = listOf("Japanese", "English"),
        )
        assertEquals(listOf(jp, en), ranked)
    }

    @Test
    fun languageTiersFromReleaseNames() {
        assertEquals(5, MagnetSearch.langTier("Movie 1080p ENG SUB Dual Audio"))
        assertEquals(4, MagnetSearch.langTier("[Ommex] Show Episode 945 [ENG SUB][1080p x265 AAC]"))
        assertEquals(4, MagnetSearch.langTier("Doraemon (2005) - 132 episodes - English subtitles [BATCH]"))
        assertEquals(3, MagnetSearch.langTier("Movie 2020 1080p English x264"))
        assertEquals(3, MagnetSearch.langTier("Movie 1080p", "yts"))
        assertEquals(2, MagnetSearch.langTier("Movie 2020 1080p BluRay x264"))
        assertEquals(1, MagnetSearch.langTier("Doraemon.2005.COMPLETE.SERIES.480p.HINDI.2CH.x265.[HashMiner]"))
        assertEquals(1, MagnetSearch.langTier("Ghost.Rider.2007.MULTi.VFF.1080p.HDLight.x264.AC3-T911"))
    }

    @Test
    fun rankPrefersEnglishOverResolution() {
        val hindi = cand(
            "Doraemon.2005.COMPLETE.SERIES.480p.HINDI.2CH.x265.[HashMiner] S01E01.mkv",
            size = 81_000_000L, seeds = 9,
        )
        val engSub = cand(
            "Doraemon (2005) - 132 episodes - English subtitles [BATCH] Doraemon (2005) - 001 [Yojigen].mkv",
            size = 699_000_000L, seeds = 12,
        )
        val raw = cand("[Pandoratv-raws] Doraemon (2005) 001~400 [720p] S01E01", size = 621_000_000L, seeds = 5)
        val ranked = MagnetSearch.rank(listOf(hindi, raw, engSub), "1", "1", movie = false, title = "Doraemon")
        assertEquals(listOf(engSub, raw, hindi), ranked)
    }

    @Test
    fun rankDemotesCameraRips() {
        val cam = cand("Movie 2026 1080p CAMRip x264", seeds = 500)
        val real720 = cand("Movie 2026 720p WEB x264", seeds = 5)
        val telecine = cand("Movie 2026 Pm TELECINE 1080p x264", seeds = 400)
        val ranked = MagnetSearch.rank(listOf(cam, telecine, real720), "", "", movie = true, title = "Movie")
        assertEquals(listOf(real720, cam, telecine), ranked)
    }

    @Test
    fun rankRequiresEpisodeForTv() {
        val right = cand("Show S02E03 1080p")
        val wrong = cand("Show S02E04 1080p")
        val ranked = MagnetSearch.rank(listOf(wrong, right), "2", "3", movie = false)
        assertEquals(listOf(right), ranked)
    }
}

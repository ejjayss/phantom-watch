package dev.phantomwatch.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class TmdbHostTest {
    @Before
    fun reset() {
        TmdbHost.bases = listOf("https://api.tmdb.org/3", "https://api.themoviedb.org/3")
        TmdbHost.base = TmdbHost.bases.first()
        TmdbHost.lang = "en-US"
    }

    @After
    fun teardown() {
        reset()
    }

    @Test
    fun hostsForRewritesToAlternatesInOrder() {
        assertEquals(
            listOf(
                "https://api.themoviedb.org/3/movie/1?api_key=k",
                "https://api.tmdb.org/3/movie/1?api_key=k",
            ),
            TmdbHost.hostsFor("https://api.themoviedb.org/3/movie/1?api_key=k"),
        )
    }

    @Test
    fun hostsForLeavesOtherUrlsAlone() {
        assertEquals(
            listOf("https://example.com/x"),
            TmdbHost.hostsFor("https://example.com/x"),
        )
    }

    @Test
    fun promoteMovesTheAnsweringHostFirst() {
        TmdbHost.promote("https://api.themoviedb.org/3/movie/1")
        assertEquals("https://api.themoviedb.org/3", TmdbHost.base)
        assertEquals("https://api.themoviedb.org/3", TmdbHost.bases.first())
        TmdbHost.promote("https://example.com/x")
        assertEquals("https://api.themoviedb.org/3", TmdbHost.base)
    }

    @Test
    fun localizedCoversEveryBase() {
        assertEquals(
            "https://api.themoviedb.org/3/movie/1?api_key=k&language=en-US",
            TmdbHost.localized("https://api.themoviedb.org/3/movie/1?api_key=k"),
        )
        assertEquals(
            "https://example.com/x",
            TmdbHost.localized("https://example.com/x"),
        )
    }

    @Test
    fun localizedIgnoresOriginalLanguageParam() {
        TmdbHost.lang = "ru-RU"
        assertEquals(
            "https://api.tmdb.org/3/discover/tv?api_key=k&with_original_language=ja&language=ru-RU",
            TmdbHost.localized("https://api.tmdb.org/3/discover/tv?api_key=k&with_original_language=ja"),
        )
        assertEquals(
            "https://api.tmdb.org/3/movie/1?api_key=k&language=fr-FR",
            TmdbHost.localized("https://api.tmdb.org/3/movie/1?api_key=k&language=fr-FR"),
        )
    }

    @Test
    fun localizedStillAppendsWhenTheUrlOnlyMentionsOriginalLanguage() {
        TmdbHost.lang = "fr-FR"
        assertEquals(
            "https://api.themoviedb.org/3/discover/tv?api_key=k&with_original_language=ja&language=fr-FR",
            TmdbHost.localized("https://api.themoviedb.org/3/discover/tv?api_key=k&with_original_language=ja"),
        )
    }

    @Test
    fun localizedStillAppendsNextToAnOriginalLanguageFilter() {
        TmdbHost.lang = "ru-RU"
        val anime = "https://api.tmdb.org/3/discover/tv?api_key=k&with_original_language=ja"
        assertEquals("$anime&language=ru-RU", TmdbHost.localized(anime))
    }

    @Test
    fun localizedSkipsTheOriginalLanguageFilter() {
        assertEquals(
            "https://api.themoviedb.org/3/discover/tv?api_key=k&with_original_language=ja&language=en-US",
            TmdbHost.localized("https://api.themoviedb.org/3/discover/tv?api_key=k&with_original_language=ja"),
        )
    }
}

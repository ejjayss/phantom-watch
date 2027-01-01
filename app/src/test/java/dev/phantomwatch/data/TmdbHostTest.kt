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
}

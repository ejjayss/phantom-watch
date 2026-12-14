package dev.phantomwatch.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class SeasonEpisodesTest {
    @Test
    fun cachedSeasonSkipsNetwork() = runBlocking {
        val eps = listOf(
            Episode(1, "One", "", null, null),
            Episode(2, "Two", "", null, null),
        )
        DetailCache.putEpisodes("tv", "season-cache-hit", 1, eps)
        assertEquals(eps, Tmdb.seasonEpisodes("tv", "bad-key", "season-cache-hit", 1))
    }
}

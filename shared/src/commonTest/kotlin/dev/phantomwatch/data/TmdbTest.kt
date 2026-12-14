package dev.phantomwatch.data

import dev.phantomwatch.json.JSONObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TmdbTest {
    private fun entry(vararg fields: Pair<String, Any?>): JSONObject {
        val o = JSONObject().put("id", 42)
        fields.forEach { (k, v) -> o.put(k, v) }
        return o
    }

    @Test
    fun futureMovieIsDropped() {
        val e = entry("title" to "Future Film", "release_date" to "2099-01-01")
        assertNull(Tmdb.titleOf(e))
    }

    @Test
    fun futureSeriesIsDropped() {
        val e = entry("media_type" to "tv", "name" to "Future Show", "first_air_date" to "2099-01-01")
        assertNull(Tmdb.titleOf(e))
    }

    @Test
    fun releasedMovieIsKeptWithYear() {
        val e = entry("title" to "Old Film", "release_date" to "2001-05-04")
        assertEquals("2001", Tmdb.titleOf(e)?.year)
    }

    @Test
    fun undatedTitleIsKept() {
        val e = entry("title" to "Undated Film")
        val t = Tmdb.titleOf(e)
        assertNotNull(t)
        assertEquals(null, t.year)
    }
}

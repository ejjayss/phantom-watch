package dev.phantomwatch.provider

import dev.phantomwatch.data.Title
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OracleLibraryTest {
    private val catalog = JSONObject(
        """{"items":{"1003596":{"kind":"movie","formats":[]},"tv:9:1:2":{"kind":"tv","season":"1","episode":"2","formats":[]}}}""",
    )

    @Test
    fun lookupByTmdbAndKind() {
        val movie = Title("1003596", "movie", "Avengers: Doomsday", null)
        assertEquals("movie", OracleLibrary.find(catalog, movie, "", "")?.optString("kind"))
        assertNull(OracleLibrary.find(catalog, Title("1003596", "tv", "X", null), "", ""))
    }

    @Test
    fun lookupTvEpisodeExact() {
        val tv = Title("9", "tv", "Show", null)
        assertEquals("1", OracleLibrary.find(catalog, tv, "1", "2")?.optString("season"))
        assertNull(OracleLibrary.find(catalog, tv, "1", "3"))
    }
}

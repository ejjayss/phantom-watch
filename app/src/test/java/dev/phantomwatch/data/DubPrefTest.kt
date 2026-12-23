package dev.phantomwatch.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DubPrefTest {
    private fun dub(label: String, base: Boolean = false, enSubs: Boolean = false) =
        Dub(label, "https://x/$label", true, "", emptyMap(), emptyList(), enSubs, base)

    @Test
    fun autoKeepsOriginalWhenItHasEnglishSubs() {
        val dubs = listOf(dub("Sub · HiAnime", base = true, enSubs = true), dub("English · HiAnime"))
        assertNull(DubPref.pickDefaultDub(dubs, listOf("English"), null, dubbed = false))
    }

    @Test
    fun autoFallsBackToPreferredDubWithoutSubs() {
        val dubs = listOf(dub("Sub · Vidora", base = true), dub("English · Vidora"))
        assertEquals("English", DubPref.pickDefaultDub(dubs, listOf("English"), null, dubbed = false))
    }

    @Test
    fun dubbedModeStillPicksPreferredDub() {
        val dubs = listOf(dub("Sub · HiAnime", base = true, enSubs = true), dub("English · HiAnime"))
        assertEquals("English", DubPref.pickDefaultDub(dubs, listOf("English"), null, dubbed = true))
    }
}

package dev.phantomwatch.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DubsTest {
    private fun f(label: String, dub: String? = null) =
        VideoFormat("https://x/$label", true, label, 1080, true, "", true, false, emptyMap(), null, dub)

    @Test
    fun aDubOnlyCutIsTheWholeList() {
        val dub = f("hianime-dub-1080p", "English")
        val out = Providers.dubsOf(listOf(dub), dub, emptyList())
        assertEquals(listOf("English · HiAnime"), out.map { it.label })
    }

    @Test
    fun sameLanguageFromManyProvidersIsOneRow() {
        val sub = f("hianime-1080p")
        val en1 = f("hianime-dub-1080p", "English")
        val en2 = f("vidlink-dub-1080p", "English")
        val en3 = f("allanime-dub-720p", "English")
        val out = Providers.dubsOf(listOf(sub, en1, en2, en3), sub, emptyList(), "Japanese")
        assertEquals(listOf("Japanese · HiAnime", "English · HiAnime"), out.map { it.label })
    }

    @Test
    fun baseLanguageDubIsNotListedTwice() {
        val sub = f("hianime-1080p")
        val jaDub = f("vidlink-dub-1080p", "Japanese")
        val en = f("vidlink-dub-720p", "English")
        val out = Providers.dubsOf(listOf(sub, jaDub, en), sub, emptyList(), "Japanese")
        assertEquals(listOf("Japanese · HiAnime", "English · VidLink"), out.map { it.label })
    }

    @Test
    fun theSubCutLeadsWhenBothCutsExist() {
        val sub = f("hianime-1080p")
        val dub = f("hianime-dub-1080p", "English")
        val out = Providers.dubsOf(listOf(sub, dub), sub, emptyList(), "Japanese")
        assertEquals(listOf("Japanese · HiAnime", "English · HiAnime"), out.map { it.label })
        assertTrue(out.first().base)
    }
}

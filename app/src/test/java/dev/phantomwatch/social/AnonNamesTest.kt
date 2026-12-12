package dev.phantomwatch.social

import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnonNamesTest {
    private val shape = Regex("[A-Z][a-z]+[A-Z][a-z]+")

    @Test
    fun anIdKeepsItsNameAcrossReleases() {
        assertEquals("RapidAlpaca", AnonNames.forId("00000000-0000-4000-8000-000000000000"))
    }

    @Test
    fun everyNameIsTwoCapitalisedWords() {
        repeat(200) {
            val name = AnonNames.forId(UUID.randomUUID().toString())
            assertTrue(name, name.matches(shape))
        }
    }

    @Test
    fun differentIdsMostlyDiffer() {
        val distinct = List(200) { AnonNames.forId(UUID.randomUUID().toString()) }.toSet()
        assertTrue("only ${distinct.size} distinct names", distinct.size > 180)
    }
}

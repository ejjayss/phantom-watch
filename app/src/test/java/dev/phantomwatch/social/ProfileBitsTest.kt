package dev.phantomwatch.social

import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileBitsTest {
    @Test
    fun parsesAvatarsRolesAndNames() {
        val bits = Social.parseProfileBits(
            """[{"user_id":"u1","avatar_key":"cat","role":"developer","display_name":"Ace"},""" +
                """{"user_id":"u2","avatar_key":"","role":"user","display_name":""},""" +
                """{"user_id":"u3","avatar_key":"dog","role":null,"display_name":null},""" +
                """{"user_id":"u4","avatar_key":"fox"},""" +
                """{"user_id":"u5","avatar_key":null,"role":null,"display_name":null}]""",
        )
        assertEquals(mapOf("u1" to "cat", "u3" to "dog", "u4" to "fox"), bits.avatars)
        assertEquals(setOf("u1"), bits.developers)
        assertEquals(mapOf("u1" to "Ace"), bits.names)
    }

    @Test
    fun garbageBodyGivesEmptyBits() {
        val bits = Social.parseProfileBits("not json")
        assertEquals(emptyMap<String, String>(), bits.avatars)
        assertEquals(emptySet<String>(), bits.developers)
        assertEquals(emptyMap<String, String>(), bits.names)
    }
}

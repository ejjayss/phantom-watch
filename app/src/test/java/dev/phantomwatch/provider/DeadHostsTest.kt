package dev.phantomwatch.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeadHostsTest {
    @Test
    fun theProbeForgivesAHangOnceTheHostStreams() {
        DeadHosts.markHang("https://hung.example/a", 120)
        assertTrue(DeadHosts.blocked("https://hung.example/a"))
        DeadHosts.forgive("https://hung.example/a")
        assertFalse(DeadHosts.blocked("https://hung.example/a"))
    }

    @Test
    fun theProbeForgivesAnErrorBan() {
        DeadHosts.mark("https://err.example/a", 2)
        DeadHosts.forgive("https://err.example/a")
        assertFalse(DeadHosts.blocked("https://err.example/a"))
    }

    @Test
    fun aRateLimitCooldownExpiresWithoutAProbe() {
        DeadHosts.cooldown("https://rate.example/a", 10)
        assertTrue(DeadHosts.blocked("https://rate.example/a"))
        DeadHosts.cooldown("https://rate.example/a", 0)
        assertFalse(DeadHosts.blocked("https://rate.example/a"))
    }

    @Test
    fun aKeptHostIsNeverBannedByAHang() {
        DeadHosts.keepHost("https://kept.example/a")
        assertFalse(DeadHosts.markHang("https://kept.example/a", 120))
        assertFalse(DeadHosts.blocked("https://kept.example/a"))
    }

    @Test
    fun spacedProviderUrlsStillBanByHost() {
        val url = "https://www.fzmovies.cms/movie-Batman: Knightfall - Part 1_1080P-.html/season-0/episode-0-r480P-264-h265"
        assertEquals("www.fzmovies.cms", DeadHosts.hostOf(url))
        DeadHosts.cooldown(url, 10)
        assertTrue(DeadHosts.blocked(url))
        DeadHosts.forgive(url)
    }

    @Test
    fun loopbackIsNeverBanned() {
        DeadHosts.markHang("http://127.0.0.1:41015/s/t/stream.mkv", 5)
        DeadHosts.mark("http://127.0.0.1:41015/s/t/stream.mkv", 1)
        assertFalse(DeadHosts.blocked("http://127.0.0.1:41015/s/t/stream.mkv"))
    }

    @Test
    fun aKeptHostIsStillBannedByAnError() {
        DeadHosts.keepHost("https://kept-err.example/a")
        DeadHosts.mark("https://kept-err.example/a", 2)
        assertTrue(DeadHosts.blocked("https://kept-err.example/a"))
    }
}

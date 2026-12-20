package dev.phantomwatch.provider

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ResolveTest {
    private fun bundle(url: String) = Resolve.Bundle(listOf(VideoFormat(url, false, "l", 720)), emptyList(), null)

    @Test
    fun concurrentLoadsShareOneCall() = runBlocking {
        val calls = AtomicInteger()
        val gate = CompletableDeferred<Unit>()
        val block: suspend () -> Resolve.Bundle = { calls.incrementAndGet()
            gate.await()
            bundle("a") }
        val one = async { Resolve.load("t-share", block = block) }
        val two = async { Resolve.load("t-share", block = block) }
        yield()
        gate.complete(Unit)
        assertEquals("a", one.await().formats[0].url)
        assertEquals("a", two.await().formats[0].url)
        assertEquals(1, calls.get())
    }

    @Test
    fun cachedResultSkipsSecondCall() = runBlocking {
        val calls = AtomicInteger()
        val block: suspend () -> Resolve.Bundle = { calls.incrementAndGet()
            bundle("b") }
        Resolve.load("t-cache", block = block)
        Resolve.load("t-cache", block = block)
        assertEquals("b", Resolve.load("t-cache", block = block).formats[0].url)
        assertEquals(1, calls.get())
    }

    @Test
    fun freshBypassesCache() = runBlocking {
        val calls = AtomicInteger()
        val block: suspend () -> Resolve.Bundle = { calls.incrementAndGet()
            bundle("c") }
        Resolve.load("t-fresh", block = block)
        Resolve.load("t-fresh", fresh = true, block = block)
        assertEquals(2, calls.get())
    }

    @Test
    fun cachedOrderRespectsNewBans() = runBlocking {
        val block: suspend () -> Resolve.Bundle = {
            Resolve.Bundle(
                listOf(
                    VideoFormat("https://dead.example/v.mp4", false, "dead-1080p", 1080),
                    VideoFormat("https://ok.example/v.mp4", false, "ok-720p", 720),
                ),
                emptyList(), null,
            )
        }
        Resolve.load("t-ban", block = block)
        DeadHosts.cooldown("https://dead.example/v.mp4", 10)
        val again = Resolve.load("t-ban", block = block)
        assertEquals("https://ok.example/v.mp4", again.formats[0].url)
        DeadHosts.forgive("https://dead.example/v.mp4")
    }

    @Test
    fun freshTokenIsCurrent() {
        val guard = GenerationGuard()
        org.junit.Assert.assertTrue(guard.isCurrent(guard.next()))
    }

    @Test
    fun olderTokenGoesStaleOnNextResolve() {
        val guard = GenerationGuard()
        val first = guard.next()
        val second = guard.next()
        org.junit.Assert.assertFalse(guard.isCurrent(first))
        org.junit.Assert.assertTrue(guard.isCurrent(second))
    }

    @Test
    fun emptyResultIsNotCached() = runBlocking {
        val calls = AtomicInteger()
        val block: suspend () -> Resolve.Bundle = {
            calls.incrementAndGet()
            Resolve.Bundle(emptyList(), emptyList(), null)
        }
        Resolve.load("t-empty", block = block)
        Resolve.load("t-empty", block = block)
        assertEquals(2, calls.get())
    }
}

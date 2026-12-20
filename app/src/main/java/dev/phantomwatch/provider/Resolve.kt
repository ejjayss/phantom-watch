package dev.phantomwatch.provider

import dev.phantomwatch.core.AppLog
import dev.phantomwatch.data.Sub
import dev.phantomwatch.data.Title
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

// retry or relink starts a new resolve while the old one is still awaiting,
// the old token losing the race is how stale results used to overwrite fresh ones
internal class GenerationGuard {
    private val current = AtomicLong(0)

    fun next(): Long = current.incrementAndGet()

    fun isCurrent(token: Long): Boolean = token == current.get()

    fun dropIfStale(token: Long, tag: String): Boolean {
        if (isCurrent(token)) return false
        AppLog.d(tag)
        return true
    }
}

object Resolve {
    data class Bundle(val formats: List<VideoFormat>, val subs: List<Sub>, val imdb: String?)

    private const val TTL = 5 * 60_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val done = HashMap<String, Pair<Long, Bundle>>()
    private val running = HashMap<String, Deferred<Bundle>>()

    private fun key(media: Title, season: String, episode: String) =
        "${media.kind}|${media.id}|$season|$episode"

    // rank order is baked into the cached bundle, a settings change must not serve the old pick
    fun clear() {
        scope.launch {
            mutex.withLock {
                done.clear()
                running.clear()
            }
        }
    }

    fun prefetch(media: Title, season: String, episode: String) {
        scope.launch {
            try {
                val b = streams(media, season, episode)
                AppLog.d("prefetch ${media.title}: ${b.formats.size} formats")
            } catch (_: Exception) {
                AppLog.d("prefetch ${media.title} failed")
            }
        }
    }

    suspend fun streams(media: Title, season: String, episode: String, fresh: Boolean = false): Bundle =
        load(key(media, season, episode), fresh) { solve(media, season, episode) }

    internal suspend fun load(k: String, fresh: Boolean = false, block: suspend () -> Bundle): Bundle {
        if (!fresh) {
            mutex.withLock {
                done[k]?.let {
                    if (System.currentTimeMillis() - it.first < TTL) {
                        // bans land after solve, cached order still points at the dead host
                        return it.second.copy(formats = Providers.rankLast(it.second.formats) { DeadHosts.blocked(it) })
                    }
                }
            }
        }
        val d = mutex.withLock {
            running[k] ?: scope.async { block() }.also { running[k] = it }
        }
        val b = try {
            d.await()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            mutex.withLock { if (running[k] === d) running.remove(k) }
            throw e
        }
        mutex.withLock {
            if (running[k] === d) {
                running.remove(k)
                if (b.formats.isNotEmpty()) {
                    done[k] = System.currentTimeMillis() to b
                    if (done.size > 32) done.clear()
                }
            }
        }
        return b
    }

    private suspend fun solve(media: Title, season: String, episode: String): Bundle {
        if (TorrentEngine.providersOff()) return Bundle(emptyList(), emptyList(), null)
        val (formats, subs, imdb) = Providers.directAll(media.id, media.kind, season, episode, media.title)
        return Bundle(formats, subs, imdb?.removePrefix("tt"))
    }
}

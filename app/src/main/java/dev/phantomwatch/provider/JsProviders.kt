package dev.phantomwatch.provider

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import dev.phantomwatch.BuildConfig
import dev.phantomwatch.core.AppLog
import dev.phantomwatch.core.Http
import dev.phantomwatch.core.RemoteConfig
import dev.phantomwatch.data.Settings
import dev.phantomwatch.data.TmdbHost
import dev.phantomwatch.data.initialQualityOrder
import dev.phantomwatch.data.qualityHeights
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

object JsProviders : ProviderBridge {
    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(8)
    private val voePool = Executors.newSingleThreadExecutor()
    private val seq = AtomicInteger()
    private val started = AtomicBoolean()

    @Volatile
    private var created = CompletableDeferred<Unit>()

    @Volatile
    private var ready = CompletableDeferred<Unit>()
    private val viewLock = Any()
    private val waiting = ConcurrentHashMap<String, CompletableDeferred<JSONObject?>>()
    private val longClient by lazy { Http.client.newBuilder().readTimeout(30, TimeUnit.SECONDS).build() }

    private var app: Context? = null
    private var script = ""

    @Volatile
    private var view: WebView? = null

    @Volatile
    private var evaluatedScript: String? = null

    @Volatile
    private var execView: WebView? = null

    @Volatile
    private var execReady = CountDownLatch(1)
    private val execLock = Any()

    @Volatile
    var engineDown = false
        private set

    fun init(ctx: Context) {
        app = ctx.applicationContext
        script = try {
            ctx.applicationContext.assets.open("providers.js").bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            AppLog.d("js asset ${e.javaClass.simpleName}")
            ""
        }
    }

    override suspend fun resolve(leg: String, args: JSONObject, timeoutSec: Long): JSONObject? {
        val t0 = System.currentTimeMillis()
        val out = withTimeoutOrNull(timeoutSec * 1000) {
            val w = view() ?: return@withTimeoutOrNull null
            ready.await()
            val id = "r" + seq.incrementAndGet()
            val d = CompletableDeferred<JSONObject?>()
            waiting[id] = d
            val js = "window.__pwRun(${JSONObject.quote(id)}, ${JSONObject.quote(leg)}, ${JSONObject.quote(args.toString())})"
            main.post { w.evaluateJavascript(js, null) }
            try {
                d.await()
            } finally {
                waiting.remove(id)
            }
        }
        AppLog.d("js $leg ${if (out == null) "none" else "${System.currentTimeMillis() - t0}ms n=${out.optJSONArray("formats")?.length() ?: -1}"}")
        return out
    }

    // canonical pick order lives in providers.js, this asks for it
    override suspend fun sortOrder(formats: List<VideoFormat>): List<VideoFormat>? {
        if (formats.size < 2) return formats
        val arr = JSONArray()
        formats.forEach { f ->
            arr.put(
                JSONObject()
                    .put("url", f.url)
                    .put("isHls", f.isHls)
                    .put("label", f.label)
                    .put("height", f.height)
                    .put("english", f.english)
                    .put("enSubs", f.enSubs)
                    .put("enAudio", f.enAudio)
                    .put("dub", f.dub.orEmpty()),
            )
        }
        val prefs = JSONObject()
        app?.let {
            prefs.put("prefAudio", TorrentEngine.audioPref(it))
            prefs.put("prefAudioLangs", JSONArray(Settings.audioLangNames(it)))
            val order = initialQualityOrder(TorrentEngine.qualityPref(it))
            // old cached ota script only reads prefQuality, it keeps top choice
            prefs.put("prefQuality", order.first())
            prefs.put("prefQualities", JSONArray(qualityHeights(order)))
        }
        val out = withTimeoutOrNull(8000) {
            val w = view() ?: return@withTimeoutOrNull null
            ready.await()
            val id = "s" + seq.incrementAndGet()
            val d = CompletableDeferred<JSONObject?>()
            waiting[id] = d
            val js = "window.__pwSort(${JSONObject.quote(id)}, ${JSONObject.quote(arr.toString())}, ${JSONObject.quote(prefs.toString())})"
            main.post { w.evaluateJavascript(js, null) }
            try {
                d.await()
            } finally {
                waiting.remove(id)
            }
        }
        val order = out?.optJSONArray("order") ?: return null
        val byUrl = formats.associateBy { it.url }.toMutableMap()
        val sorted = mutableListOf<VideoFormat>()
        for (i in 0 until order.length()) {
            byUrl.remove(order.optString(i))?.let { sorted.add(it) }
        }
        sorted.addAll(byUrl.values)
        return sorted
    }

    private suspend fun view(): WebView? {
        if (started.compareAndSet(false, true)) {
            main.post {
                view = build()
                created.complete(Unit)
            }
        }
        created.await()
        return view
    }

    // debug runs the bundled bundle so a leg can be tried without a signed deploy
    private fun scriptSource(): String = if (BuildConfig.DEBUG) script else RemoteConfig.script() ?: script

    @SuppressLint("SetJavaScriptEnabled")
    private fun build(): WebView? {
        val ctx = app ?: run { engineDown = true
            return null }
        val src = scriptSource()
        if (src.isEmpty()) {
            engineDown = true
            return null
        }
        evaluatedScript = src
        val w = WebView(ctx)
        w.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
            blockNetworkLoads = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
        }
        w.addJavascriptInterface(Bridge(w), "pw")
        w.webViewClient = object : WebViewClient() {
            override fun onPageFinished(v: WebView, url: String) {
                v.evaluateJavascript(src, null)
                ready.complete(Unit)
            }
        }
        w.loadDataWithBaseURL("https://phantom.local/", "<html></html>", "text/html", "utf-8", null)
        return w
    }

    // a refreshed OTA script only matters once the realm evaluating it is
    // rebuilt, an old view keeps running the old script until process death
    fun resetScriptIfStale() {
        if (view == null) return
        val current = scriptSource()
        if (current.isEmpty() || current == evaluatedScript) return
        val old = synchronized(viewLock) {
            val v = view
            view = null
            evaluatedScript = null
            started.set(false)
            created = CompletableDeferred()
            ready = CompletableDeferred()
            v
        }
        if (old != null) main.post { runCatching { old.destroy() } }
        waiting.keys.forEach { waiting.remove(it)?.complete(null) }
        AppLog.d("js script refreshed, view reset")
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildExecView(): WebView? {
        val ctx = app ?: return null
        val w = WebView(ctx)
        w.settings.apply {
            javaScriptEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
            blockNetworkLoads = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
        }
        w.webViewClient = object : WebViewClient() {
            override fun onPageFinished(v: WebView, url: String) {
                execReady.countDown()
            }
        }
        w.loadDataWithBaseURL("https://phantom.local/", "<html></html>", "text/html", "utf-8", null)
        return w
    }

    private fun ensureExec(): Boolean {
        if (execView != null && execReady.count == 0L) return true
        synchronized(execLock) {
            if (execView != null) return execReady.await(5, TimeUnit.SECONDS)
            main.post { execView = buildExecView() }
            return execReady.await(5, TimeUnit.SECONDS)
        }
    }

    // a timed out script keeps running in webview and would stall every
    // later exec on same view, so drop view and rebuild on next use
    // only the view this call used: an older call timing out late must not
    // destroy the healthy replacement a newer call is already running on
    private fun resetExecView(expected: WebView?) {
        if (expected == null) return
        val doomed = synchronized(execLock) {
            if (execView === expected) {
                execView = null
                execReady = CountDownLatch(1)
                expected
            } else null
        }
        if (doomed != null) main.post { runCatching { doomed.destroy() } }
    }

    private fun runExec(code: String): JSONObject {
        if (!ensureExec()) return JSONObject().put("error", "noview")
        val latch = CountDownLatch(1)
        val out = AtomicReference<String?>()
        val err = AtomicReference<String?>()
        val used = AtomicReference<WebView?>()
        main.post {
            val w = execView
            used.set(w)
            if (w == null) {
                err.set("noview")
                latch.countDown()
                return@post
            }
            try {
                w.evaluateJavascript(code) { raw ->
                    if (raw == null || raw == "null" || raw == "undefined") {
                        err.set("empty")
                    } else {
                        out.set(runCatching { JSONArray("[$raw]").optString(0) }.getOrNull() ?: raw.trim('"'))
                    }
                    latch.countDown()
                }
            } catch (e: Exception) {
                err.set(e.javaClass.simpleName)
                latch.countDown()
            }
        }
        if (!latch.await(8, TimeUnit.SECONDS)) {
            resetExecView(used.get())
            return JSONObject().put("error", "timeout")
        }
        err.get()?.let { return JSONObject().put("error", it) }
        return JSONObject().put("result", out.get().orEmpty())
    }

    private class Bridge(private val host: WebView) {
        // replies stay on the view that started the call: after a script
        // reload the JS id counters restart, so a late reply evaluated on
        // the replacement view could answer an unrelated new request
        private fun reply(js: String) {
            main.post { runCatching { host.evaluateJavascript(js, null) } }
        }

        @JavascriptInterface
        fun http(id: String, reqJson: String) {
            pool.execute {
                // tmdb hosts walk on failure here too, legs build urls from the one preferred base
                val startUrl = runCatching { JSONObject(reqJson).optString("url") }.getOrDefault("")
                var lastError = "http"
                var res: JSONObject? = null
                for (url in TmdbHost.hostsFor(startUrl)) {
                    res = try {
                        val req = JSONObject(reqJson)
                        val b = Request.Builder().url(url)
                            .header("User-Agent", Providers.UA)
                        req.optString("referer").takeIf { it.isNotEmpty() }?.let { b.header("Referer", it) }
                        req.optJSONObject("headers")?.let { h ->
                            h.keys().forEach { k -> b.header(k, h.optString(k)) }
                        }
                        val method = req.optString("method", "GET").trim().uppercase().ifEmpty { "GET" }
                        val reqBody = req.optString("body")
                        val type = req.optString("contentType", "application/json").ifEmpty { "application/json" }
                        if (method == "GET" || method == "HEAD") b.method(method, null)
                        else b.method(method, reqBody.toRequestBody(type.toMediaType()))
                        val sec = req.optLong("timeout", 10).coerceIn(1, 20)
                        val call = (if (sec > 10) longClient else Http.client).newCall(b.build())
                        call.timeout().deadline(sec, TimeUnit.SECONDS)
                        call.execute().use { r ->
                            val body = r.body?.string().orEmpty()
                            val host = url.substringAfter("://").substringBefore('/')
                            if (r.code !in 200..299) AppLog.d("http $host ${r.code}")
                            TmdbHost.promote(url)
                            val hs = JSONObject()
                            r.headers.toMultimap().forEach { (k, v) -> hs.put(k, JSONArray(v)) }
                            JSONObject().put("code", r.code).put("headers", hs).put("body", body)
                        }
                    } catch (e: Exception) {
                        AppLog.d("http ${reqJson.take(80)} ${e.toString().take(80)}")
                        lastError = e.javaClass.simpleName
                        null
                    }
                    if (res != null) break
                }
                val out = res ?: JSONObject().put("error", lastError)
                reply(
                    "window.__pwBridge.httpDone(${JSONObject.quote(id)}, ${JSONObject.quote(out.toString())})",
                )
            }
        }

        @JavascriptInterface
        fun exec(id: String, code: String) {
            pool.execute {
                val res = try {
                    JsProviders.runExec(code)
                } catch (e: Exception) {
                    JSONObject().put("error", e.javaClass.simpleName)
                }
                reply(
                    "window.__pwBridge.execDone(${JSONObject.quote(id)}, ${JSONObject.quote(res.toString())})",
                )
            }
        }

        // blocks this thread until the extractor WebView finds the media URL
        @JavascriptInterface
        fun voe(id: String, code: String) {
            val ctx = app
            if (ctx == null) {
                reply("window.__pwBridge.voeDone(${JSONObject.quote(id)}, ${JSONObject.quote(JSONObject().put("error", "nocx").toString())})")
                return
            }
            voePool.execute {
                val res = try {
                    VoeExtract.resolve(ctx, code)
                } catch (e: Exception) {
                    JSONObject().put("error", e.javaClass.simpleName)
                }
                reply("window.__pwBridge.voeDone(${JSONObject.quote(id)}, ${JSONObject.quote(res.toString())})")
            }
        }

        @JavascriptInterface
        fun done(id: String, result: String) {
            val json = try {
                JSONObject(result)
            } catch (_: Exception) {
                null
            }
            JsProviders.waiting.remove(id)?.complete(json)
        }

        @JavascriptInterface
        fun fail(id: String, msg: String) {
            AppLog.d("js fail $msg")
            JsProviders.waiting.remove(id)?.complete(null)
        }

        @JavascriptInterface
        fun log(msg: String) {
            AppLog.d("js $msg")
        }
    }
}

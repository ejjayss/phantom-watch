package dev.phantomwatch.core

import android.content.Context
import com.google.firebase.crashlytics.FirebaseCrashlytics
import dev.phantomwatch.BuildConfig
import java.io.File
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

object AppLog {
    private val buf = ArrayDeque<String>()
    private val fmt = DateTimeFormatter.ofPattern("HH:mm:ss.SSS")
    private val writer = Executors.newSingleThreadExecutor()
    private var sink: File? = null
    private const val MAX_LINES = 500
    private const val MAX_BYTES = 200_000L
    private const val MAX_LINE = 2_000
    private val URL_RE = Regex("https?://\\S+")

    fun snapshot(): List<String> = synchronized(buf) { buf.toList() }

    fun deviceLine(): String =
        "PhantomWatch ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · " +
            "${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})"

    fun init(ctx: Context) {
        val f = File(ctx.filesDir, "applog.txt")
        sink = f
        val kept = runCatching { f.readLines() }.getOrDefault(emptyList()).takeLast(MAX_LINES)
        synchronized(buf) {
            buf.clear()
            kept.forEach { buf.addLast(it) }
        }
    }

    fun d(msg: String) {
        val line = "${fmt.format(LocalTime.now())} $msg"
        synchronized(buf) {
            buf.addLast(line)
            while (buf.size > 300) buf.removeFirst()
        }
        runCatching { FirebaseCrashlytics.getInstance().log(safe(line)) }
        val f = sink ?: return
        writer.execute {
            runCatching {
                f.appendText("${safe(line)}\n")
                if (f.length() > MAX_BYTES) trim(f)
            }
        }
    }

    private fun safe(line: String): String = URL_RE.replace(line, "<url>").take(MAX_LINE)

    // a line budget is not a byte budget, 500 fat lines still blow the cap
    private fun trim(f: File) {
        val keep = ArrayList<String>()
        var size = 0L
        for (line in f.readLines().asReversed()) {
            if (keep.size >= MAX_LINES) break
            size += line.length + 1
            if (size > MAX_BYTES) break
            keep.add(line)
        }
        f.writeText(keep.asReversed().joinToString("\n") + "\n")
    }

    fun clear() {
        synchronized(buf) { buf.clear() }
        val f = sink ?: return
        writer.execute { runCatching { f.writeText("") } }
    }
}

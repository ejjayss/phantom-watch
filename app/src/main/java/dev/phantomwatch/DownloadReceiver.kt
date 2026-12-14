package dev.phantomwatch

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.phantomwatch.data.Downloads

// exported for the companion app, so extras are untrusted: rescan MediaStore instead
class DownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val pending = goAsync()
        val app = context.applicationContext
        Thread {
            try {
                Downloads.importPhantomDownloads(app)
                // the scan misses companion-owned videos when broad video
                // access is denied; the completion intent can carry a
                // per-file read grant for its own uri, importOne verifies
                // the row is a phantom download before touching it
                intent.data?.let { Downloads.importOne(app, it) }
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }.start()
    }

    companion object {
        const val ACTION = "dev.phantomwatch.action.DOWNLOAD_DONE"
    }
}

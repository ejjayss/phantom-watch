package dev.phantomwatch

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.phantomwatch.di.appContainer

// exported for the companion app, so extras are untrusted: rescan MediaStore instead
class DownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val pending = goAsync()
        val downloads = context.appContainer().downloads
        Thread {
            try {
                downloads.importPhantomDownloads()
                // the scan misses companion-owned videos when broad video
                // access is denied; the completion intent can carry a
                // per-file read grant for its own uri, importOne verifies
                // the row is a phantom download before touching it
                intent.data?.let { downloads.importOne(it) }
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

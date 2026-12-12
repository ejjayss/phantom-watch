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

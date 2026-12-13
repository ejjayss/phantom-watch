package dev.phantomwatch.player

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// the debug log FAB must stay off the player
object PlayerUi {
    var fullscreen by mutableStateOf(false)
    var token = 0

    // survives the screen rebuild on episode change, cleared when leaving the player
    var brightness: Float? = null

    fun bumpVolume(ctx: Context, delta: Int): Float {
        val am = ctx.getSystemService(AudioManager::class.java) ?: return 0f
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val min = if (android.os.Build.VERSION.SDK_INT >= 28) am.getStreamMinVolume(AudioManager.STREAM_MUSIC) else 0
        val v = (am.getStreamVolume(AudioManager.STREAM_MUSIC) + delta).coerceIn(min, max)
        // no show-ui flag: the swipe hud is the volume readout here too
        am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
        return (v - min).toFloat() / (max - min).coerceAtLeast(1)
    }

    val hidesChrome: Boolean get() = fullscreen || Pip.inPip

    fun applyBrightness(activity: Activity?, value: Float?) {
        val w = activity?.window ?: return
        val lp = w.attributes
        lp.screenBrightness = value ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        w.attributes = lp
    }
}

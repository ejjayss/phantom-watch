package dev.phantomwatch.player

import android.app.Activity
import android.content.Context
import android.os.Build
import android.view.SurfaceView

// hdr video pulls panel into extended range, compositor pays out of every sdr layer,
// theme and subs read dark, panel with no hdr range has nothing to hand out
internal fun hdrPanelOf(context: Context): Boolean =
    (context as? Activity)?.window?.decorView?.display?.hdrCapabilities?.supportedHdrTypes?.isNotEmpty() == true

internal fun applyHeadroom(sv: SurfaceView, fullscreen: Boolean, hdrPanel: Boolean) {
    if (Build.VERSION.SDK_INT >= 35) sv.setDesiredHdrHeadroom(if (fullscreen && hdrPanel) 0f else 1f)
}

// theme and subs are sdr layers too, hdr window drags them down to fraction of white
internal fun capWindowHeadroom(activity: Activity?) {
    if (Build.VERSION.SDK_INT >= 35) runCatching { activity?.window?.setDesiredHdrHeadroom(1f) }
}

internal fun releaseWindowHeadroom(activity: Activity?) {
    if (Build.VERSION.SDK_INT >= 35) runCatching { activity?.window?.setDesiredHdrHeadroom(0f) }
}

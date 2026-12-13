package dev.phantomwatch.player

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember

// the landscape request in PlayerScreen runs before the resolving early
// return, but the stream-keyed restore never registers on that path, so
// leaving while still resolving must unlock orientation here instead
@Composable
internal fun ResolvingOrientationGuard(token: Int, activity: Activity?): MutableState<Boolean> {
    val seen = remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose {
            if (!seen.value && PlayerUi.token == token) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
    return seen
}

package dev.phantomwatch.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.dp
import kotlin.math.abs

internal class StageDrag(
    private val spec: StageSpec,
    private val st: StageState,
    private val m: StageMetrics,
    private val sc: PointerInputScope,
) {
    private var startSide = 0
    private var accX = 0f
    private var accY = 0f
    private var vertical = false
    private var horizontal = false
    private var seekFrom = 0f
    private var sheetZone = false
    private var seekZone = false
    private var fromEdge = false
    private val vel = VelocityTracker()

    fun start(p: Offset) {
        with(sc) {
            with(spec) {
                val mid = size.width / 2f
                val dead = 40.dp.toPx()
                fromEdge = p.y < m.edgePx
                startSide = when {
                    fromEdge -> 0
                    p.x < mid - dead -> 1
                    p.x > mid + dead -> 2
                    else -> 0
                }
                accX = 0f
                accY = 0f
                vertical = false
                horizontal = false
                seekFrom = if (m.liveDur.value > 0) {
                    (m.livePos.value.toFloat() / m.liveDur.value).coerceIn(0f, 1f)
                } else {
                    0f
                }
                sheetZone = !fromEdge && p.y >= m.zone.value()
                seekZone = seekZoneAt(p.y)
                vel.resetTracking()
            }
        }
    }

    // seek bar and button row own their own gestures, a horizontal drag
    // starting there must not also become a picture seek
    private fun seekZoneAt(y: Float): Boolean = with(sc) {
        m.liveControls.value && !fromEdge && y >= size.height - (
            8.dp.toPx() + maxOf(spec.seekInset, m.bottomPad).toPx() +
                (if (spec.seekBar) 24.dp.toPx() else 12.dp.toPx()) + m.ctrlBox.toPx()
        )
    }

    fun end() {
        with(spec) {
            if (st.pinch[0] != 0) {
                m.dropSeekSwipe()
                onSwipeEnd()
            } else if (sheetZone) onSheetDragEnd(vel.calculateVelocity().y)
            else if (horizontal) m.endSeekSwipe()
            else if (vertical) onSwipeEnd()
        }
    }

    fun cancel() {
        with(spec) {
            if (st.pinch[0] != 0) {
                m.dropSeekSwipe()
                onSwipeEnd()
            } else if (sheetZone) onSheetDragEnd(0f)
            else if (horizontal) m.endSeekSwipe()
            else if (vertical) onSwipeEnd()
        }
    }

    fun drag(change: PointerInputChange, delta: Offset) {
        if (fromEdge) return
        with(spec) {
            if (sheetZone) {
                vel.addPointerInputChange(change)
                change.consume()
                onSheetDrag(delta.y)
                return
            }
            if (seekZone || locked || st.pinch[0] != 0) return
            movement(change, delta)
        }
    }

    private fun movement(change: PointerInputChange, delta: Offset) {
        with(spec) {
            accX += delta.x
            accY += delta.y
            if (!vertical && !horizontal) axisLock()
            if (vertical && startSide != 0) {
                change.consume()
                onSwipe(startSide == 1, delta.y)
            } else if (horizontal) {
                change.consume()
                seekStep()
            }
        }
    }

    private fun axisLock() {
        if (abs(accY) > abs(accX) * 1.5f && abs(accY) > 24f) {
            vertical = true
        } else if (abs(accX) > abs(accY) * 1.5f && abs(accX) > 24f) {
            horizontal = true
        }
    }

    private fun seekStep() {
        with(sc) {
            with(spec) {
                val dur = m.liveDur.value
                if (dur <= 0) return
                // full stage width is fixed span, predictable at any length
                val span = size.width.toFloat().coerceAtLeast(1f)
                val f = (seekFrom + accX / span * SEEK_SWIPE_MS / dur).coerceIn(0f, 1f)
                st.seekSwipe = f
                st.swipeShown = f
                onScrub(f)
            }
        }
    }
}

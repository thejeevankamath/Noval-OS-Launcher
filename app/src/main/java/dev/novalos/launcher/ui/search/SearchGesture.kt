package dev.novalos.launcher.ui.search

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import dev.novalos.launcher.ui.common.Motion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * Drives Universal Search from 0 (closed) to 1 (open). The finger writes [progress] directly and
 * the release hands its velocity to a spring, so the gesture and the animation are one motion
 * that can be caught and reversed at any point.
 */
@Stable
class SearchGesture(
    private val scope: CoroutineScope,
    private val travelPx: Float,
    private val allowed: () -> Boolean,
) {
    val animation = Animatable(0f)
    val progress: Float get() = animation.value.coerceIn(0f, 1f)

    /** Where the gesture is heading; focus and keyboard follow this, not the animation. */
    var isOpen by mutableStateOf(false)
        private set

    private var dragging = false

    /** Set on every touch in the App List: whether the list was at its start when the finger landed. */
    var armed = false

    /** Returns the part of [deltaY] that was used. */
    fun dragBy(deltaY: Float): Float {
        if (!allowed() && progress == 0f) return 0f
        val next = (animation.value + deltaY / travelPx).coerceIn(0f, 1f)
        val used = (next - animation.value) * travelPx
        if (used == 0f) return 0f
        dragging = true
        scope.launch(start = CoroutineStart.UNDISPATCHED) { animation.snapTo(next) }
        return used
    }

    fun release(velocityY: Float) {
        if (!dragging) return
        val open = when {
            velocityY > FLING -> true
            velocityY < -FLING -> false
            else -> progress > 0.35f
        }
        settle(open, velocityY / travelPx)
    }

    fun open() { if (allowed()) settle(true) }
    fun close() = settle(false)

    fun settle(open: Boolean, velocity: Float = animation.velocity) {
        dragging = false
        isOpen = open
        scope.launch { animation.animateTo(if (open) 1f else 0f, Motion.overlay(), velocity) }
    }

    /**
     * Attached around the App List. Swiping down scrolls the list like any other; only a swipe
     * that began with the list already at its start ([armed]) pulls search in. Reaching the start
     * part-way through a swipe just stops there, so scrolling back up never opens search by accident.
     */
    val nestedScroll = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
            // Once search is coming in, it owns the gesture until fully pushed back.
            if (dragging && progress > 0f && source == NestedScrollSource.UserInput) Offset(0f, dragBy(available.y))
            else Offset.Zero

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
            if (armed && available.y > 0 && source == NestedScrollSource.UserInput) Offset(0f, dragBy(available.y))
            else Offset.Zero

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (!dragging) return Velocity.Zero
            release(available.y)
            return available
        }
    }

    private companion object { const val FLING = 700f }
}

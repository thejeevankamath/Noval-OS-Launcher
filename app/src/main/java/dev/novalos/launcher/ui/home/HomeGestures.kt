package dev.novalos.launcher.ui.home

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.util.VelocityTracker

/** In edit mode a brief hold is enough to pick an icon up, while a quick swipe still turns the page. */
private const val EDIT_HOLD_MS = 160L

/**
 * Long-press-and-drag for the whole home screen. It sits at the root and listens in the Initial
 * pass because a dragged icon outlives the page it started on: a detector on the icon itself
 * would be disposed as soon as the pager scrolled that page away.
 */
suspend fun PointerInputScope.detectHomeDrag(controller: HomeController) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    if (!controller.acceptsPress(down.position)) return@awaitEachGesture
    val wasEditing = controller.vm.editing
    val slop = viewConfiguration.touchSlop
    val hold = if (wasEditing) EDIT_HOLD_MS else viewConfiguration.longPressTimeoutMillis

    val interrupted = withTimeoutOrNull(hold) {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id }
            val gone = change == null || !change.pressed || event.changes.size > 1 ||
                (change.position - down.position).getDistance() > slop
            if (gone) return@withTimeoutOrNull true
        }
        @Suppress("UNREACHABLE_CODE") false
    }
    if (interrupted != null) return@awaitEachGesture

    controller.lift(down.position)
    val tracker = VelocityTracker()
    while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val change = event.changes.firstOrNull { it.id == down.id }
        // Consuming here keeps the pager, clickables and hosted widgets out of the drag.
        event.changes.forEach { it.consume() }
        if (change == null || !change.pressed) break
        tracker.addPosition(change.uptimeMillis, change.position)
        controller.dragTo(change.position, slop)
    }
    controller.drop(tracker.calculateVelocity(), wasEditing)
}

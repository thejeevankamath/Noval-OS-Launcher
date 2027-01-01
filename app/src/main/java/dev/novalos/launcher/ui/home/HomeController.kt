package dev.novalos.launcher.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.unit.Velocity
import dev.novalos.launcher.LauncherViewModel
import dev.novalos.launcher.model.AppItem
import dev.novalos.launcher.model.DropTarget
import dev.novalos.launcher.model.FolderItem
import dev.novalos.launcher.model.HomeItem
import dev.novalos.launcher.model.HomeLayout
import dev.novalos.launcher.model.LayoutEngine
import dev.novalos.launcher.model.Span
import dev.novalos.launcher.model.WidgetItem
import dev.novalos.launcher.ui.common.Motion
import dev.novalos.launcher.ui.search.SearchGesture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One icon or widget in flight, from lift to landing. */
@Stable
class DragSession(val item: HomeItem, val span: Span, slot: Rect, private val finger: Offset, layout: HomeLayout, val snapshot: ImageBitmap?) {
    val size: Size = slot.size
    private val grab = slot.center - finger
    var center by mutableStateOf(slot.center)
    /** 1 while held, springs to 0 as it lands. */
    var lift by mutableFloatStateOf(0f)
    /** 1 normally; shrinks when landing inside a folder. */
    var landingScale by mutableFloatStateOf(1f)
    /** Always the layout a drop would produce right now, before any merge. */
    var preview by mutableStateOf(layout)
    var mergeTarget by mutableStateOf<Long?>(null)
    var landing by mutableStateOf(false)
    var moved = false
    val base = layout

    fun follow(position: Offset, slop: Float) {
        center = position + grab
        if ((position - finger).getDistance() > slop) moved = true
    }
}

/** Owns transient home screen interaction: dragging, folders, resizing and the launch transition. */
@Stable
class HomeController(
    val vm: LauncherViewModel,
    val pager: PagerState,
    val search: SearchGesture,
    private val scope: CoroutineScope,
    private val haptics: HapticFeedback,
    private val snapshot: (WidgetItem) -> ImageBitmap?,
) {
    lateinit var geometry: HomeGeometry

    var drag by mutableStateOf<DragSession?>(null)
        private set
    var resizePreview by mutableStateOf<HomeLayout?>(null)
        private set
    var pickerOpen by mutableStateOf(false)
    var menuApp by mutableStateOf<dev.novalos.launcher.data.AppInfo?>(null)

    var folderId by mutableStateOf<Long?>(null)
        private set
    /** Home slot the folder grows from; remembered so it can shrink back after a page change. */
    var folderOrigin by mutableStateOf(Rect.Zero)
        private set
    val folder = Animatable(0f)
    var folderPage by mutableStateOf(0)

    /** 0 at rest, 1 while an app is opening over the home screen. */
    val recede = Animatable(0f)

    private var dwell: Job? = null
    private var candidate: DropTarget? = null
    private var edge: Job? = null
    private var landing: Job? = null

    /** What to draw: the live preview during an interaction, the saved layout otherwise. */
    val shown: HomeLayout? get() = drag?.preview ?: resizePreview ?: vm.layout
    val homePages: Int get() = shown?.pages?.size ?: 1
    val onAppList: Boolean get() = !vm.editing && pager.currentPage >= homePages

    // region Launch transition

    fun onLaunch() { scope.launch { recede.animateTo(1f, Motion.launch()) } }
    fun onReturn() { scope.launch { recede.animateTo(0f, Motion.home()) } }

    // endregion
    // region Folders

    fun openFolder(id: Long) {
        folderOrigin = iconRectOf(id) ?: return
        folderId = id
        folderPage = 0
        scope.launch { folder.animateTo(1f, Motion.overlay()) }
    }

    fun closeFolder() {
        if (folderId == null) return
        iconRectOf(folderId!!)?.let { folderOrigin = it }
        scope.launch {
            folder.animateTo(0f, Motion.overlay())
            // Only reached when nobody reopened it mid-flight; an interruption cancels this coroutine.
            folderId = null
        }
    }

    // endregion
    // region Hit testing

    private fun slotOf(id: Long, layout: HomeLayout? = shown, page: Int = pager.currentPage): Rect? {
        layout ?: return null
        layout.pages.getOrNull(page)?.firstOrNull { it.item.id == id }?.let { return geometry.cellRect(it.cell, it.span) }
        val dockIndex = layout.dock.indexOfFirst { it.id == id }
        if (dockIndex >= 0) return geometry.dockSlot(dockIndex, layout.dock.size)
        val open = openFolder(layout) ?: return null
        val index = open.apps.indexOfFirst { it.id == id }
        return if (index >= 0) geometry.folderSlot(index % FOLDER_PAGE) else null
    }

    private fun iconRectOf(id: Long): Rect? = slotOf(id)?.let { geometry.iconIn(it, labelled = it.top < geometry.dock.top) }

    fun openFolder(layout: HomeLayout?): FolderItem? =
        folderId?.let { id -> layout?.let { LayoutEngine.findItem(it, id) } as? FolderItem }

    private val folderActive get() = folderId != null && folder.targetValue == 1f

    private fun itemAt(point: Offset): HomeItem? {
        val layout = shown ?: return null
        if (folderActive) {
            if (!geometry.folder.contains(point)) return null
            return openFolder(layout)?.apps?.getOrNull(folderPage * FOLDER_PAGE + geometry.folderIndexAt(point))
        }
        if (geometry.dock.contains(point)) {
            return layout.dock.withIndex().firstOrNull { (i, _) -> geometry.dockSlot(i, layout.dock.size).contains(point) }?.value
        }
        if (!geometry.grid.contains(point)) return null
        val cell = geometry.cellAt(point)
        return layout.pages.getOrNull(pager.currentPage)?.firstOrNull { it.covers(cell.col, cell.row) }?.item
    }

    /** False when the press belongs to something else: an overlay, the App List or a resize handle. */
    fun acceptsPress(point: Offset): Boolean {
        if (vm.layout == null || search.progress > 0f || pickerOpen || menuApp != null) return false
        if (onAppList || pager.isScrollInProgress) return false
        if (folderActive) return geometry.folder.contains(point)
        if (vm.editing) {
            val item = itemAt(point)
            if (item is WidgetItem) {
                val corner = slotOf(item.id)!!.bottomRight
                if ((point - corner).getDistance() < HANDLE_REACH * geometry.density) return false
            }
            if (item != null && vm.editing) {
                // The remove badge sits on the icon's top-left corner.
                val art = if (item is WidgetItem) slotOf(item.id)!! else iconRectOf(item.id)!!
                if ((point - art.topLeft).getDistance() < BADGE_REACH * geometry.density) return false
            }
        }
        return geometry.grid.contains(point) || geometry.dock.contains(point)
    }

    // endregion
    // region Dragging

    /** Long press recognised. Lifts whatever is under the finger and enters edit mode. */
    fun lift(point: Offset) {
        finishLanding()
        val layout = vm.layout ?: return
        val item = itemAt(point)
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        vm.startEditing()
        item ?: return
        val slot = slotOf(item.id) ?: return
        // A spare page to drag onto; normalize() drops it again if it stays empty.
        val roomy = if (layout.pages.last().isEmpty()) layout else layout.copy(pages = layout.pages + listOf(emptyList()))
        val session = DragSession(item, LayoutEngine.spanOf(layout, item.id), slot, point, roomy, (item as? WidgetItem)?.let(snapshot))
        drag = session
        scope.launch { Animatable(0f).animateTo(1f, Motion.snappy()) { if (!session.landing) session.lift = value } }
    }

    fun dragTo(point: Offset, slop: Float) {
        val session = drag ?: return
        session.follow(point, slop)
        if (!session.moved) return
        if (folderActive && !geometry.folder.inflate(20 * geometry.density).contains(session.center)) closeFolder()
        consider(targetAt(session))
        turnPagesAt(point)
    }

    private fun targetAt(session: DragSession): DropTarget? {
        val center = session.center
        val layout = session.preview
        if (folderActive) {
            val open = openFolder(layout) ?: return null
            val index = folderPage * FOLDER_PAGE + geometry.folderIndexAt(center)
            return DropTarget.InFolder(open.id, index.coerceAtMost(open.apps.size - 1))
        }
        if (center.y > geometry.dock.top - geometry.icon * 0.3f) {
            val isIn = layout.dock.any { it.id == session.item.id }
            val count = layout.dock.size + if (isIn) 0 else 1
            val index = geometry.dockIndexAt(center.x, count)
            val occupant = layout.dock.getOrNull(index)
            if (occupant != null && occupant is FolderItem && occupant.id != session.item.id && session.item is AppItem) {
                return DropTarget.IntoItem(occupant.id)
            }
            return DropTarget.OnDock(index)
        }
        if (pager.isScrollInProgress) return null
        val page = pager.currentPage
        if (session.item is WidgetItem || session.span != Span()) {
            // Anchor by the top-left cell so the widget lands where its outline is.
            val anchor = center - Offset(session.size.width, session.size.height) / 2f +
                Offset(geometry.cellWidth, geometry.cellHeight) / 2f
            return DropTarget.OnPage(page, geometry.cellAt(anchor))
        }
        val cell = geometry.cellAt(center)
        val occupant = layout.pages.getOrNull(page)?.firstOrNull { it.covers(cell.col, cell.row) }?.item
        if (occupant != null && occupant.id != session.item.id && occupant !is WidgetItem && session.item is AppItem) {
            val art = geometry.iconIn(geometry.cellRect(cell))
            if ((center - art.center).getDistance() < geometry.icon * 0.38f) return DropTarget.IntoItem(occupant.id)
        }
        return DropTarget.OnPage(page, cell)
    }

    /** Waits for the finger to rest before rearranging, so icons don't scatter as it passes over. */
    private fun consider(target: DropTarget?) {
        if (target == candidate) return
        candidate = target
        dwell?.cancel()
        target ?: return
        dwell = scope.launch {
            delay(if (target is DropTarget.IntoItem) 260 else 130)
            apply(target)
        }
    }

    private fun apply(target: DropTarget) {
        val session = drag ?: return
        if (target is DropTarget.IntoItem) {
            if (session.mergeTarget != target.itemId) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            session.mergeTarget = target.itemId
            return
        }
        session.mergeTarget = null
        val next = LayoutEngine.move(session.base, session.item.id, target) ?: return
        if (next != session.preview) {
            session.preview = next
            haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    }

    private fun turnPagesAt(point: Offset) {
        val margin = EDGE * geometry.density
        val step = when {
            folderActive -> 0
            point.x < margin -> -1
            point.x > geometry.size.width - margin -> 1
            else -> 0
        }
        if (step == 0) {
            edge?.cancel()
            edge = null
        } else if (edge?.isActive != true) {
            edge = scope.launch {
                while (true) {
                    delay(420)
                    val next = pager.currentPage + step
                    if (next !in 0 until homePages) return@launch
                    pager.animateScrollToPage(next, animationSpec = Motion.overlay())
                    drag?.let { consider(targetAt(it)) }
                }
            }
        }
    }

    fun drop(velocity: Velocity, wasEditing: Boolean) {
        val session = drag ?: return
        edge?.cancel(); edge = null
        dwell?.cancel()
        // Dropping before the dwell elapsed still lands where the finger is.
        if (session.moved) candidate?.let(::apply)
        candidate = null
        val merged = session.mergeTarget
        val result = merged?.let { LayoutEngine.move(session.preview, session.item.id, DropTarget.IntoItem(it)) } ?: session.preview
        if (!session.moved && wasEditing && openFolder(vm.layout) == null) vm.toggleSelected(session.item.id)

        val page = pager.currentPage
        val destination = when {
            merged != null -> iconRectOf(merged)?.center
            else -> slotOf(session.item.id, result, page)?.center
        } ?: session.center
        session.landing = true
        if (session.moved) vm.commit(result)
        landing = scope.launch {
            launch { Animatable(session.lift).animateTo(0f, Motion.drop()) { session.lift = value } }
            if (merged != null) launch { Animatable(1f).animateTo(0.25f, Motion.drop()) { session.landingScale = value } }
            Animatable(session.center, Offset.VectorConverter)
                .animateTo(destination, Motion.drop(), Offset(velocity.x, velocity.y)) { session.center = value }
            finishLanding()
        }
        // Removing an emptied page shifts indices; stay on the page that holds the item.
        val holder = vm.layout?.pages?.indexOfFirst { p -> p.any { it.item.id == session.item.id } } ?: -1
        if (session.moved && holder >= 0 && holder != page) scope.launch { pager.scrollToPage(holder) }
        haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
    }

    /** A new touch may arrive while the last icon is still landing; let it go at once. */
    private fun finishLanding() {
        landing?.cancel()
        landing = null
        drag = null
    }

    // endregion
    // region Widget resizing

    fun resizeTo(id: Long, span: Span) {
        val base = vm.layout ?: return
        val next = LayoutEngine.resize(base, id, span) ?: return
        if (next != (resizePreview ?: base)) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        resizePreview = next
    }

    fun endResize() {
        resizePreview?.let(vm::commit)
        resizePreview = null
    }

    // endregion

    fun showPage(page: Int) { scope.launch { pager.animateScrollToPage(page, animationSpec = Motion.overlay()) } }

    /** Home button: unwind every overlay and return to the first page. */
    fun goHome() {
        search.close()
        closeFolder()
        pickerOpen = false
        menuApp = null
        if (vm.editing) vm.stopEditing() else scope.launch { pager.animateScrollToPage(0, animationSpec = Motion.overlay()) }
    }

    companion object {
        const val HANDLE_REACH = 30f
        const val BADGE_REACH = 20f
        private const val EDGE = 26f
    }
}

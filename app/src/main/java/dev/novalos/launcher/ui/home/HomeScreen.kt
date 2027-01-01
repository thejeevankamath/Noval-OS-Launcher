package dev.novalos.launcher.ui.home

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.novalos.launcher.LauncherViewModel
import dev.novalos.launcher.model.HomeItem
import dev.novalos.launcher.model.WidgetItem
import dev.novalos.launcher.ui.common.Corners
import dev.novalos.launcher.ui.common.Glyph
import dev.novalos.launcher.ui.common.GlyphIcon
import dev.novalos.launcher.ui.common.Label
import dev.novalos.launcher.ui.common.LocalPalette
import dev.novalos.launcher.ui.common.Motion
import dev.novalos.launcher.ui.common.glass
import dev.novalos.launcher.ui.folder.FolderOverlay
import dev.novalos.launcher.ui.applist.AppList
import dev.novalos.launcher.ui.applist.AppMenu
import dev.novalos.launcher.ui.search.SearchGesture
import dev.novalos.launcher.ui.search.SearchOverlay
import dev.novalos.launcher.widget.WidgetChoice
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    vm: LauncherViewModel,
    onController: (HomeController) -> Unit,
    onPickWidget: (WidgetChoice, page: Int) -> Unit,
    onWallpaperBlur: (Int) -> Unit,
    onOpenSettings: () -> Unit,
    widgetSnapshot: (WidgetItem) -> ImageBitmap?,
) {
    val layout = vm.layout ?: return
    val settings by vm.settings.collectAsStateWithLifecycle()
    val userPresent = vm.userPresent.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    // The pager needs a page count before the controller that knows about drag previews exists.
    val holder = remember { arrayOfNulls<HomeController>(1) }
    val pager = rememberPagerState { (holder[0]?.homePages ?: layout.pages.size) + if (vm.editing) 0 else 1 }
    val controller = remember {
        val search = SearchGesture(scope, with(density) { 240.dp.toPx() }) { userPresent.value && !vm.editing }
        HomeController(vm, pager, search, scope, haptics, widgetSnapshot).also { holder[0] = it; onController(it) }
    }
    val search = controller.search

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Insets that ignore visibility keep the grid still while system bars animate.
        val top = WindowInsets.statusBarsIgnoringVisibility.getTop(density)
        val bottom = WindowInsets.navigationBarsIgnoringVisibility.getBottom(density)
        val geometry = remember(constraints, top, bottom, density, settings.showLabels) {
            HomeGeometry(
                Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()),
                top.toFloat(), bottom.toFloat(), density.density, settings.showLabels,
            )
        }
        controller.geometry = geometry

        val picker by animateFloatAsState(if (controller.pickerOpen) 1f else 0f, Motion.overlay(), label = "picker")
        val listFraction = { (pager.currentPage + pager.currentPageOffsetFraction - (controller.homePages - 1)).coerceIn(0f, 1f) }
        val cover = { maxOf(search.progress, controller.folder.value.coerceIn(0f, 1f), picker.coerceIn(0f, 1f)) }

        WallpaperBlur(settings.reduceGlass, onWallpaperBlur) { maxOf(cover(), if (vm.editing) 0f else listFraction()) }
        BackHandling(controller)

        Box(Modifier.fillMaxSize().pointerInput(controller) { detectHomeDrag(controller) }) {
            Scrim { maxOf(cover() * 0.35f, listFraction() * 0.25f) }

            val wobble = rememberWobble(vm.editing)
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer {
                        val covered = cover()
                        val scale = (1f - 0.06f * covered) * (1f - (1f - Motion.LAUNCH_SCALE) * controller.recede.value)
                        scaleX = scale
                        scaleY = scale
                        // Overlays stay readable on contrast alone, so they don't depend on blur being available.
                        val behind = maxOf(controller.folder.value, picker).coerceIn(0f, 1f)
                        alpha = ((1f - search.progress) * (1f - (if (settings.reduceGlass) 1f else 0.85f) * behind) * (1f - 0.6f * controller.recede.value)).coerceIn(0f, 1f)
                        // Whole-pixel steps let the renderer reuse the effect between frames.
                        val radius = if (settings.reduceGlass) 0 else (covered * 18.dp.toPx()).roundToInt()
                        renderEffect = if (radius > 0) BlurEffect(radius.toFloat(), radius.toFloat(), TileMode.Clamp) else null
                    }
                    .pullToSearch(search, enabled = !vm.editing),
            ) {
                Pages(controller, wobble)
                Dock(controller, wobble, listFraction)
                SearchPill(controller, userPresent, listFraction)
            }

            FolderOverlay(controller, wobble)
            EditBar(controller, onOpenSettings)
            DragOverlay(controller)
            SearchOverlay(vm, search)
            WidgetPicker(controller, { picker }) { choice ->
                controller.pickerOpen = false
                onPickWidget(choice, pager.currentPage)
            }
            AppMenu(controller)
        }
    }

    LaunchedEffect(Unit) { vm.homePressed.collect { controller.goHome() } }
    LaunchedEffect(Unit) { snapshotFlow { userPresent.value }.collect { if (!it) search.close() } }
}

/** Downward drags on the home pages and the App List's fixed areas pull in Universal Search. */
@Composable
private fun Modifier.pullToSearch(search: SearchGesture, enabled: Boolean): Modifier = draggable(
    rememberDraggableState { search.dragBy(it) },
    Orientation.Vertical,
    enabled = enabled,
    onDragStopped = { search.release(it) },
)

@Composable
private fun BackHandling(controller: HomeController) {
    val vm = controller.vm
    // Home is the root of the system: back never leaves it.
    BackHandler {
        when {
            vm.selection.isNotEmpty() -> vm.clearSelection()
            vm.editing -> vm.stopEditing()
            else -> controller.goHome()
        }
    }
    BackHandler(controller.pickerOpen) { controller.pickerOpen = false }
    BackHandler(controller.folderId != null) { controller.closeFolder() }
    PredictiveBackHandler(controller.search.isOpen) { events ->
        val search = controller.search
        try {
            events.collect { search.animation.snapTo(1f - 0.4f * it.progress) }
            search.close()
        } catch (e: CancellationException) {
            search.settle(open = true)
            throw e
        }
    }
    BackHandler(controller.menuApp != null) { controller.menuApp = null }
}

@Composable
private fun Scrim(alpha: () -> Float) {
    Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha() }.background(Color.Black))
}

/**
 * Each change relayouts the window, so wallpaper blur moves in a few coarse steps while the
 * per-frame scrim and content blur hide the seams.
 */
@Composable
private fun WallpaperBlur(reduceGlass: Boolean, onChange: (Int) -> Unit, amount: () -> Float) {
    val max = with(LocalDensity.current) { 28.dp.roundToPx() }
    LaunchedEffect(reduceGlass) {
        if (reduceGlass) onChange(0)
        else snapshotFlow { (amount() * 3).roundToInt() }.distinctUntilChanged().collect { onChange(max * it / 3) }
    }
}

/** One shared clock for every icon; -1 means still. It doesn't run at all outside edit mode. */
@Composable
private fun rememberWobble(active: Boolean): State<Float> {
    if (!active) return remember { mutableFloatStateOf(-1f) }
    return rememberInfiniteTransition(label = "wobble")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(260, easing = LinearEasing), RepeatMode.Restart), label = "wobble")
}

@Composable
private fun Pages(controller: HomeController, wobble: State<Float>) {
    val pager = controller.pager
    HorizontalPager(
        pager,
        Modifier.fillMaxSize().testTag("pager"),
        beyondViewportPageCount = 1,
        flingBehavior = PagerDefaults.flingBehavior(pager, snapAnimationSpec = Motion.overlay()),
        key = { if (it < controller.homePages) it else "app-list" },
    ) { index ->
        if (index >= controller.homePages) {
            AppList(controller)
        } else {
            HomePage(controller, index, wobble)
        }
    }
}

@Composable
private fun HomePage(controller: HomeController, index: Int, wobble: State<Float>) {
    val vm = controller.vm
    val page = controller.shown?.pages?.getOrNull(index).orEmpty()
    Box(
        Modifier.fillMaxSize().then(
            if (vm.editing) Modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Done") { vm.stopEditing() }
            else Modifier,
        ),
    ) {
        page.forEach { placed ->
            key(placed.item.id) {
                val item = placed.item
                val rect = controller.geometry.cellRect(placed.cell, placed.span)
                // Large surfaces need far less rotation to read as the same wobble.
                GridSlot(controller, item.id, rect, wobble, if (item is WidgetItem) 0.35f else 1.5f) {
                    if (item is WidgetItem) WidgetView(controller, placed, item)
                    else HomeItemView(controller, item, controller.geometry.showLabels, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun Dock(controller: HomeController, wobble: State<Float>, listFraction: () -> Float) {
    val geometry = controller.geometry
    val dock: List<HomeItem> = controller.shown?.dock.orEmpty()
    Box(Modifier.fillMaxSize().graphicsLayer { translationX = -size.width * listFraction() }) {
        Slot(geometry.dock) { Box(Modifier.fillMaxSize().glass(Corners.panel).testTag("dock")) }
        dock.forEachIndexed { index, item ->
            key(item.id) {
                GridSlot(controller, item.id, geometry.dockSlot(index, dock.size), wobble) {
                    HomeItemView(controller, item, showLabel = false)
                }
            }
        }
    }
}

@Composable
private fun Slot(rect: Rect, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    Box(
        Modifier.offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
            .requiredSize(with(density) { rect.width.toDp() }, with(density) { rect.height.toDp() }),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/**
 * The Search pill, which turns into page dots while pages move. It exists only once the user has
 * got past the lock screen (ACTION_USER_PRESENT); before that just the dots are shown.
 */
@Composable
private fun SearchPill(controller: HomeController, userPresent: State<Boolean>, listFraction: () -> Float) {
    val geometry = controller.geometry
    val pager = controller.pager
    val moving by remember(pager) { derivedStateOf { pager.isScrollInProgress } }
    val showSearch = userPresent.value && !controller.vm.editing && !moving
    val pages = controller.homePages
    Box(
        Modifier.fillMaxWidth().height(36.dp)
            .offset { IntOffset(0, (geometry.pillY - 18.dp.toPx()).roundToInt()) }
            .graphicsLayer { translationX = -size.width * listFraction() },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedVisibility(!showSearch && controller.vm.selection.isEmpty(), enter = fadeIn(Motion.overlay()), exit = fadeOut(Motion.overlay())) {
            PageDots(pager, pages)
        }
        AnimatedVisibility(
            showSearch,
            enter = fadeIn(Motion.overlay()) + scaleIn(Motion.snappy(), 0.7f),
            exit = fadeOut(Motion.overlay()) + scaleOut(Motion.overlay(), 0.7f),
        ) {
            Row(
                Modifier.height(32.dp).glass(CircleShape)
                    .clickable(onClickLabel = "Open Universal Search") { controller.search.open() }
                    .testTag("search-pill")
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val ink = if (LocalPalette.current.reduceGlass) LocalPalette.current.content else Color.White
                GlyphIcon(Glyph.Search, ink, size = 12.dp)
                Label("Search", color = ink, size = 13.sp, weight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun PageDots(pager: PagerState, count: Int) {
    Row(Modifier.height(32.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        repeat(count) { index ->
            Box(
                Modifier.size(7.dp).graphicsLayer {
                    val distance = abs(pager.currentPage + pager.currentPageOffsetFraction - index).coerceAtMost(1f)
                    alpha = 1f - 0.6f * distance
                }.background(Color.White, CircleShape),
            )
        }
    }
}

@Composable
private fun EditBar(controller: HomeController, onOpenSettings: () -> Unit) {
    val vm = controller.vm
    val geometry = controller.geometry
    val density = LocalDensity.current
    val count = vm.selection.size
    Box(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        AnimatedVisibility(
            vm.editing && controller.drag?.moved != true && !controller.pickerOpen,
            Modifier.padding(top = with(density) { geometry.topInset.toDp() }),
            enter = slideInVertically(Motion.overlay()) { -it * 2 } + fadeIn(Motion.overlay()),
            exit = slideOutVertically(Motion.overlay()) { -it * 2 } + fadeOut(Motion.overlay()),
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Pill("Widgets", Glyph.Plus) { controller.pickerOpen = true }
                Pill("Settings", onClick = onOpenSettings)
                Box(Modifier.weight(1f))
                if (vm.undo != null) Pill("Undo") { vm.undoRemove() }
                Pill("Done", strong = true) { vm.stopEditing() }
            }
        }
        // Batch actions replace the search pill, right above the dock and within thumb reach.
        AnimatedVisibility(
            vm.editing && count > 0 && controller.drag == null,
            Modifier.align(Alignment.TopCenter).offset { IntOffset(0, (geometry.pillY - 19.dp.toPx()).roundToInt()) },
            enter = scaleIn(Motion.snappy(), 0.8f) + fadeIn(Motion.overlay()),
            exit = scaleOut(Motion.overlay(), 0.8f) + fadeOut(Motion.overlay()),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Remove $count", fill = LocalPalette.current.danger, strong = true) { vm.removeFromHome(vm.selection) }
                if (vm.canGroup()) Pill("Folder") { vm.groupSelection() }
                Pill("Select Page") {
                    vm.layout?.pages?.getOrNull(controller.pager.currentPage)?.let { page -> vm.select(page.map { it.item.id }) }
                }
            }
        }
    }
}

@Composable
private fun Pill(text: String, glyph: Glyph? = null, strong: Boolean = false, fill: Color? = null, onClick: () -> Unit) {
    Row(
        Modifier.height(38.dp).then(if (fill != null) Modifier.clip(CircleShape).background(fill) else Modifier.glass(CircleShape)).clickable(onClick = onClick).padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Glass over wallpaper always carries white text; solid light surfaces need dark text.
        val ink = if (fill == null && LocalPalette.current.reduceGlass) LocalPalette.current.content else Color.White
        glyph?.let { GlyphIcon(it, ink, size = 12.dp) }
        Label(text, color = ink, size = 14.sp, weight = if (strong) FontWeight.SemiBold else FontWeight.Medium)
    }
}

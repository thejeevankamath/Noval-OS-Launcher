package dev.novalos.launcher.ui.home

import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.novalos.launcher.LauncherViewModel
import dev.novalos.launcher.model.AppItem
import dev.novalos.launcher.model.FolderItem
import dev.novalos.launcher.model.HomeItem
import dev.novalos.launcher.model.Placed
import dev.novalos.launcher.model.Span
import dev.novalos.launcher.model.WidgetItem
import dev.novalos.launcher.ui.common.Corners
import dev.novalos.launcher.ui.common.Glyph
import dev.novalos.launcher.ui.common.GlyphIcon
import dev.novalos.launcher.ui.common.IconArt
import dev.novalos.launcher.ui.common.Label
import dev.novalos.launcher.ui.common.LocalIcons
import dev.novalos.launcher.ui.common.LocalPalette
import dev.novalos.launcher.ui.common.Motion
import dev.novalos.launcher.ui.common.SquircleShape
import dev.novalos.launcher.ui.common.WallpaperShadow
import dev.novalos.launcher.ui.common.glass
import dev.novalos.launcher.ui.common.rim
import dev.novalos.launcher.ui.common.windowRect
import dev.novalos.launcher.widget.WidgetSurface
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Places a slot at [rect] and springs to new positions when the layout changes. Position, wobble
 * and lift are all read inside graphicsLayer, so a page of moving icons costs no recomposition.
 */
@Composable
fun GridSlot(
    controller: HomeController,
    id: Long,
    rect: Rect,
    wobble: State<Float>,
    wobbleDegrees: Float = 1.5f,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val position = remember { Animatable(rect.topLeft, Offset.VectorConverter) }
    LaunchedEffect(rect.topLeft) { position.animateTo(rect.topLeft, Motion.reflow()) }
    val merging = controller.drag?.mergeTarget == id
    val scale by animateFloatAsState(if (merging) 1.16f else 1f, Motion.snappy(), label = "merge")
    val phase = remember(id) { (id * 0.37f % 1f) * 2f * PI.toFloat() }
    Box(
        Modifier
            .requiredSize(with(density) { rect.width.toDp() }, with(density) { rect.height.toDp() })
            .graphicsLayer {
                translationX = position.value.x
                translationY = position.value.y
                // The overlay draws the item while it is in flight.
                alpha = if (controller.drag?.item?.id == id) 0f else 1f
                scaleX = scale
                scaleY = scale
                val t = wobble.value
                if (t >= 0f) rotationZ = sin(t * 2f * PI.toFloat() + phase) * wobbleDegrees
            },
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
fun HomeItemView(controller: HomeController, item: HomeItem, showLabel: Boolean, modifier: Modifier = Modifier) {
    val vm = controller.vm
    val icons = LocalIcons.current
    val iconDp = with(LocalDensity.current) { controller.geometry.icon.toDp() }
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val placed = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val label = when (item) {
        is AppItem -> vm.apps[item.app]?.label.orEmpty()
        is FolderItem -> item.title
        is WidgetItem -> return
    }
    val chosen = item.id in vm.selection
    Column(
        modifier
            .testTag("item-${item.id}")
            .semantics(mergeDescendants = true) {
                contentDescription = label
                if (vm.editing) selected = chosen
                onLongClick("Edit Home Screen") { vm.startEditing(); true }
            }
            .clickable(press, indication = null) {
                when {
                    vm.editing && item is AppItem -> vm.toggleSelected(item.id)
                    item is FolderItem -> controller.openFolder(item.id)
                    item is AppItem -> icons.launch(item.app, placed[0]?.windowRect())
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.onPlaced { placed[0] = it }) {
            when (item) {
                is AppItem -> IconArt(item.app, iconDp, pressed = pressed && !vm.editing)
                is FolderItem -> FolderIcon(item, iconDp)
            }
            if (vm.editing) EditBadge(chosen, Modifier.align(Alignment.TopStart).offset((-9).dp, (-9).dp)) {
                vm.removeFromHome(setOf(item.id))
            }
        }
        if (showLabel) {
            HomeLabel(label)
        }
    }
}

/** Minus removes one item; once the item is selected it turns into a tick for the batch actions. */
@Composable
fun EditBadge(selected: Boolean, modifier: Modifier = Modifier, onRemove: () -> Unit) {
    val palette = LocalPalette.current
    Box(
        modifier
            .size(26.dp)
            .clickable(remember { MutableInteractionSource() }, null, enabled = !selected, onClickLabel = "Remove from Home Screen", onClick = onRemove)
            .padding(2.dp)
            .background(if (selected) palette.accent else Color(0xFFD6D6DB), CircleShape)
            .semantics { contentDescription = if (selected) "Selected" else "Remove" },
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(if (selected) Glyph.Check else Glyph.Minus, if (selected) Color.White else Color.Black, size = 13.dp)
    }
}

@Composable
fun FolderIcon(folder: FolderItem, size: Dp, modifier: Modifier = Modifier) {
    Column(
        modifier.size(size).glass(SquircleShape).padding(size * 0.15f),
        verticalArrangement = Arrangement.spacedBy(size * 0.05f),
    ) {
        folder.apps.take(FOLDER_PAGE).chunked(FOLDER_COLS).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(size * 0.05f)) {
                row.forEach { app -> key(app.id) { IconArt(app.app, size * 0.2f) } }
            }
        }
    }
}

/** The widget's name, shown like an icon's: the app it belongs to. */
private fun widgetLabel(controller: HomeController, item: WidgetItem): String {
    val provider = controller.vm.container.widgets.infoFor(item.widgetId)?.provider ?: return "Widget"
    return controller.vm.apps.values.firstOrNull { it.key.packageName == provider.packageName }?.label ?: "Widget"
}

/** A card in the icons' own language: their corners, lit rim, grid lines and label. */
@Composable
private fun WidgetFrame(controller: HomeController, label: String, content: @Composable BoxScope.() -> Unit) {
    val geometry = controller.geometry
    with(LocalDensity.current) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.fillMaxSize().padding(
                    geometry.cardSide.toDp(), geometry.cardTop.toDp(), geometry.cardSide.toDp(), geometry.cardBottom.toDp(),
                ),
                content = content,
            )
            if (geometry.showLabels) HomeLabel(
                label,
                Modifier.align(Alignment.BottomCenter).height(geometry.cardBottom.toDp()).padding(horizontal = geometry.cardSide.toDp()),
            )
        }
    }
}

@Composable
private fun HomeLabel(text: String, modifier: Modifier = Modifier) = Label(
    text,
    modifier.padding(top = 4.dp),
    color = Color.White,
    size = 12.sp,
    shadow = WallpaperShadow,
    style = TextStyle(textAlign = TextAlign.Center),
)

@Composable
fun WidgetView(controller: HomeController, placed: Placed, item: WidgetItem) {
    val vm = controller.vm
    val widgets = vm.container.widgets
    val geometry = controller.geometry
    val label = remember(item.widgetId, vm.apps) { widgetLabel(controller, item) }
    // The provider can vanish when its app is uninstalled; leave something visible to remove.
    val view = remember(item.widgetId, vm.apps) { widgets.viewFor(item.widgetId) }
    WidgetFrame(controller, label) {
        if (view == null) {
            Box(Modifier.fillMaxSize().glass(Corners.widget), Alignment.Center) {
                Label("Widget unavailable", color = Color.White, size = 13.sp)
            }
        } else {
            val surface = view.surface
            Box(
                Modifier.fillMaxSize().testTag("card-${item.id}").then(
                    when (surface) {
                        WidgetSurface.None -> Modifier.glass(Corners.widget)
                        WidgetSurface.Full -> Modifier.clip(Corners.widget).rim(Corners.widget)
                        WidgetSurface.Inset -> Modifier.clip(Corners.widget)
                    },
                ),
            ) {
                AndroidView(
                    factory = { context ->
                        FrameLayout(context).apply {
                            widgets.viewFor(item.widgetId)?.let { addView(it, FrameLayout.LayoutParams(MATCH, MATCH)) }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                    onRelease = { it.removeAllViews() },
                )
            }
        }
        val card = geometry.cardIn(Rect(0f, 0f, geometry.cellWidth * placed.span.cols, geometry.cellHeight * placed.span.rows))
        LaunchedEffect(item.widgetId, card) {
            widgets.existingView(item.widgetId)?.let { widgets.updateSize(it, card.width / geometry.density, card.height / geometry.density) }
        }
        if (vm.editing) {
            // Covers the live widget so taps select it instead of pressing its buttons.
            Box(
                Modifier.fillMaxSize()
                    .testTag("item-${item.id}")
                    .semantics { contentDescription = "$label widget"; selected = item.id in vm.selection }
                    .clickable(remember { MutableInteractionSource() }, null) { vm.toggleSelected(item.id) },
            )
            ResizeFrame(controller, item, placed.span)
            EditBadge(item.id in vm.selection, Modifier.offset((-9).dp, (-9).dp)) { vm.removeFromHome(setOf(item.id)) }
        }
    }
}

/** The outline tracks the finger continuously while the widget itself snaps between grid spans. */
@Composable
private fun ResizeFrame(controller: HomeController, item: WidgetItem, span: Span) {
    val geometry = controller.geometry
    val (min, max) = remember(item.widgetId, geometry) { controller.vm.container.widgets.resizeRange(item.widgetId, geometry.cellDp) }
    if (min == max) return
    var pull by remember { mutableStateOf<Offset?>(null) }
    val currentSpan by rememberUpdatedState(span)
    var startSpan by remember { mutableStateOf(span) }
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize()) {
        pull?.let { p ->
            val dx = p.x + (startSpan.cols - span.cols) * geometry.cellWidth
            val dy = p.y + (startSpan.rows - span.rows) * geometry.cellHeight
            with(density) {
                Box(
                    Modifier.requiredSize(
                        (geometry.cellWidth * span.cols + dx).coerceAtLeast(geometry.cellWidth).minus(geometry.cardSide * 2).toDp(),
                        (geometry.cellHeight * span.rows + dy).coerceAtLeast(geometry.cellHeight).minus(geometry.cardTop + geometry.cardBottom).toDp(),
                    ).graphicsLayer {
                        // requiredSize centres overflow; shift back so the top-left corner stays put.
                        translationX = dx / 2
                        translationY = dy / 2
                    }.border(3.dp, Color.White.copy(alpha = 0.9f), Corners.widget),
                )
            }
        }
        Box(
            Modifier.align(Alignment.BottomEnd).offset(12.dp, 12.dp).size(40.dp)
                .testTag("resize-${item.id}")
                .semantics { contentDescription = "Resize widget" }
                .pointerInput(item.id, geometry) {
                    detectDragGestures(
                        onDragStart = { startSpan = currentSpan; pull = Offset.Zero },
                        onDragEnd = { pull = null; controller.endResize() },
                        onDragCancel = { pull = null; controller.endResize() },
                    ) { change, amount ->
                        change.consume()
                        val total = (pull ?: Offset.Zero) + amount
                        pull = total
                        controller.resizeTo(
                            item.id,
                            Span(
                                (startSpan.cols + total.x / geometry.cellWidth).roundToInt().coerceIn(min.cols, max.cols),
                                (startSpan.rows + total.y / geometry.cellHeight).roundToInt().coerceIn(min.rows, max.rows),
                            ),
                        )
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(18.dp).clip(CircleShape).background(Color.White).border(3.dp, LocalPalette.current.accent, CircleShape))
        }
    }
}

/** The item under the finger, and its flight to the slot it was dropped on. */
@Composable
fun DragOverlay(controller: HomeController) {
    val session = controller.drag ?: return
    val density = LocalDensity.current
    Box(
        Modifier
            .requiredSize(with(density) { session.size.width.toDp() }, with(density) { session.size.height.toDp() })
            .graphicsLayer {
                translationX = session.center.x - size.width / 2
                translationY = session.center.y - size.height / 2
                val scale = (1f + 0.12f * session.lift) * session.landingScale
                scaleX = scale
                scaleY = scale
                alpha = 1f - 0.12f * session.lift
            },
        contentAlignment = Alignment.Center,
    ) {
        if (session.item is WidgetItem) {
            WidgetFrame(controller, remember(session) { widgetLabel(controller, session.item) }) {
                Box(Modifier.fillMaxSize().glass(Corners.widget)) {
                    session.snapshot?.let { Image(it, null, Modifier.fillMaxSize()) }
                }
            }
        } else {
            HomeItemView(controller, session.item, controller.geometry.showLabels, Modifier.fillMaxWidth())
        }
    }
}

private const val MATCH = FrameLayout.LayoutParams.MATCH_PARENT

package dev.novalos.launcher.ui.applist

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.novalos.launcher.data.AppInfo
import dev.novalos.launcher.data.AppSection
import dev.novalos.launcher.ui.common.AppTile
import dev.novalos.launcher.ui.common.Corners
import dev.novalos.launcher.ui.common.Glyph
import dev.novalos.launcher.ui.common.GlyphIcon
import dev.novalos.launcher.ui.common.IconArt
import dev.novalos.launcher.ui.common.Label
import dev.novalos.launcher.ui.common.LocalIcons
import dev.novalos.launcher.ui.common.LocalPalette
import dev.novalos.launcher.ui.common.Motion
import dev.novalos.launcher.ui.common.glass
import dev.novalos.launcher.ui.common.windowRect
import dev.novalos.launcher.ui.home.HomeController
import kotlinx.coroutines.launch

/** Last page: every installed app, A to Z. */
@Composable
fun AppList(controller: HomeController) {
    val sections = controller.vm.appSections
    val geometry = controller.geometry
    val density = LocalDensity.current
    val list = rememberLazyListState()
    val side = with(density) { maxOf(18.dp, geometry.grid.left.toDp()) }
    Column(
        Modifier.fillMaxSize()
            .pointerInput(list) {
                awaitEachGesture {
                    // First in line for the touch, so this is known before any scrolling happens.
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    controller.search.armed = !list.canScrollBackward
                }
            }
            .nestedScroll(controller.search.nestedScroll)
            .padding(top = with(density) { geometry.topInset.toDp() } + 10.dp)
            .testTag("app-list"),
    ) {
        SearchField(Modifier.padding(horizontal = side)) { controller.search.open() }
        Box(Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp)) {
            LazyColumn(
                Modifier.fillMaxSize().testTag("app-list-rows"),
                state = list,
                contentPadding = PaddingValues(
                    start = side, end = side + 14.dp,
                    bottom = with(density) { geometry.bottomInset.toDp() } + 24.dp,
                ),
            ) {
                sections.forEach { section ->
                    item(key = "letter-${section.letter}", contentType = "letter") {
                        Label(
                            section.letter,
                            Modifier.padding(start = 4.dp, top = 14.dp, bottom = 4.dp).semantics { heading() },
                            color = Color.White.copy(alpha = 0.7f), size = 14.sp, weight = FontWeight.SemiBold,
                        )
                    }
                    items(section.apps, key = { it.key.toString() }, contentType = { "app" }) { app ->
                        AppRow(app) { controller.menuApp = app }
                    }
                }
            }
            LetterRail(
                sections, list,
                Modifier.align(Alignment.CenterEnd)
                    .padding(bottom = with(density) { geometry.bottomInset.toDp() } + 12.dp),
            )
        }
    }
}

@Composable
private fun SearchField(modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().height(44.dp).glass(CircleShape)
            .clickable(onClickLabel = "Open Universal Search", onClick = onClick)
            .testTag("app-list-search"),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        Alignment.CenterVertically,
    ) {
        val ink = if (LocalPalette.current.reduceGlass) LocalPalette.current.content else Color.White
        GlyphIcon(Glyph.Search, ink, size = 15.dp)
        Label("App List", color = ink, size = 16.sp)
    }
}

@Composable
private fun AppRow(app: AppInfo, onMenu: () -> Unit) {
    val icons = LocalIcons.current
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val placed = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(press, null, onClickLabel = "Open ${app.label}", onLongClick = onMenu) {
                icons.launch(app.key, placed[0]?.windowRect())
            }
            .padding(vertical = 7.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        IconArt(app.key, 46.dp, Modifier.onPlaced { placed[0] = it }, pressed)
        Label(app.label, Modifier.weight(1f), color = Color.White, size = 17.sp)
    }
}

/** Touch or slide along the letters to jump through the list. */
@Composable
private fun LetterRail(sections: List<AppSection>, list: LazyListState, modifier: Modifier) {
    if (sections.size < 2) return
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val current by rememberUpdatedState(sections)
    var active by remember { mutableIntStateOf(-1) }
    Column(
        modifier.width(28.dp)
            .pointerInput(list) {
                awaitEachGesture {
                    fun jump(y: Float) {
                        val index = (y / size.height * current.size).toInt().coerceIn(0, current.lastIndex)
                        if (index == active) return
                        active = index
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        // Each section is its letter plus its apps.
                        val row = current.take(index).sumOf { it.apps.size + 1 }
                        scope.launch { list.scrollToItem(row) }
                    }
                    val down = awaitFirstDown()
                    down.consume()
                    jump(down.position.y)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        // Consumed, so sliding here neither turns the page nor opens search.
                        change.consume()
                        if (!change.pressed) break
                        jump(change.position.y)
                    }
                    active = -1
                }
            }
            .testTag("letter-rail")
            // The list itself is the accessible way through.
            .clearAndSetSemantics { },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        sections.forEachIndexed { index, section ->
            Box(Modifier.weight(1f, fill = false).height(18.dp), Alignment.Center) {
                Label(
                    section.letter,
                    color = Color.White.copy(alpha = if (index == active) 1f else 0.75f),
                    size = 11.sp, weight = if (index == active) FontWeight.Bold else FontWeight.SemiBold,
                    style = TextStyle(textAlign = TextAlign.Center),
                )
            }
        }
    }
}

/** Long-press actions for an app in the App List. */
@Composable
fun AppMenu(controller: HomeController) {
    val app = controller.menuApp ?: return
    val vm = controller.vm
    val palette = LocalPalette.current
    val grow = remember(app) { Animatable(0.8f) }
    LaunchedEffect(app) { grow.animateTo(1f, Motion.snappy()) }
    fun act(block: () -> Unit) { controller.menuApp = null; block() }
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = ((grow.value - 0.8f) * 5f).coerceIn(0f, 1f) }
            .clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Dismiss") { controller.menuApp = null },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 0.45f }.background(Color.Black))
        Column(
            Modifier.widthIn(max = 280.dp).graphicsLayer { scaleX = grow.value; scaleY = grow.value }
                .background(palette.solid, Corners.card).padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppTile(app, 64.dp, Modifier.padding(12.dp))
            MenuRow("Add to Home Screen") { act { vm.addApp(app.key, 0) } }
            MenuRow("App Info") { act { vm.container.apps.showDetails(app.key) } }
            MenuRow("Uninstall", palette.danger) { act { vm.container.apps.requestUninstall(app.key) } }
        }
    }
}

@Composable
private fun MenuRow(text: String, color: Color = LocalPalette.current.content, onClick: () -> Unit) {
    Label(text, Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 22.dp, vertical = 14.dp), color = color)
}

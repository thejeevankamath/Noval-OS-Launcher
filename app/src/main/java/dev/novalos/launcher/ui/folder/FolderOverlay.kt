package dev.novalos.launcher.ui.folder

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import dev.novalos.launcher.ui.common.Corners
import dev.novalos.launcher.ui.common.Label
import dev.novalos.launcher.ui.common.glass
import dev.novalos.launcher.ui.home.FOLDER_PAGE
import dev.novalos.launcher.ui.home.GridSlot
import dev.novalos.launcher.ui.home.HomeController
import dev.novalos.launcher.ui.home.HomeItemView
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.drop

/** Grows out of the folder's icon and shrinks back into it, from wherever a spring is interrupted. */
@Composable
fun FolderOverlay(controller: HomeController, wobble: State<Float>) {
    val folder = controller.openFolder(controller.shown) ?: return
    val vm = controller.vm
    val geometry = controller.geometry
    val panel = geometry.folder
    val density = LocalDensity.current
    val pages = (folder.apps.size + FOLDER_PAGE - 1) / FOLDER_PAGE
    val pager = rememberPagerState(controller.folderPage) { pages.coerceAtLeast(1) }
    LaunchedEffect(pager) { snapshotFlow { pager.currentPage }.collect { controller.folderPage = it } }

    Box(
        Modifier.fillMaxSize()
            .clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close folder") { controller.closeFolder() }
            .graphicsLayer {
                val p = controller.folder.value
                val center = lerp(controller.folderOrigin.center, panel.center, p)
                val scale = lerp(controller.folderOrigin.width / panel.width, 1f, p).coerceAtLeast(0f)
                scaleX = scale
                scaleY = scale
                // Scaling is about the screen centre; correct so the panel's centre follows the path.
                translationX = center.x - size.width / 2 - (panel.center.x - size.width / 2) * scale
                translationY = center.y - size.height / 2 - (panel.center.y - size.height / 2) * scale
                alpha = (p * 4f).coerceIn(0f, 1f)
            },
    ) {
        Title(folder.title, editable = vm.editing, panel) { vm.renameFolder(folder.id, it) }
        Box(
            Modifier.offset { IntOffset(panel.left.roundToInt(), panel.top.roundToInt()) }
                .requiredSize(with(density) { panel.width.toDp() }, with(density) { panel.height.toDp() })
                .glass(Corners.folder)
                .testTag("folder")
                // Taps inside the panel must not fall through and close it.
                .clickable(remember { MutableInteractionSource() }, null) {},
        ) {
            HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
                Box(Modifier.fillMaxSize()) {
                    folder.apps.drop(page * FOLDER_PAGE).take(FOLDER_PAGE).forEachIndexed { index, app ->
                        key(app.id) {
                            val slot = geometry.folderSlot(index).translate(-panel.left, -panel.top)
                            GridSlot(controller, app.id, slot, wobble) {
                                HomeItemView(controller, app, geometry.showLabels, Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
        }
        if (pages > 1) Row(
            Modifier.fillMaxWidth().offset { IntOffset(0, (panel.bottom + 14.dp.toPx()).roundToInt()) },
            Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            repeat(pages) {
                Box(Modifier.size(7.dp).background(Color.White.copy(alpha = if (it == pager.currentPage) 1f else 0.4f), CircleShape))
            }
        }
    }
}

@Composable
private fun Title(title: String, editable: Boolean, panel: Rect, onRename: (String) -> Unit) {
    val modifier = Modifier.fillMaxWidth().padding(horizontal = 40.dp)
        .offset { IntOffset(0, (panel.top - 62.dp.toPx()).roundToInt()) }
    if (!editable) {
        Label(title, modifier, color = Color.White, size = 30.sp, weight = FontWeight.Medium, style = TextStyle(textAlign = TextAlign.Center))
        return
    }
    val state = rememberTextFieldState(title)
    LaunchedEffect(state) { snapshotFlow { state.text.toString() }.drop(1).collect { onRename(it.trim().ifEmpty { "Folder" }) } }
    BasicTextField(
        state,
        modifier.glass(Corners.field).padding(vertical = 6.dp),
        textStyle = TextStyle(Color.White, 26.sp, FontWeight.Medium, textAlign = TextAlign.Center),
        cursorBrush = SolidColor(Color.White),
        lineLimits = TextFieldLineLimits.SingleLine,
    )
}

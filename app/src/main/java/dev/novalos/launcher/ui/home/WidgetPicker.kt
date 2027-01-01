package dev.novalos.launcher.ui.home

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.novalos.launcher.ui.common.Corners
import dev.novalos.launcher.ui.common.Label
import dev.novalos.launcher.ui.common.LocalPalette
import dev.novalos.launcher.ui.common.glass
import dev.novalos.launcher.ui.common.rim
import dev.novalos.launcher.widget.WidgetChoice
import dev.novalos.launcher.widget.WidgetSurface
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

/** Bottom sheet listing every widget the installed apps offer, grouped by app. */
@Composable
fun WidgetPicker(controller: HomeController, progress: () -> Float, onPick: (WidgetChoice) -> Unit) {
    val p = progress()
    if (!controller.pickerOpen && p <= 0.001f) return
    val palette = LocalPalette.current
    val widgets = controller.vm.container.widgets
    val choices by produceState<List<WidgetChoice>?>(null) { 
        // Apps can publish new previews at any time; the cache only serves this visit.
        widgets.previews.clear()
        value = widgets.choices(controller.geometry.cellDp)
    }
    var host by remember { mutableStateOf<ViewGroup?>(null) }

    // Where preview layouts are briefly attached while their picture is taken; never visible.
    AndroidView({ FrameLayout(it).also { frame -> host = frame } }, Modifier.size(1.dp).graphicsLayer { alpha = 0f })
    Box(
        Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close") { controller.pickerOpen = false },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.fillMaxHeight(0.82f).widthIn(max = 640.dp).fillMaxWidth()
                .graphicsLayer { translationY = size.height * (1f - progress()) }
                .background(palette.solid, Corners.sheet)
                .clickable(remember { MutableInteractionSource() }, null) {}
                .testTag("widget-picker"),
        ) {
            Label("Widgets", Modifier.padding(start = 24.dp, top = 22.dp, bottom = 8.dp), size = 26.sp, weight = FontWeight.Bold)
            val list = choices
            if (list != null && list.isEmpty()) {
                Label("No installed app offers a widget.", Modifier.padding(24.dp), color = palette.secondary)
            }
            LazyColumn(
                contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, with(LocalDensity.current) { controller.geometry.bottomInset.toDp() } + 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(list.orEmpty(), key = { it.info.provider.flattenToString() }) { choice ->
                    Column(
                        Modifier.fillMaxWidth().background(palette.content.copy(alpha = 0.07f), Corners.panel)
                            .clickable(onClickLabel = "Add widget") { onPick(choice) }.padding(16.dp),
                        Arrangement.spacedBy(3.dp),
                        Alignment.CenterHorizontally,
                    ) {
                        PreviewArt(controller, choice, host, ready = { progress() > 0.98f }, Modifier.fillMaxWidth().height(PreviewHeight).padding(bottom = 9.dp))
                        Label(choice.label, weight = FontWeight.SemiBold, maxLines = 2, style = TextStyle(textAlign = TextAlign.Center))
                        Label("${choice.appLabel}  ·  ${choice.span.cols} × ${choice.span.rows}", color = palette.secondary, size = 13.sp)
                    }
                }
            }
        }
    }
}

private val PreviewHeight = 170.dp

@Composable
private fun PreviewArt(controller: HomeController, choice: WidgetChoice, host: ViewGroup?, ready: () -> Boolean, modifier: Modifier) {
    val previews = controller.vm.container.widgets.previews
    val geometry = controller.geometry
    val density = LocalDensity.current
    val card = geometry.cardIn(Rect(0f, 0f, geometry.cellWidth * choice.span.cols, geometry.cellHeight * choice.span.rows))
    BoxWithConstraints(modifier, Alignment.Center) {
        val box = IntSize(constraints.maxWidth, constraints.maxHeight)
        val preview by produceState(previews.cached(choice.info), choice.info.provider, choice.info.profile, host) {
            if (value != null || host == null) return@produceState
            // Building views takes main-thread time, so wait for the sheet to land, then do one per frame.
            snapshotFlow(ready).first { it }
            withFrameNanos { }
            value = previews.load(choice.info, IntSize(card.width.roundToInt(), card.height.roundToInt()), box, host)
        }
        val art = preview
        // Until it loads, and behind an icon stand-in, a card of the widget's own proportions.
        val scale = min(1f, min(box.width / card.width, box.height / card.height))
        val blank = with(density) { Modifier.size((card.width * scale).toDp(), (card.height * scale).toDp()) }
        when {
            art == null -> Box(blank.glass(Corners.row))
            art.isIcon -> Box(blank.glass(Corners.row).testTag("preview-icon"), Alignment.Center) {
                Image(art.image, null, Modifier.fillMaxSize(0.5f).sizeIn(maxWidth = 60.dp, maxHeight = 60.dp))
            }
            else -> {
                val size = with(density) { Modifier.size(art.image.width.toDp(), art.image.height.toDp()) }
                val surface = when (art.surface) {
                    WidgetSurface.None -> size.glass(Corners.row)
                    WidgetSurface.Full -> size.clip(Corners.row).rim(Corners.row)
                    WidgetSurface.Inset -> size.clip(Corners.row)
                }
                Image(art.image, null, surface.testTag("preview-art"))
            }
        }
    }
}

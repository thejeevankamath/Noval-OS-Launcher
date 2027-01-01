package dev.novalos.launcher.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.novalos.launcher.LauncherViewModel
import dev.novalos.launcher.search.SearchHit
import dev.novalos.launcher.search.SearchResults
import dev.novalos.launcher.ui.common.AppTile
import dev.novalos.launcher.ui.common.Corners
import dev.novalos.launcher.ui.common.Glyph
import dev.novalos.launcher.ui.common.GlyphIcon
import dev.novalos.launcher.ui.common.Label
import dev.novalos.launcher.ui.common.LocalIcons
import dev.novalos.launcher.ui.common.LocalPalette
import dev.novalos.launcher.ui.common.glass
import kotlinx.coroutines.flow.collectLatest

@Composable
fun SearchOverlay(vm: LauncherViewModel, search: SearchGesture) {
    val visible by remember { derivedStateOf { search.progress > 0f } }
    if (!visible) return

    val settings by vm.settings.collectAsStateWithLifecycle()
    val repository = vm.container.search
    val icons = LocalIcons.current
    val field = rememberTextFieldState()
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var results by remember { mutableStateOf(SearchResults()) }

    LaunchedEffect(settings.searchContacts, vm.apps) {
        // collectLatest drops stale queries, so results never arrive out of order.
        snapshotFlow { field.text.toString() }.collectLatest { results = repository.search(it, settings.searchContacts) }
    }
    LaunchedEffect(search.isOpen) { if (search.isOpen) focus.requestFocus() else focusManager.clearFocus() }

    val ink = if (LocalPalette.current.reduceGlass) LocalPalette.current.content else Color.White
    Column(
        Modifier.fillMaxSize()
            .graphicsLayer {
                // Follows the finger down from above, overshooting softly with the spring.
                alpha = (search.progress * 1.4f).coerceAtMost(1f)
                translationY = (search.animation.value - 1f) * 90.dp.toPx()
            }
            .clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close search") { search.close() }
            .draggable(rememberDraggableState { search.dragBy(it) }, Orientation.Vertical, onDragStopped = { search.release(it) })
            .statusBarsPadding().navigationBarsPadding().imePadding()
            .padding(horizontal = 16.dp)
            .testTag("search"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LazyColumn(
            Modifier.weight(1f).widthIn(max = 560.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (results.apps.isNotEmpty()) {
                item(key = "apps-title") { SectionTitle(if (results.query.isEmpty()) "Recently Added" else "Apps") }
                item(key = "apps") {
                    Column(
                        Modifier.fillMaxWidth().glass(Corners.panel).padding(vertical = 14.dp, horizontal = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        results.apps.chunked(4).forEach { row ->
                            Row {
                                row.forEach { AppTile(it, 56.dp, Modifier.weight(1f).testTag("result-app"), labelColor = ink) }
                                repeat(4 - row.size) { Box(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
            if (results.hits.isNotEmpty()) item(key = "hits-title") { SectionTitle("On This Device") }
            items(results.hits, key = { it.key }) { hit ->
                val detail = when (hit) {
                    is SearchHit.Shortcut -> hit.appLabel
                    is SearchHit.Contact -> "Contact"
                    is SearchHit.Setting -> "Settings"
                }
                ResultRow(hit.title, detail, ink) { repository.open(hit); search.close() }
            }
            if (results.query.isNotEmpty()) {
                item(key = "more") { SectionTitle("Continue Elsewhere") }
                item(key = "web") { ResultRow("Search the web for “${results.query}”", null, ink) { repository.searchWeb(results.query) } }
                item(key = "store") { ResultRow("Search the app store", null, ink) { repository.searchStore(results.query) } }
            }
        }
        Row(
            Modifier.padding(vertical = 10.dp).widthIn(max = 560.dp).fillMaxWidth().height(50.dp).glass(CircleShape).padding(horizontal = 16.dp),
            Arrangement.spacedBy(10.dp),
            Alignment.CenterVertically,
        ) {
            GlyphIcon(Glyph.Search, ink, size = 17.dp)
            BasicTextField(
                field,
                Modifier.weight(1f).focusRequester(focus).testTag("search-field"),
                textStyle = TextStyle(ink, 17.sp),
                cursorBrush = SolidColor(LocalPalette.current.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                lineLimits = TextFieldLineLimits.SingleLine,
                onKeyboardAction = {
                    // Return opens the top hit, or goes to the web when there is none.
                    val top = results.apps.firstOrNull()
                    when {
                        field.text.isBlank() -> Unit
                        top != null -> icons.launch(top.key, null)
                        else -> repository.searchWeb(field.text.toString())
                    }
                },
                decorator = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (field.text.isEmpty()) Label("Search", color = ink.copy(alpha = 0.6f), size = 17.sp)
                        inner()
                    }
                },
            )
            if (field.text.isNotEmpty()) {
                GlyphIcon(Glyph.Close, ink, Modifier.clickable(onClickLabel = "Clear") { field.clearText() }.padding(6.dp), size = 12.dp)
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Label(text, Modifier.padding(start = 10.dp, top = 8.dp), color = Color.White.copy(alpha = 0.85f), size = 14.sp, weight = FontWeight.SemiBold)
}

@Composable
private fun ResultRow(title: String, detail: String?, ink: Color, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().glass(Corners.row).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        Arrangement.spacedBy(10.dp),
        Alignment.CenterVertically,
    ) {
        Label(title, Modifier.weight(1f), color = ink)
        detail?.let { Label(it, color = ink.copy(alpha = 0.6f), size = 13.sp) }
    }
}

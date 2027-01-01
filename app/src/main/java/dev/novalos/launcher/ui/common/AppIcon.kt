package dev.novalos.launcher.ui.common

import android.graphics.Rect
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.novalos.launcher.data.AppInfo
import dev.novalos.launcher.data.IconRepository
import dev.novalos.launcher.data.AppRepository
import dev.novalos.launcher.model.AppKey

/** What an icon needs to draw and launch itself, supplied once at the root. */
class IconEnvironment(val icons: IconRepository, val apps: AppRepository, val launch: (AppKey, Rect?) -> Unit)

val LocalIcons = staticCompositionLocalOf<IconEnvironment> { error("IconEnvironment not provided") }

@Composable
fun rememberAppIcon(key: AppKey): ImageBitmap? {
    val env = LocalIcons.current
    val revision by env.apps.revision.collectAsStateWithLifecycle()
    val icon by produceState(env.icons.cached(key, revision), key, revision) {
        env.icons.load(key, revision)?.let { value = it }
    }
    return icon
}

private val PressTint = ColorFilter.tint(Color.Black.copy(alpha = 0.35f), BlendMode.SrcAtop)

@Composable
fun IconArt(key: AppKey, size: Dp, modifier: Modifier = Modifier, pressed: Boolean = false) {
    val bitmap = rememberAppIcon(key)
    if (bitmap == null) {
        Box(modifier.size(size).clip(SquircleShape).background(Color.Gray.copy(alpha = 0.35f)))
    } else {
        Image(bitmap, null, modifier.size(size), colorFilter = if (pressed) PressTint else null)
    }
}

/** Icon with label for folders' expanded grid and search. Tapping launches the app. */
@Composable
fun AppTile(
    app: AppInfo,
    size: Dp,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
    labelColor: Color = LocalPalette.current.content,
    onLongClick: (() -> Unit)? = null,
) {
    val env = LocalIcons.current
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val placed = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Column(
        modifier.combinedClickable(
            interactionSource = press,
            indication = null,
            onClickLabel = "Open ${app.label}",
            onLongClick = onLongClick,
            onClick = { env.launch(app.key, placed[0]?.windowRect()) },
        ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconArt(app.key, size, Modifier.onPlaced { placed[0] = it }, pressed)
        if (showLabel) {
            Spacer(Modifier.height(5.dp))
            Label(app.label, color = labelColor, size = 12.sp, style = TextStyle(textAlign = TextAlign.Center))
        }
    }
}

fun LayoutCoordinates.windowRect(): Rect? = takeIf { it.isAttached }?.boundsInWindow()?.let {
    Rect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt())
}

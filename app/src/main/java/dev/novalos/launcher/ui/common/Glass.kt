package dev.novalos.launcher.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class Palette(
    val dark: Boolean,
    /** User asked for Reduce Glass: no blur, near-opaque surfaces. */
    val reduceGlass: Boolean,
    val content: Color,
    val secondary: Color,
    val solid: Color,
    val accent: Color = Color(0xFF0A84FF),
    val danger: Color = Color(0xFFFF453A),
)

val LocalPalette = staticCompositionLocalOf { palette(dark = true, reduceGlass = false) }

fun palette(dark: Boolean, reduceGlass: Boolean) =
    if (dark) Palette(true, reduceGlass, Color.White, Color(0x99EBEBF5), Color(0xFF1C1C1E))
    else Palette(false, reduceGlass, Color.Black, Color(0x993C3C43), Color(0xFFF2F2F7))

@Composable
fun NovalTheme(reduceGlass: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPalette provides palette(isSystemInDarkTheme(), reduceGlass), content = content)
}

/** The lit edge shared by icons, widgets and glass: bright top left, faint middle, soft bottom right. */
object Rim {
    val width = 0.75.dp
    val stops = floatArrayOf(0f, 0.45f, 1f)
    val colors = intArrayOf(0x8CFFFFFF.toInt(), 0x14FFFFFF, 0x52FFFFFF)
    internal val brush = Brush.linearGradient(*Array(3) { stops[it] to Color(colors[it]) })
}

/** Draws [Rim] over the content, just inside [shape]. Expects to be clipped to the same shape. */
fun Modifier.rim(shape: Shape): Modifier = drawWithCache {
    val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
    // Clipping hides the outer half of the stroke.
    val stroke = Stroke(Rim.width.toPx() * 2)
    onDrawWithContent {
        drawContent()
        drawPath(path, Rim.brush, style = stroke)
    }
}

/**
 * Glass surface: a translucent tint and the shared rim over the (blurred) wallpaper. With Reduce
 * Glass the tint becomes near-opaque, and nothing behind it is ever blurred.
 */
@Composable
@ReadOnlyComposable
fun Modifier.glass(shape: Shape): Modifier {
    val p = LocalPalette.current
    if (p.reduceGlass) return clip(shape).background(p.solid.copy(alpha = 0.94f)).rim(shape)
    val base = if (p.dark) Color(0xFF2A2A30) else Color.White
    return clip(shape)
        .background(
            Brush.verticalGradient(
                listOf(base.copy(alpha = if (p.dark) 0.42f else 0.26f), base.copy(alpha = if (p.dark) 0.30f else 0.14f)),
            ),
        )
        .rim(shape)
}

val WallpaperShadow = Shadow(Color.Black.copy(alpha = 0.45f), blurRadius = 6f)

@Composable
fun Label(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = LocalPalette.current.content,
    size: TextUnit = 16.sp,
    weight: FontWeight = FontWeight.Normal,
    shadow: Shadow? = null,
    maxLines: Int = 1,
    style: TextStyle = TextStyle.Default,
) = BasicText(
    text,
    modifier,
    style.copy(color = color, fontSize = size, fontWeight = weight, shadow = shadow),
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
)

package dev.novalos.launcher.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class Glyph { Search, Minus, Check, Plus, Close }

/** The handful of icons the launcher needs, drawn directly rather than pulling in an icon pack. */
@Composable
fun GlyphIcon(glyph: Glyph, color: Color, modifier: Modifier = Modifier, size: Dp = 16.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val stroke = w * 0.13f
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, Offset(x1 * w, y1 * w), Offset(x2 * w, y2 * w), stroke, StrokeCap.Round)
        when (glyph) {
            Glyph.Search -> {
                drawCircle(color, w * 0.3f, Offset(w * 0.42f, w * 0.42f), style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                line(0.65f, 0.65f, 0.88f, 0.88f)
            }
            Glyph.Minus -> line(0.2f, 0.5f, 0.8f, 0.5f)
            Glyph.Plus -> { line(0.15f, 0.5f, 0.85f, 0.5f); line(0.5f, 0.15f, 0.5f, 0.85f) }
            Glyph.Check -> { line(0.2f, 0.53f, 0.42f, 0.74f); line(0.42f, 0.74f, 0.8f, 0.28f) }
            Glyph.Close -> { line(0.22f, 0.22f, 0.78f, 0.78f); line(0.78f, 0.22f, 0.22f, 0.78f) }
        }
    }
}

package dev.novalos.launcher.ui.common

import android.graphics.Path
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin

/** Exponent of the icon superellipse |x|^5 + |y|^5 = 1, the classic continuous-corner icon. */
private const val ICON_EXPONENT = 5.0

/** How far a circular corner's midpoint sits from the corner, as a share of its radius. */
private const val CIRCLE_CUT = 0.29289322

/** Radius of the circular corner that cuts as deep as the icon's, as a share of the icon's size. */
val ICON_RADIUS_RATIO = ((1 - 0.5.pow(1 / ICON_EXPONENT)) / CIRCLE_CUT / 2).toFloat()

/**
 * The launcher's one corner curve, on a rectangle of any proportions. Corners are quarters of the
 * icon superellipse scaled to look like [radius]; an icon is simply the case where they meet.
 * Where a short side leaves less room, the curve tightens towards a circle and keeps the radius.
 */
fun continuousPath(width: Float, height: Float, radius: Float): Path {
    val path = Path()
    val room = minOf(width, height) / 2
    val r = radius.coerceAtMost(room)
    if (r <= 0f) return path.apply { addRect(0f, 0f, width, height, Path.Direction.CW) }
    val extent = minOf((r * CIRCLE_CUT / (1 - 0.5.pow(1 / ICON_EXPONENT))).toFloat(), room)
    val power = 2 / (ln(0.5) / ln(1 - CIRCLE_CUT * r / extent))
    val steps = 30
    for (corner in 0 until 4) {
        val right = corner == 0 || corner == 3
        val cx = if (right) width - extent else extent
        val cy = if (corner < 2) height - extent else extent
        for (i in 0..steps) {
            // Odd corners run backwards so the outline stays one continuous clockwise loop.
            val t = PI / 2 * (if (corner % 2 == 0) i else steps - i) / steps
            val dx = (extent * cos(t).coerceAtLeast(0.0).pow(power)).toFloat()
            val dy = (extent * sin(t).coerceAtLeast(0.0).pow(power)).toFloat()
            val x = if (right) cx + dx else cx - dx
            val y = if (corner < 2) cy + dy else cy - dy
            if (corner == 0 && i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
    }
    path.close()
    return path
}

fun squirclePath(size: Float): Path = continuousPath(size, size, size * ICON_RADIUS_RATIO)

object SquircleShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
        Outline.Generic(squirclePath(size.minDimension).asComposePath())
}

/** [sheet] is for panels resting on the screen's bottom edge: the lower corners fall outside it. */
data class ContinuousShape(val radius: Dp, val sheet: Boolean = false) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { radius.toPx() }
        return Outline.Generic(continuousPath(size.width, size.height + if (sheet) r * 3 else 0f, r).asComposePath())
    }
}

/** Every corner in the launcher. Icons use [SquircleShape]; everything else picks from here. */
object Corners {
    val field = ContinuousShape(14.dp)
    val row = ContinuousShape(18.dp)
    val widget = ContinuousShape(22.dp)
    val card = ContinuousShape(26.dp)
    val panel = ContinuousShape(30.dp)
    val folder = ContinuousShape(36.dp)
    val sheet = ContinuousShape(34.dp, sheet = true)
}

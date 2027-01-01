package dev.novalos.launcher.ui.home

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import dev.novalos.launcher.model.Cell
import dev.novalos.launcher.model.DOCK_CAPACITY
import dev.novalos.launcher.model.GRID_COLS
import dev.novalos.launcher.model.GRID_ROWS
import dev.novalos.launcher.model.Span
import dev.novalos.launcher.widget.CellSize

const val FOLDER_COLS = 3
const val FOLDER_PAGE = 9

/**
 * All home screen measurements, in root pixels. Drawing, hit-testing and drop animations share
 * this one object, so an icon is always exactly where touches and springs expect it.
 */
@Immutable
data class HomeGeometry(
    val size: Size,
    val topInset: Float,
    val bottomInset: Float,
    val density: Float,
    val showLabels: Boolean = true,
) {
    private fun dp(value: Float) = value * density

    private val sideMargin = maxOf(dp(14f), (size.width - dp(560f)) / 2)
    val labelHeight = if (showLabels) dp(20f) else 0f

    private val dockMargin = dp(12f)
    private val dockBottom = size.height - maxOf(bottomInset, dockMargin)
    private val dockHeight = minOf(dp(92f), size.height * 0.13f)
    val dock = Rect(maxOf(dockMargin, sideMargin - dp(2f)), dockBottom - dockHeight, size.width - maxOf(dockMargin, sideMargin - dp(2f)), dockBottom)

    /** Centre line of the search pill / page dots. */
    val pillY = dock.top - dp(25f)

    /** Starts below the strip that the edit bar occupies. */
    val grid = Rect(sideMargin, topInset + dp(46f), size.width - sideMargin, pillY - dp(22f))
    val cellWidth = grid.width / GRID_COLS
    val cellHeight = grid.height / GRID_ROWS

    /** 60dp is the reference size; short or narrow screens scale down to keep gaps even. */
    val icon = minOf(dp(60f), cellWidth * 0.74f, cellHeight - labelHeight - dp(8f), dockHeight * 0.72f)

    /** Space between a widget's slot and its card, chosen so the card lines up with the icons around it. */
    val cardSide = (cellWidth - icon) / 2
    val cardTop = (cellHeight - icon - labelHeight) / 2
    val cardBottom = cardTop + labelHeight

    val cellDp = CellSize(cellWidth / density, cellHeight / density, cardSide * 2 / density, (cardTop + cardBottom) / density)

    fun cellRect(cell: Cell, span: Span = Span()): Rect = Rect(
        Offset(grid.left + cell.col * cellWidth, grid.top + cell.row * cellHeight),
        Size(span.cols * cellWidth, span.rows * cellHeight),
    )

    fun cellAt(point: Offset): Cell = Cell(
        ((point.x - grid.left) / cellWidth).toInt().coerceIn(0, GRID_COLS - 1),
        ((point.y - grid.top) / cellHeight).toInt().coerceIn(0, GRID_ROWS - 1),
    )

    /** A widget's card: from the first icon's top left to the last icon's bottom right, name below. */
    fun cardIn(slot: Rect): Rect =
        Rect(slot.left + cardSide, slot.top + cardTop, slot.right - cardSide, slot.bottom - cardBottom)

    /** The icon's square inside a one-cell slot. */
    fun iconIn(slot: Rect, labelled: Boolean = true): Rect {
        val top = slot.top + (slot.height - icon - if (labelled) labelHeight else 0f) / 2
        return Rect(Offset(slot.center.x - icon / 2, top), Size(icon, icon))
    }

    fun dockSlot(index: Int, count: Int): Rect {
        val width = minOf(cellWidth, dock.width / DOCK_CAPACITY)
        val left = dock.center.x + (index - count / 2f) * width
        return Rect(left, dock.top, left + width, dock.bottom)
    }

    fun dockIndexAt(x: Float, count: Int): Int =
        (0 until count).minByOrNull { kotlin.math.abs(dockSlot(it, count).center.x - x) } ?: 0

    private val folderWidth = minOf(size.width - dp(56f), dp(340f))
    private val folderCell = Size(folderWidth / FOLDER_COLS, minOf(folderWidth / FOLDER_COLS, icon + labelHeight + dp(26f)))
    val folder = Rect(
        Offset((size.width - folderWidth) / 2, (size.height - folderCell.height * 3) / 2 - dp(14f)),
        Size(folderWidth, folderCell.height * 3 + dp(28f)),
    )

    fun folderSlot(indexOnPage: Int): Rect = Rect(
        Offset(
            folder.left + indexOnPage % FOLDER_COLS * folderCell.width,
            folder.top + dp(14f) + indexOnPage / FOLDER_COLS * folderCell.height,
        ),
        folderCell,
    )

    fun folderIndexAt(point: Offset): Int {
        val col = ((point.x - folder.left) / folderCell.width).toInt().coerceIn(0, FOLDER_COLS - 1)
        val row = ((point.y - folder.top - dp(14f)) / folderCell.height).toInt().coerceIn(0, 2)
        return row * FOLDER_COLS + col
    }
}

package dev.novalos.launcher.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Identifies one launchable activity for one user (personal or work profile). */
@Serializable
data class AppKey(val packageName: String, val className: String, val userSerial: Long = 0)

@Serializable
data class Cell(val col: Int, val row: Int)

@Serializable
data class Span(val cols: Int = 1, val rows: Int = 1)

@Serializable
sealed interface HomeItem {
    val id: Long
}

@Serializable
@SerialName("app")
data class AppItem(override val id: Long, val app: AppKey) : HomeItem

@Serializable
@SerialName("folder")
data class FolderItem(override val id: Long, val title: String, val apps: List<AppItem>) : HomeItem

@Serializable
@SerialName("widget")
data class WidgetItem(override val id: Long, val widgetId: Int) : HomeItem

@Serializable
data class Placed(val item: HomeItem, val cell: Cell, val span: Span = Span()) {
    fun covers(col: Int, row: Int) =
        col in cell.col until cell.col + span.cols && row in cell.row until cell.row + span.rows

    fun overlaps(other: Placed) =
        cell.col < other.cell.col + other.span.cols && other.cell.col < cell.col + span.cols &&
            cell.row < other.cell.row + other.span.rows && other.cell.row < cell.row + span.rows
}

@Serializable
data class HomeLayout(
    val pages: List<List<Placed>> = listOf(emptyList()),
    val dock: List<HomeItem> = emptyList(),
    val nextId: Long = 1,
    val seeded: Boolean = false,
)

@Serializable
data class LauncherSettings(
    val reduceGlass: Boolean = false,
    val showLabels: Boolean = true,
    val searchContacts: Boolean = false,
)

/** Where a dragged item would land. */
sealed interface DropTarget {
    data class OnPage(val page: Int, val cell: Cell) : DropTarget
    data class OnDock(val index: Int) : DropTarget
    data class IntoItem(val itemId: Long) : DropTarget
    data class InFolder(val folderId: Long, val index: Int) : DropTarget
}

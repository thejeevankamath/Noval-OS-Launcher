package dev.novalos.launcher.model

import kotlin.math.abs

const val GRID_COLS = 4
const val GRID_ROWS = 6
const val DOCK_CAPACITY = 4

/**
 * Pure functions over [HomeLayout]. The UI renders `move(layout, …)` as a live preview during a
 * drag and commits the same value on drop, so what is previewed is always what is saved.
 */
object LayoutEngine {

    fun findItem(layout: HomeLayout, id: Long): HomeItem? =
        allTopLevel(layout).firstOrNull { it.id == id }
            ?: allTopLevel(layout).filterIsInstance<FolderItem>().flatMap { it.apps }.firstOrNull { it.id == id }

    fun allTopLevel(layout: HomeLayout): List<HomeItem> =
        layout.pages.flatMap { page -> page.map { it.item } } + layout.dock

    fun spanOf(layout: HomeLayout, id: Long): Span =
        layout.pages.firstNotNullOfOrNull { page -> page.firstOrNull { it.item.id == id } }?.span ?: Span()

    /** Returns null when the move is impossible (no room, or a type the target can't hold). */
    fun move(layout: HomeLayout, id: Long, target: DropTarget): HomeLayout? {
        val item = findItem(layout, id) ?: return null
        val span = spanOf(layout, id)
        val source = layout.pages.withIndex().firstNotNullOfOrNull { (page, items) ->
            items.firstOrNull { it.item.id == id }?.let { page to it.cell }
        }
        val without = remove(layout, setOf(id))
        return when (target) {
            is DropTarget.OnPage -> {
                val page = without.pages.getOrNull(target.page) ?: return null
                val vacated = source?.takeIf { it.first == target.page }?.second
                val placed = insert(page, item, target.cell, span, vacated) ?: return null
                without.withPage(target.page, placed)
            }

            is DropTarget.OnDock -> {
                if (item is WidgetItem || without.dock.size >= DOCK_CAPACITY) return null
                val dock = without.dock.toMutableList()
                dock.add(target.index.coerceIn(0, dock.size), item)
                without.copy(dock = dock)
            }

            is DropTarget.IntoItem -> mergeInto(without, item, target.itemId)

            is DropTarget.InFolder -> {
                if (item !is AppItem) return null
                // The source folder may have been this one, so look at the layout without the item.
                if (findItem(without, target.folderId) !is FolderItem) return null
                without.mapItem(target.folderId) { folder ->
                    folder as FolderItem
                    val apps = folder.apps.toMutableList()
                    apps.add(target.index.coerceIn(0, apps.size), item)
                    folder.copy(apps = apps)
                }
            }
        }
    }

    private fun mergeInto(layout: HomeLayout, item: HomeItem, targetId: Long): HomeLayout? {
        if (item !is AppItem) return null
        return when (val target = allTopLevel(layout).firstOrNull { it.id == targetId }) {
            is FolderItem -> layout.mapItem(targetId) { target.copy(apps = target.apps + item) }
            is AppItem -> layout.copy(nextId = layout.nextId + 1).mapItem(targetId) {
                FolderItem(layout.nextId, "Folder", listOf(target, item))
            }
            else -> null
        }
    }

    /**
     * Places [item] at [cell] and makes room. A single-cell icon pushes its neighbours along
     * reading order towards the nearest gap, which reproduces the iOS reflow. Anything larger
     * sends each displaced item to its nearest free spot.
     */
    internal fun insert(
        page: List<Placed>,
        item: HomeItem,
        cell: Cell,
        span: Span = Span(),
        vacated: Cell? = null,
    ): List<Placed>? {
        val origin = Cell(
            cell.col.coerceIn(0, GRID_COLS - span.cols),
            cell.row.coerceIn(0, GRID_ROWS - span.rows),
        )
        val incoming = Placed(item, origin, span)
        val displaced = page.filter { it.overlaps(incoming) }
        if (displaced.isEmpty()) return page + incoming

        if (span == Span()) {
            val blocker = displaced.single()
            if (blocker.span != Span()) return null // Icons never push widgets around.
            return pushTowardsGap(page, origin, vacated)?.plus(incoming)
        }

        var result = page - displaced.toSet() + incoming
        // Largest first: small items fit in whatever gaps remain.
        for (moved in displaced.sortedByDescending { it.span.cols * it.span.rows }) {
            val spot = nearestFree(result, moved.cell, moved.span) ?: return null
            result = result + moved.copy(cell = spot)
        }
        return result
    }

    private fun pushTowardsGap(page: List<Placed>, at: Cell, vacated: Cell?): List<Placed>? {
        // Reading-order track of cells that icons may use; widgets are simply not on the track.
        val track = (0 until GRID_COLS * GRID_ROWS)
            .map { Cell(it % GRID_COLS, it / GRID_COLS) }
            .filter { c -> page.none { it.span != Span() && it.covers(c.col, c.row) } }
        val byCell = page.filter { it.span == Span() }.associateBy { it.cell }
        val start = track.indexOf(at)
        val gaps = track.indices.filter { track[it] !in byCell }
        // Prefer the hole the icon just left, so a reorder within a page never disturbs the rest.
        val gap = vacated?.let(track::indexOf)?.takeIf { it in gaps }
            ?: gaps.filter { it > start }.minOrNull()
            ?: gaps.maxOrNull()
            ?: return null
        val step = if (gap > start) 1 else -1
        val shifted = generateSequence(start) { it + step }.takeWhile { it != gap }
            .associate { track[it] to track[it + step] }
        return page.map { p -> if (p.span == Span()) shifted[p.cell]?.let { p.copy(cell = it) } ?: p else p }
    }

    fun nearestFree(page: List<Placed>, near: Cell, span: Span = Span()): Cell? =
        freeCells(page, span).minByOrNull { abs(it.col - near.col) + abs(it.row - near.row) }

    fun firstFree(page: List<Placed>, span: Span = Span()): Cell? = freeCells(page, span).firstOrNull()

    private fun freeCells(page: List<Placed>, span: Span): List<Cell> {
        val probe = AppItem(-1, AppKey("", ""))
        return (0..GRID_ROWS - span.rows).flatMap { r -> (0..GRID_COLS - span.cols).map { c -> Cell(c, r) } }
            .filter { cell -> Placed(probe, cell, span).let { p -> page.none(p::overlaps) } }
    }

    /** Batch removal, used by single delete, multi-select and uninstalls alike. */
    fun remove(layout: HomeLayout, ids: Set<Long>): HomeLayout {
        fun strip(item: HomeItem): HomeItem? = when {
            item.id in ids -> null
            item is FolderItem -> item.copy(apps = item.apps.filter { it.id !in ids })
            else -> item
        }
        return layout.copy(
            pages = layout.pages.map { page -> page.mapNotNull { p -> strip(p.item)?.let { p.copy(item = it) } } },
            dock = layout.dock.mapNotNull(::strip),
        )
    }

    /** Collapses several loose apps into one folder at the first app's position. */
    fun group(layout: HomeLayout, ids: Set<Long>): HomeLayout {
        val apps = allTopLevel(layout).filterIsInstance<AppItem>().filter { it.id in ids }
        if (apps.size < 2) return layout
        val folder = FolderItem(layout.nextId, "Folder", apps)
        val rest = apps.drop(1).map { it.id }.toSet()
        val grouped = layout.copy(nextId = layout.nextId + 1).mapItem(apps.first().id) { folder }
        // Not remove(): that would also strip the apps from the folder just created.
        return grouped.copy(
            pages = grouped.pages.map { page -> page.filter { it.item.id !in rest } },
            dock = grouped.dock.filter { it.id !in rest },
        )
    }

    fun rename(layout: HomeLayout, folderId: Long, title: String): HomeLayout =
        layout.mapItem(folderId) { (it as? FolderItem)?.copy(title = title) ?: it }

    /** Adds to the first page at or after [fromPage] with room, appending a page if needed. */
    fun add(
        layout: HomeLayout,
        fromPage: Int = 0,
        span: Span = Span(),
        create: (Long) -> HomeItem,
    ): Pair<HomeLayout, Int> {
        val item = create(layout.nextId)
        val next = layout.copy(nextId = layout.nextId + 1)
        for (index in fromPage.coerceIn(0, next.pages.size) until next.pages.size) {
            val cell = firstFree(next.pages[index], span) ?: continue
            return next.withPage(index, next.pages[index] + Placed(item, cell, span)) to index
        }
        return next.copy(pages = next.pages + listOf(listOf(Placed(item, Cell(0, 0), span)))) to next.pages.size
    }

    /** Resizes in place; neighbours make room or the resize is refused. */
    fun resize(layout: HomeLayout, id: Long, span: Span): HomeLayout? {
        val page = layout.pages.indexOfFirst { p -> p.any { it.item.id == id } }
        val placed = layout.pages.getOrNull(page)?.first { it.item.id == id } ?: return null
        val fitted = Span(
            span.cols.coerceIn(1, GRID_COLS - placed.cell.col),
            span.rows.coerceIn(1, GRID_ROWS - placed.cell.row),
        )
        if (fitted == placed.span) return layout
        val rest = layout.pages[page] - placed
        return insert(rest, placed.item, placed.cell, fitted)?.let { layout.withPage(page, it) }
    }

    /** Drops empty folders and empty pages, keeping at least one page. */
    fun normalize(layout: HomeLayout): HomeLayout {
        fun keep(item: HomeItem) = item !is FolderItem || item.apps.isNotEmpty()
        return layout.copy(
            pages = layout.pages.map { page -> page.filter { keep(it.item) } }.filter { it.isNotEmpty() }
                .ifEmpty { listOf(emptyList()) },
            dock = layout.dock.filter(::keep),
        )
    }

    private fun HomeLayout.withPage(index: Int, page: List<Placed>) =
        copy(pages = pages.mapIndexed { i, old -> if (i == index) page else old })

    private fun HomeLayout.mapItem(id: Long, change: (HomeItem) -> HomeItem) = copy(
        pages = pages.map { page -> page.map { if (it.item.id == id) it.copy(item = change(it.item)) else it } },
        dock = dock.map { if (it.id == id) change(it) else it },
    )
}

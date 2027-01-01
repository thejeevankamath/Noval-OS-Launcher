package dev.novalos.launcher

import dev.novalos.launcher.model.*
import org.junit.Assert.*
import org.junit.Test

class LayoutEngineTest {
    private fun app(id: Long) = AppItem(id, AppKey("p$id", "c"))
    private fun row(vararg ids: Long) = ids.mapIndexed { i, id -> Placed(app(id), Cell(i % 4, i / 4)) }
    private fun layout(vararg ids: Long) = HomeLayout(pages = listOf(row(*ids)), nextId = 100)
    private fun HomeLayout.cellOf(id: Long, page: Int = 0) = pages[page].single { it.item.id == id }.cell
    private fun assertValid(l: HomeLayout) = l.pages.forEach { page ->
        page.forEachIndexed { i, a ->
            assertTrue(a.cell.col >= 0 && a.cell.col + a.span.cols <= GRID_COLS)
            assertTrue(a.cell.row >= 0 && a.cell.row + a.span.rows <= GRID_ROWS)
            page.drop(i + 1).forEach { b -> assertFalse("$a overlaps $b", a.overlaps(b)) }
        }
    }

    @Test fun `reorder within a page shifts only the icons in between`() {
        val moved = LayoutEngine.move(layout(1, 2, 3, 4, 5), 1, DropTarget.OnPage(0, Cell(2, 0)))!!
        assertValid(moved)
        assertEquals(Cell(0, 0), moved.cellOf(2)); assertEquals(Cell(1, 0), moved.cellOf(3))
        assertEquals(Cell(2, 0), moved.cellOf(1)); assertEquals(Cell(3, 0), moved.cellOf(4))
        assertEquals(Cell(0, 1), moved.cellOf(5))
    }

    @Test fun `icons flow around widgets and never displace them`() {
        val widget = Placed(WidgetItem(50, 1), Cell(0, 0), Span(4, 2))
        val icons = listOf(Placed(app(1), Cell(0, 2)), Placed(app(2), Cell(1, 2)))
        val base = HomeLayout(pages = listOf(icons + widget))
        assertNull(LayoutEngine.move(base, 1, DropTarget.OnPage(0, Cell(1, 1))))
        val ok = LayoutEngine.move(base, 2, DropTarget.OnPage(0, Cell(0, 2)))!!
        assertValid(ok); assertEquals(Cell(1, 2), ok.cellOf(1))
    }

    @Test fun `a full page refuses an extra icon`() {
        val full = (1L..24L).toList().toLongArray()
        val base = HomeLayout(pages = listOf(row(*full), listOf(Placed(app(99), Cell(0, 0)))))
        assertNull(LayoutEngine.move(base, 99, DropTarget.OnPage(0, Cell(0, 0))))
    }

    @Test fun `dock holds four and rejects widgets`() {
        val base = layout(1, 2).copy(dock = listOf(app(10), app(11), app(12)))
        val four = LayoutEngine.move(base, 1, DropTarget.OnDock(1))!!
        assertEquals(listOf(10L, 1L, 11L, 12L), four.dock.map { it.id })
        assertNull(LayoutEngine.move(four, 2, DropTarget.OnDock(0)))
        assertNotNull("reorder inside a full dock", LayoutEngine.move(four, 10, DropTarget.OnDock(3)))
        val withWidget = HomeLayout(pages = listOf(listOf(Placed(WidgetItem(5, 1), Cell(0, 0), Span(2, 2)))))
        assertNull(LayoutEngine.move(withWidget, 5, DropTarget.OnDock(0)))
    }

    @Test fun `dropping on an app makes a folder and dragging out empties it`() {
        val made = LayoutEngine.move(layout(1, 2), 1, DropTarget.IntoItem(2))!!
        val folder = made.pages[0].single().item as FolderItem
        assertEquals(listOf(2L, 1L), folder.apps.map { it.id }); assertEquals(101, made.nextId)
        val out = LayoutEngine.move(made, 1, DropTarget.OnPage(0, Cell(3, 3)))!!
        val both = LayoutEngine.normalize(LayoutEngine.move(out, 2, DropTarget.OnPage(0, Cell(2, 3)))!!)
        assertEquals(setOf(1L, 2L), both.pages[0].map { it.item.id }.toSet())
    }

    @Test fun `reorder inside a folder`() {
        val f = FolderItem(9, "F", listOf(app(1), app(2), app(3)))
        val base = HomeLayout(pages = listOf(listOf(Placed(f, Cell(0, 0)))))
        val moved = LayoutEngine.move(base, 1, DropTarget.InFolder(9, 2))!!
        assertEquals(listOf(2L, 3L, 1L), (moved.pages[0][0].item as FolderItem).apps.map { it.id })
    }

    @Test fun `batch remove spans pages dock and folders`() {
        val f = FolderItem(9, "F", listOf(app(1), app(2)))
        val base = HomeLayout(listOf(listOf(Placed(f, Cell(0, 0)), Placed(app(3), Cell(1, 0))), row(4, 5)), listOf(app(6)))
        val left = LayoutEngine.normalize(LayoutEngine.remove(base, setOf(1, 3, 4, 5, 6)))
        assertEquals(1, left.pages.size); assertTrue(left.dock.isEmpty())
        assertEquals(listOf(2L), (left.pages[0].single().item as FolderItem).apps.map { it.id })
    }

    @Test fun `group keeps every app exactly once`() {
        val g = LayoutEngine.group(layout(1, 2, 3, 4), setOf(2, 4))
        val f = g.pages[0].map { it.item }.filterIsInstance<FolderItem>().single()
        assertEquals(listOf(2L, 4L), f.apps.map { it.id }); assertEquals(3, g.pages[0].size); assertValid(g)
    }

    @Test fun `resize pushes neighbours and is refused when nothing fits`() {
        val w = Placed(WidgetItem(50, 1), Cell(0, 0), Span(2, 2))
        val base = HomeLayout(listOf(listOf(w, Placed(app(1), Cell(2, 0)), Placed(app(2), Cell(3, 1)))))
        val big = LayoutEngine.resize(base, 50, Span(4, 2))!!
        assertValid(big); assertEquals(Span(4, 2), LayoutEngine.spanOf(big, 50))
        val full = HomeLayout(listOf(listOf(w) + (0 until 24).map { Cell(it % 4, it / 4) }
            .filterNot { w.covers(it.col, it.row) }.mapIndexed { i, c -> Placed(app(i + 1L), c) }))
        assertNull(LayoutEngine.resize(full, 50, Span(3, 2)))
    }

    @Test fun `add overflows to a new page`() {
        val (l, page) = LayoutEngine.add(HomeLayout(listOf(row(*(1L..24L).toList().toLongArray())), nextId = 30)) { app(it) }
        assertEquals(1, page); assertEquals(30L, l.pages[1].single().item.id); assertValid(l)
    }

    @Test fun `random drags never lose or overlap items`() {
        val rnd = java.util.Random(7)
        var l = HomeLayout(listOf(row(1, 2, 3, 4, 5, 6, 7, 8, 9) + Placed(WidgetItem(50, 1), Cell(0, 4), Span(2, 2)), row(20, 21, 22)), nextId = 100)
        val ids = { x: HomeLayout -> x.pages.flatten().map { it.item.id }.toSet() + x.dock.map { it.id } }
        val before = ids(l)
        repeat(3000) {
            val id = before.random(kotlin.random.Random(rnd.nextLong()))
            val t = if (rnd.nextInt(5) == 0) DropTarget.OnDock(rnd.nextInt(5))
            else DropTarget.OnPage(rnd.nextInt(2), Cell(rnd.nextInt(4), rnd.nextInt(6)))
            LayoutEngine.move(l, id, t)?.let { l = it }
            assertValid(l); assertEquals(before, ids(l))
        }
    }
}

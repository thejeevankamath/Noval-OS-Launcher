package dev.novalos.launcher

import dev.novalos.launcher.data.AppInfo
import dev.novalos.launcher.data.alphabetical
import dev.novalos.launcher.model.AppKey
import dev.novalos.launcher.model.Span
import dev.novalos.launcher.search.SearchRanker.score
import dev.novalos.launcher.widget.CellSize
import dev.novalos.launcher.widget.WidgetController
import org.junit.Assert.*
import org.junit.Test

class SearchAndWidgetTest {
    @Test fun `better matches rank higher`() {
        val order = listOf("Maps", "Maps Go", "Google Maps", "Bitmapster").map { score("maps", it) }
        assertEquals(order.sortedDescending(), order); assertEquals(4, order.map { it }.size)
        assertTrue(score("gm", "Google Maps") > 0)
        assertEquals(0, score("xyz", "Google Maps")); assertEquals(0, score("  ", "Maps"))
    }
    @Test fun `accents and case are ignored`() { assertEquals(100, score("POKEMON", "Pokémon")) }

    @Test fun `apps are filed under their first letter with symbols last`() {
        val apps = listOf("1Password", "Éclair", "eBay", "Zoom").map { AppInfo(AppKey(it, it), it, 0) }
        val sections = alphabetical(apps)
        assertEquals(listOf("E", "Z", "#"), sections.map { it.letter })
        assertEquals(listOf("Éclair", "eBay"), sections[0].apps.map { it.label })
    }
    @Test fun `widget spans round up and stay on the grid`() {
        val cell = CellSize(80f, 90f)
        assertEquals(Span(2, 1), WidgetController.spanForDp(110f, 40f, cell))
        assertEquals(Span(4, 6), WidgetController.spanForDp(9999f, 9999f, cell))
        // The card is smaller than its cells, so a widget that only just fitted them needs one more.
        assertEquals(Span(3, 2), WidgetController.spanForDp(150f, 80f, cell.copy(gapX = 20f, gapY = 30f)))
    }
}

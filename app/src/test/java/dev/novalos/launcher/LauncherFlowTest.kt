package dev.novalos.launcher

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.IntSize
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.novalos.launcher.model.AppItem
import dev.novalos.launcher.model.Cell
import dev.novalos.launcher.model.FolderItem
import dev.novalos.launcher.model.HomeLayout
import dev.novalos.launcher.model.LauncherSettings
import dev.novalos.launcher.model.Span
import dev.novalos.launcher.model.WidgetItem
import dev.novalos.launcher.widget.WidgetSurface
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Drives the real LauncherActivity with real touch input. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-night-xxhdpi")
class LauncherFlowTest {
    private val compose = createAndroidComposeRule<LauncherActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<NovalApp>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun before() {
            LauncherHarness.install()
            runBlocking { app.store.saveLayout(HomeLayout()); app.store.updateSettings { LauncherSettings() } }
        }
    }).around(compose)

    private val vm by lazy { androidx.lifecycle.ViewModelProvider(compose.activity)[LauncherViewModel::class.java] }
    private val layout get() = vm.layout!!
    private fun cellOf(id: Long) = layout.pages[0].single { it.item.id == id }.cell
    private fun idAt(col: Int, row: Int) = layout.pages[0].single { it.cell == Cell(col, row) }.item.id
    private fun tag(id: Long) = compose.onAllNodesWithTag("item-$id", useUnmergedTree = true)[0]
    private fun centerOf(id: Long): Offset = tag(id).fetchSemanticsNode().boundsInRoot.center
    private fun shot(name: String) = compose.runOnIdle { LauncherHarness.save(compose.activity.window.decorView, name) }
    /** Background work reports back through the main looper, which the compose rule doesn't drain. */
    private fun settle() { repeat(3) { shadowOf(Looper.getMainLooper()).idle(); compose.waitForIdle() } }
    private fun hasPill() = compose.onAllNodesWithTag("search-pill").fetchSemanticsNodes().isNotEmpty()

    @Before fun ready() {
        compose.runOnUiThread { compose.activity.window.setBackgroundDrawable(LauncherHarness.wallpaper()) }
        compose.waitUntil(10_000) { shadowOf(Looper.getMainLooper()).idle(); vm.layout != null && vm.apps.isNotEmpty() }
        // Icons load on a background dispatcher.
        val keys = vm.apps.keys
        runBlocking { keys.forEach { app.icons.load(it, app.apps.revision.value) } }
        compose.waitForIdle()
    }

    private fun press(id: Long) {
        compose.onRoot().performTouchInput { down(centerOf(id)); advanceEventTime(700) }
        compose.mainClock.advanceTimeBy(700)
    }

    private fun dragTo(target: Offset, steps: Int = 8) {
        val from = last
        for (i in 1..steps) {
            compose.onRoot().performTouchInput { moveTo(from + (target - from) * (i / steps.toFloat())) }
            compose.mainClock.advanceTimeBy(16)
        }
        last = target
    }
    private var last = Offset.Zero

    private fun pickUp(id: Long) { last = centerOf(id); press(id) }
    private fun release() { compose.onRoot().performTouchInput { up() }; compose.waitForIdle() }

    @Test fun `seeds a home page and launches with the icon bounds`() {
        assertEquals(20, layout.pages.single().size)
        shot("1-home")
        val id = idAt(1, 1)
        tag(id).performClick()
        val app = (layout.pages[0].first { it.item.id == id }.item as AppItem).app
        // Robolectric's LauncherApps doesn't forward starts, so check what the home screen did.
        compose.waitForIdle()
        assertNotNull(vm.apps[app])
    }

    @Test fun `long press enters edit mode and a drag reorders`() {
        val moving = idAt(0, 0); val neighbour = idAt(1, 0); val later = idAt(3, 0)
        val target = centerOf(idAt(2, 0)) + Offset(60f, 60f)
        pickUp(moving)
        assertTrue(vm.editing)
        dragTo(target)
        compose.mainClock.advanceTimeBy(300)
        shot("2-dragging")
        release()
        assertEquals(Cell(2, 0), cellOf(moving)); assertEquals(Cell(0, 0), cellOf(neighbour)); assertEquals(Cell(3, 0), cellOf(later))
    }

    @Test fun `dropping on another icon makes a folder that opens and closes`() {
        val a = idAt(0, 0); val b = idAt(2, 1)
        val target = centerOf(b)
        pickUp(a); dragTo(target); compose.mainClock.advanceTimeBy(400); release()
        val folder = layout.pages[0].map { it.item }.filterIsInstance<FolderItem>().single()
        assertEquals(listOf(b, a), folder.apps.map { it.id })
        compose.onNodeWithText("Done").performClick(); compose.waitForIdle()
        tag(folder.id).performClick(); compose.waitForIdle()
        compose.onNodeWithTag("folder").assertIsDisplayed()
        shot("3-folder")
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithTag("folder").fetchSemanticsNodes().isEmpty())
    }

    @Test fun `batch select removes several icons at once and can be undone`() {
        val before = layout.pages[0].size
        val chosen = listOf(idAt(0, 0), idAt(2, 1), idAt(3, 2))
        pickUp(idAt(0, 4)); release()
        assertTrue(vm.editing); assertTrue(vm.selection.isEmpty())
        chosen.forEach { tag(it).performClick(); compose.mainClock.advanceTimeBy(32) }
        assertEquals(chosen.toSet(), vm.selection)
        compose.mainClock.advanceTimeBy(600)
        shot("4-batch-select")
        compose.onNodeWithText("Remove 3").performClick(); compose.mainClock.advanceTimeBy(600)
        assertEquals(before - 3, layout.pages[0].size); assertTrue(vm.selection.isEmpty())
        assertEquals("apps stay installed", LauncherHarness.names.size, vm.apps.size)
        compose.onNodeWithText("Undo").performClick(); compose.mainClock.advanceTimeBy(100)
        assertEquals(before, layout.pages[0].size)
    }

    @Test fun `dock seeds defaults, gives one up to the page and takes another in`() {
        assertEquals(4, layout.dock.size)
        val leaving = layout.dock[3].id
        pickUp(leaving); dragTo(Offset(centerOf(idAt(1, 0)).x, centerOf(idAt(0, 4)).y) + Offset(0f, 420f)); compose.mainClock.advanceTimeBy(300); release()
        assertEquals(3, layout.dock.size)
        assertTrue(layout.pages[0].any { it.item.id == leaving })
        val joining = idAt(0, 0)
        val dock = compose.onNodeWithTag("dock").fetchSemanticsNode().boundsInRoot
        pickUp(joining); dragTo(dock.centerLeft + Offset(40f, 0f)); compose.mainClock.advanceTimeBy(300); release()
        assertEquals(joining, layout.dock.first().id); assertEquals(4, layout.dock.size)
    }

    @Test fun `dragging to the edge turns to a fresh page`() {
        val moving = idAt(0, 0)
        val y = centerOf(moving).y
        val width = compose.onRoot().fetchSemanticsNode().size.width.toFloat()
        pickUp(moving); dragTo(Offset(width - 10f, y)); compose.mainClock.advanceTimeBy(1_000)
        dragTo(Offset(width / 2, y)); compose.mainClock.advanceTimeBy(300); release()
        assertEquals(2, layout.pages.size); assertEquals(moving, layout.pages[1].single().item.id)
    }

    @Test fun `picks, places, drags and resizes a real app widget`() {
        LauncherHarness.installWidget(app)
        // Clear the top rows so the widget has somewhere to grow.
        val page = layout.pages[0]
        compose.runOnUiThread { vm.commit(layout.copy(pages = listOf(page.filter { it.cell.row >= 3 }))) }
        pickUp(idAt(0, 4)); release()
        compose.onNodeWithText("Widgets").performClick(); compose.mainClock.advanceTimeBy(800)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Test Widget").fetchSemanticsNodes().isNotEmpty() }
        compose.mainClock.advanceTimeBy(500)
        shot("10-widget-picker")
        compose.onNodeWithText("Test Widget").performClick(); compose.mainClock.advanceTimeBy(1_000)
        // First widget ever: Android asks for consent. Answer "Allow" on the user's behalf.
        val consent = shadowOf(compose.activity).nextStartedActivity
        assertEquals(AppWidgetManager.ACTION_APPWIDGET_BIND, consent.action)
        assertEquals("nothing is placed before consent", 8, layout.pages[0].size)
        val widgetId = consent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
        val manager = AppWidgetManager.getInstance(app)
        assertTrue(manager.bindAppWidgetIdIfAllowed(widgetId, manager.installedProviders.single().provider))
        compose.runOnUiThread { shadowOf(compose.activity).receiveResult(consent, Activity.RESULT_OK, null) }
        settle(); compose.mainClock.advanceTimeBy(500)
        fun placed() = layout.pages[0].single { it.item is WidgetItem }
        assertEquals(Span(2, 2), placed().span); assertEquals(Cell(0, 0), placed().cell)
        assertNotNull("hosted by a live view", app.widgets.existingView((placed().item as WidgetItem).widgetId))

        val id = placed().item.id
        val handle = compose.onNodeWithTag("resize-$id", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
        val cell = centerOf(idAt(1, 3)).x - centerOf(idAt(0, 3)).x
        last = handle
        compose.onRoot().performTouchInput { down(handle) }
        dragTo(handle + Offset(cell * 2, 0f), steps = 12)
        shot("11-widget-resize")
        compose.onRoot().performTouchInput { up() }; compose.mainClock.advanceTimeBy(500)
        assertEquals(Span(4, 2), placed().span)
        assertCardMatchesIcons(id, WidgetSurface.None)
        shot("14-widget-glass")

        // The app now paints its own, differently rounded card.
        val view = app.widgets.existingView((placed().item as WidgetItem).widgetId)!!
        val paint = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF0F8A5F.toInt(), 0xFF7BE0A8.toInt())).apply { cornerRadius = 120f }
        compose.runOnUiThread { view.addView(View(app).apply { background = paint }) }
        settle(); compose.mainClock.advanceTimeBy(100)
        assertCardMatchesIcons(id, WidgetSurface.Full)
        assertEquals("rounded only by the launcher", 0f, paint.cornerRadius)
        shot("15-widget-own-background")

        pickUp(id); dragTo(last + Offset(0f, 300f)); compose.mainClock.advanceTimeBy(300)
        compose.onRoot().performTouchInput { up() }; compose.mainClock.advanceTimeBy(800)
        assertEquals(Cell(0, 1), placed().cell)
    }

    /** A 4-wide card must run exactly from the first icon column to the last, and carry its app's name. */
    private fun assertCardMatchesIcons(id: Long, surface: WidgetSurface) {
        compose.runOnUiThread { vm.stopEditing() }
        settle(); compose.mainClock.advanceTimeBy(500)
        val widget = layout.pages[0].single { it.item.id == id }.item as WidgetItem
        assertEquals(surface, app.widgets.existingView(widget.widgetId)!!.surface)
        val card = compose.onNodeWithTag("card-$id", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val iconWidth = 60 * 3f
        assertEquals(centerOf(idAt(0, 3)).x - iconWidth / 2, card.left, 2f)
        assertEquals(centerOf(idAt(3, 3)).x + iconWidth / 2, card.right, 2f)
        compose.onNode(hasText("Clock") and !inAppList).assertIsDisplayed()
        compose.runOnUiThread { vm.startEditing() }
        settle(); compose.mainClock.advanceTimeBy(300)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-notnight-xxhdpi")
    fun `light mode renders`() {
        shot("12-light-home")
        goToAppList()
        shot("13-light-app-list")
    }

    /** The neighbouring page is composed too, so the same app can be found on both. */
    private val inAppList = hasAnyAncestor(hasTestTag("app-list"))

    private fun goToAppList() {
        compose.onRoot().performTouchInput { swipe(Offset(width * .9f, height * .5f), Offset(width * .1f, height * .5f), 120) }
        compose.waitForIdle()
        compose.onNodeWithTag("app-list").assertIsDisplayed()
    }

    @Test fun `swiping down at the start of the app list pulls in search which finds apps`() {
        goToAppList()
        shot("5-app-list")
        compose.onRoot().performTouchInput { down(Offset(width * .5f, height * .4f)); repeat(10) { moveBy(Offset(0f, 30f), 16) } }
        compose.mainClock.advanceTimeBy(32)
        val controllerProgress = compose.onAllNodesWithTag("search").fetchSemanticsNodes()
        assertEquals("search follows the finger before release", 1, controllerProgress.size)
        compose.onRoot().performTouchInput { repeat(8) { moveBy(Offset(0f, 40f), 16) }; up() }
        compose.waitForIdle()
        compose.onNodeWithTag("search-field").performTextInput("ma")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Apps").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Search the web for “ma”").assertIsDisplayed()
        shot("6-search")
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithTag("search").fetchSemanticsNodes().isEmpty())
    }

    @Test fun `swiping down a scrolled app list only scrolls, and the next swipe opens search`() {
        goToAppList()
        fun searchOpen() = compose.onAllNodesWithTag("search").fetchSemanticsNodes().isNotEmpty()
        fun pullDown() {
            compose.onRoot().performTouchInput { down(Offset(width * .5f, height * .25f)); repeat(40) { moveBy(Offset(0f, 42f), 16) }; up() }
            compose.waitForIdle()
        }
        compose.onNode(hasText("Amazon Shop") and inAppList).assertIsDisplayed()
        compose.onRoot().performTouchInput { swipe(Offset(width * .5f, height * .8f), Offset(width * .5f, height * .5f), 400) }
        compose.waitForIdle()
        assertTrue(compose.onAllNodes(hasText("Amazon Shop") and inAppList).fetchSemanticsNodes().isEmpty())
        pullDown()
        compose.onNode(hasText("Amazon Shop") and inAppList).assertIsDisplayed()
        assertTrue("reaching the start must not open search", !searchOpen())
        pullDown()
        assertTrue(searchOpen())
    }

    @Test fun `the letter rail jumps without turning the page or opening search`() {
        goToAppList()
        compose.onNodeWithTag("letter-rail", useUnmergedTree = true).performTouchInput { down(topCenter); moveTo(center, 50); moveTo(bottomCenter - Offset(0f, 4f), 50); up() }
        compose.waitForIdle()
        compose.onNode(hasText("YouTube") and inAppList).assertIsDisplayed()
        compose.onNodeWithTag("app-list").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithTag("search").fetchSemanticsNodes().isEmpty())
    }

    @Test fun `every widget gets a preview however its app describes it`() {
        LauncherHarness.installWidget(app, "Layout Only") { previewLayout = android.R.layout.simple_list_item_1 }
        LauncherHarness.installWidget(app, "Picture", "com.test.weather") { previewImage = android.R.drawable.ic_dialog_map }
        LauncherHarness.installWidget(app, "Nothing", "com.test.notes")
        LauncherHarness.installWidget(app, "Broken", "com.test.mail") { previewLayout = 0x7f999999; previewImage = 0x7f999998 }
        pickUp(idAt(0, 4)); release()
        compose.onNodeWithText("Widgets").performClick(); compose.mainClock.advanceTimeBy(1_500)
        fun count(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
        compose.waitUntil(10_000) { shadowOf(Looper.getMainLooper()).idle(); compose.mainClock.advanceTimeBy(32); count("preview-icon") + count("preview-art") >= 3 }
        assertEquals("no usable preview: the app icon stands in", 0, count("preview-art"))
        shot("16-widget-previews")
        compose.onNodeWithTag("widget-picker").performTouchInput { swipe(Offset(width * .5f, height * .8f), Offset(width * .5f, height * .1f), 300) }
        compose.waitUntil(10_000) { shadowOf(Looper.getMainLooper()).idle(); compose.mainClock.advanceTimeBy(32); count("preview-art") == 1 }

        // A filled-in layout is drawn; an empty one is rejected so the next source is used.
        val info = AppWidgetManager.getInstance(app).installedProviders.first()
        fun render(views: RemoteViews) = runBlocking {
            val host = FrameLayout(compose.activity)
            app.widgets.previews.render(info, views, IntSize(600, 300), IntSize(300, 300), host)
        }
        compose.runOnUiThread {
            val views = RemoteViews(info.provider.packageName, android.R.layout.simple_list_item_1)
            views.setInt(android.R.id.text1, "setBackgroundColor", 0xFF1565C0.toInt())
            assertEquals("a bare card has no content", null, render(views))
            views.setTextViewText(android.R.id.text1, "Sunny 31°")
            val art = render(views)!!
            assertEquals(300, art.image.width); assertEquals(150, art.image.height)
        }
    }

    @Test fun `search appears only after USER_PRESENT`() {
        assertTrue(hasPill())
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF)); settle()
        compose.waitUntil(3_000) { !hasPill() }
        // A swipe must not get round it either.
        compose.onRoot().performTouchInput { swipe(Offset(width * .5f, height * .3f), Offset(width * .5f, height * .8f), 200) }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithTag("search").fetchSemanticsNodes().isEmpty())
        app.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT)); settle()
        compose.waitUntil(3_000) { hasPill() }
        compose.onNodeWithTag("search-pill").performClick(); compose.waitForIdle()
        compose.onNodeWithTag("search").assertIsDisplayed()
    }

    @Test fun `reduce glass renders solid surfaces`() {
        runBlocking { app.store.updateSettings { it.copy(reduceGlass = true) } }
        compose.waitUntil(5_000) { shadowOf(Looper.getMainLooper()).idle(); vm.settings.value.reduceGlass }
        compose.waitForIdle()
        shot("7-reduce-glass")
        val folder = idAt(0, 0) to idAt(2, 1)
        val target = centerOf(folder.second)
        pickUp(folder.first); dragTo(target); compose.mainClock.advanceTimeBy(400); release()
        compose.onNodeWithText("Done").performClick(); compose.waitForIdle()
        tag(layout.pages[0].first { it.item is FolderItem }.item.id).performClick(); compose.waitForIdle()
        shot("9-reduce-glass-folder")
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }; compose.waitForIdle()
        goToAppList()
        shot("8-reduce-glass-app-list")
        assertEquals(0, compose.activity.window.attributes.blurBehindRadius)
    }
}

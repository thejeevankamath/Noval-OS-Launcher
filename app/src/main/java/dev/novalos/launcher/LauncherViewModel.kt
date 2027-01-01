package dev.novalos.launcher

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.novalos.launcher.data.AppInfo
import dev.novalos.launcher.data.alphabetical
import dev.novalos.launcher.model.AppItem
import dev.novalos.launcher.model.AppKey
import dev.novalos.launcher.model.FolderItem
import dev.novalos.launcher.model.HomeItem
import dev.novalos.launcher.model.HomeLayout
import dev.novalos.launcher.model.LauncherSettings
import dev.novalos.launcher.model.LayoutEngine
import dev.novalos.launcher.model.Span
import dev.novalos.launcher.model.WidgetItem
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LauncherViewModel(val container: NovalApp) : ViewModel() {
    private val store = container.store

    val settings = store.settings.stateIn(viewModelScope, SharingStarted.Eagerly, LauncherSettings())
    val userPresent = container.unlock.userPresent

    /** Null until loaded from disk, so the first frame never flashes an empty home screen. */
    var layout by mutableStateOf<HomeLayout?>(null)
        private set
    var apps by mutableStateOf<Map<AppKey, AppInfo>>(emptyMap())
        private set
    /** Every app in alphabetical order, under its first letter. */
    val appSections by derivedStateOf { alphabetical(apps.values) }

    var editing by mutableStateOf(false)
        private set
    var selection by mutableStateOf<Set<Long>>(emptySet())
        private set
    /** Layout before the last removal, offered as Undo until the next change. */
    var undo by mutableStateOf<HomeLayout?>(null)
        private set

    private val saves = Channel<HomeLayout>(Channel.CONFLATED)
    private val homePresses = Channel<Unit>(Channel.CONFLATED)
    val homePressed = homePresses.receiveAsFlow()

    init {
        viewModelScope.launch { for (layout in saves) store.saveLayout(layout) }
        viewModelScope.launch {
            val loaded = store.layout.first()
            val firstApps = container.apps.apps.filterNotNull().first()
            layout = if (loaded.seeded) loaded else seed(firstApps).also(saves::trySend)
            container.widgets.deleteOrphans(widgetIds(layout!!))
            container.apps.apps.filterNotNull().collect(::onAppsChanged)
        }
    }

    private fun onAppsChanged(list: List<AppInfo>) {
        apps = list.associateBy { it.key }
        val current = layout ?: return
        val gone = LayoutEngine.allTopLevel(current)
            .flatMap { if (it is FolderItem) it.apps else listOf(it) }
            .filterIsInstance<AppItem>()
            .filter { it.app !in apps && container.apps.isUninstalled(it.app) }
            .map { it.id }.toSet()
        if (gone.isNotEmpty()) commit(LayoutEngine.remove(current, gone))
    }

    private fun seed(all: List<AppInfo>): HomeLayout {
        val dock = container.apps.defaultDock(all)
        var id = 1L
        val base = HomeLayout(dock = dock.map { AppItem(id++, it.key) }, nextId = id, seeded = true)
        // One tidy page; everything else is a swipe away in the App List.
        return (all - dock.toSet()).filter { it.key.packageName != container.packageName }.take(20)
            .fold(base) { layout, app -> LayoutEngine.add(layout) { AppItem(it, app.key) }.first }
    }

    fun commit(next: HomeLayout) {
        val clean = LayoutEngine.normalize(next)
        layout = clean
        undo = null
        val ids = LayoutEngine.allTopLevel(clean).map { it.id }.toSet()
        selection = selection intersect ids
        saves.trySend(clean)
    }

    fun startEditing() { editing = true }

    fun stopEditing() {
        editing = false
        selection = emptySet()
        undo = null
    }

    fun toggleSelected(id: Long) { selection = if (id in selection) selection - id else selection + id }
    fun select(ids: Collection<Long>) { selection = selection + ids }
    fun clearSelection() { selection = emptySet() }

    /** Removes from the home screen only; the apps stay installed and in the App List. */
    fun removeFromHome(ids: Set<Long>) {
        val before = layout ?: return
        commit(LayoutEngine.remove(before, ids))
        undo = before
    }

    fun undoRemove() { undo?.let(::commit) }

    fun groupSelection() {
        val current = layout ?: return
        commit(LayoutEngine.group(current, selection))
        selection = emptySet()
    }

    fun canGroup(): Boolean = layout?.let { l ->
        selection.size >= 2 && LayoutEngine.allTopLevel(l).filter { it.id in selection }.all { it is AppItem }
    } == true

    fun renameFolder(id: Long, title: String) { layout?.let { commit(LayoutEngine.rename(it, id, title)) } }

    /** Returns the page the item landed on. */
    fun addToHome(fromPage: Int, span: Span = Span(), create: (Long) -> HomeItem): Int {
        val (next, page) = LayoutEngine.add(layout ?: return 0, fromPage, span, create)
        commit(next)
        return page
    }

    fun addApp(key: AppKey, fromPage: Int) = addToHome(fromPage) { AppItem(it, key) }
    fun addWidget(widgetId: Int, span: Span, fromPage: Int) = addToHome(fromPage, span) { WidgetItem(it, widgetId) }

    fun onHomePressed() { homePresses.trySend(Unit) }

    private fun widgetIds(layout: HomeLayout) =
        LayoutEngine.allTopLevel(layout).filterIsInstance<WidgetItem>().map { it.widgetId }.toSet()
}

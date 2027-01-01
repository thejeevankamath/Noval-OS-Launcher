package dev.novalos.launcher

import android.app.Application
import dev.novalos.launcher.data.AppRepository
import dev.novalos.launcher.data.IconRepository
import dev.novalos.launcher.data.LauncherStore
import dev.novalos.launcher.search.SearchRepository
import dev.novalos.launcher.system.GlassSupport
import dev.novalos.launcher.system.UnlockMonitor
import dev.novalos.launcher.widget.WidgetController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Hand-wired dependency container; the graph is small enough not to need a framework. */
class NovalApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val store by lazy { LauncherStore(this) }
    val apps by lazy { AppRepository(this, scope) }
    val icons by lazy { IconRepository(this, apps) }
    val widgets by lazy { WidgetController(this) }
    val search by lazy { SearchRepository(this, apps) }
    val unlock by lazy { UnlockMonitor(this) }
    val glass by lazy { GlassSupport(this) }
}

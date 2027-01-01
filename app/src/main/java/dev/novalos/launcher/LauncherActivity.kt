package dev.novalos.launcher

import android.app.ActivityOptions
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.novalos.launcher.model.AppKey
import dev.novalos.launcher.model.Span
import dev.novalos.launcher.model.WidgetItem
import dev.novalos.launcher.system.setWallpaperBlur
import dev.novalos.launcher.ui.common.IconEnvironment
import dev.novalos.launcher.ui.common.LocalIcons
import dev.novalos.launcher.ui.common.NovalTheme
import dev.novalos.launcher.ui.home.HomeController
import dev.novalos.launcher.ui.home.HomeScreen
import dev.novalos.launcher.ui.settings.SettingsActivity
import dev.novalos.launcher.widget.WidgetChoice
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class LauncherActivity : ComponentActivity() {
    private val vm: LauncherViewModel by viewModels {
        viewModelFactory { initializer { LauncherViewModel(application as NovalApp) } }
    }
    private val container get() = vm.container
    private var controller: HomeController? = null

    /** A widget id that is allocated but not on the home screen yet. */
    private class Pending(val widgetId: Int, val info: AppWidgetProviderInfo, val span: Span, val page: Int)
    private var pending: Pending? = null

    private val bindWidget = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) configureOrPlace() else abandonWidget()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(clear, clear)
        window.isNavigationBarContrastEnforced = false
        setContent {
            val settings by vm.settings.collectAsStateWithLifecycle()
            val icons = remember { IconEnvironment(container.icons, container.apps, ::launchApp) }
            NovalTheme(settings.reduceGlass) {
                CompositionLocalProvider(LocalIcons provides icons) {
                    HomeScreen(
                        vm,
                        onController = { controller = it },
                        onPickWidget = ::addWidget,
                        onWallpaperBlur = window::setWallpaperBlur,
                        onOpenSettings = { startActivity(Intent(this, SettingsActivity::class.java)) },
                        widgetSnapshot = ::snapshot,
                    )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        container.widgets.startListening()
    }

    override fun onResume() {
        super.onResume()
        container.unlock.refresh()
        controller?.onReturn()
    }

    override fun onStop() {
        super.onStop()
        container.widgets.stopListening()
        // The app now covers us, so this is invisible and leaves a clean home screen to return to.
        controller?.search?.close()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Home pressed while already home unwinds; coming back from an app just returns.
        val wasFront = intent.flags and Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT == 0
        if (intent.action == Intent.ACTION_MAIN && wasFront) vm.onHomePressed()
    }

    /**
     * The window animation itself belongs to the system; third-party launchers can only give it a
     * starting rectangle. Our half, the home screen receding, is a spring that onReturn can reverse.
     */
    private fun launchApp(key: AppKey, bounds: Rect?) {
        val view = window.decorView
        val options = bounds?.let {
            ActivityOptions.makeScaleUpAnimation(view, it.left, it.top, it.width(), it.height()).toBundle()
        }
        if (!container.apps.launch(key, bounds, options)) return
        controller?.onLaunch()
        lifecycleScope.launch {
            // Starting an app pauses us at once. Still being resumed means nothing came up on top.
            delay(1_500)
            if (lifecycle.currentState == Lifecycle.State.RESUMED) controller?.onReturn()
        }
    }

    // region Adding widgets: allocate, bind (with consent if needed), configure, place

    private fun addWidget(choice: WidgetChoice, page: Int) {
        abandonWidget()
        val id = container.widgets.allocate()
        pending = Pending(id, choice.info, choice.span, page)
        if (container.widgets.bind(id, choice.info)) configureOrPlace()
        else bindWidget.launch(container.widgets.bindIntent(id, choice.info))
    }

    private fun configureOrPlace() {
        val widget = pending ?: return
        if (!container.widgets.needsConfiguration(widget.info)) return placeWidget()
        if (!container.widgets.configure(this, widget.widgetId, REQUEST_CONFIGURE)) abandonWidget()
    }

    private fun placeWidget() {
        val widget = pending ?: return
        pending = null
        val page = vm.addWidget(widget.widgetId, widget.span, widget.page)
        controller?.showPage(page)
    }

    private fun abandonWidget() {
        pending?.let { container.widgets.delete(it.widgetId) }
        pending = null
    }

    // AppWidgetHost can only deliver configuration results through a request code; there is no
    // ActivityResultContract equivalent for widgets whose configure activity isn't exported.
    @Deprecated("Required by AppWidgetHost.startAppWidgetConfigureActivityForResult")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != REQUEST_CONFIGURE) {
            @Suppress("DEPRECATION")
            return super.onActivityResult(requestCode, resultCode, data)
        }
        if (resultCode == RESULT_OK) placeWidget() else abandonWidget()
    }

    // endregion

    /** A still of the widget to drag around, as its live view can't leave its page. */
    private fun snapshot(item: WidgetItem): ImageBitmap? {
        val view: View = container.widgets.existingView(item.widgetId) ?: return null
        if (view.width == 0 || view.height == 0) return null
        // Fails for widgets showing hardware bitmaps; the drag then uses a plain glass card.
        return runCatching { createBitmap(view.width, view.height).also { view.draw(Canvas(it)) }.asImageBitmap() }.getOrNull()
    }

    private companion object { const val REQUEST_CONFIGURE = 7001 }
}

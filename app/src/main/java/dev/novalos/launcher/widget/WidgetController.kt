package dev.novalos.launcher.widget

import android.app.Activity
import android.app.ActivityOptions
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.SizeF
import android.view.ViewGroup
import dev.novalos.launcher.model.GRID_COLS
import dev.novalos.launcher.model.GRID_ROWS
import dev.novalos.launcher.model.Span
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class WidgetChoice(val info: AppWidgetProviderInfo, val label: String, val appLabel: String, val span: Span)

/** One grid cell in dp, and how much smaller than its cells a widget card is; translates provider sizes to spans. */
data class CellSize(val width: Float, val height: Float, val gapX: Float = 0f, val gapY: Float = 0f)

/** Owns the single [AppWidgetHost] and keeps host views alive across page recycling. */
class WidgetController(private val context: Context) {
    private val manager = AppWidgetManager.getInstance(context)
    private val host = object : AppWidgetHost(context, HOST_ID) {
        override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?) = WidgetCardView(context)
    }
    private val views = HashMap<Int, WidgetCardView>()

    val previews = WidgetPreviews(context)

    fun startListening() {
        runCatching { host.startListening() }.onFailure { Log.w(TAG, "Widget updates unavailable", it) }
    }

    fun stopListening() {
        runCatching { host.stopListening() }.onFailure { Log.w(TAG, "Could not pause widget updates", it) }
    }

    fun allocate(): Int = host.allocateAppWidgetId()

    fun delete(widgetId: Int) {
        views.remove(widgetId)
        host.deleteAppWidgetId(widgetId)
    }

    /** Frees ids left behind by an interrupted bind/configure flow or a process death. */
    fun deleteOrphans(inUse: Set<Int>) {
        host.appWidgetIds.filter { it !in inUse }.forEach(::delete)
    }

    fun infoFor(widgetId: Int): AppWidgetProviderInfo? = manager.getAppWidgetInfo(widgetId)

    fun bind(widgetId: Int, info: AppWidgetProviderInfo): Boolean =
        manager.bindAppWidgetIdIfAllowed(widgetId, info.profile, info.provider, null)

    /** System consent dialog, needed the first time unless the user picks "always allow". */
    fun bindIntent(widgetId: Int, info: AppWidgetProviderInfo): Intent =
        Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)

    fun needsConfiguration(info: AppWidgetProviderInfo): Boolean {
        val optional = AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL or
            AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE
        return info.configure != null && info.widgetFeatures and optional != optional
    }

    fun configure(activity: Activity, widgetId: Int, requestCode: Int): Boolean = runCatching {
        val options = ActivityOptions.makeBasic()
        // The configure intent is a PendingIntent owned by the system, so opt in to our foreground start.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            options.pendingIntentBackgroundActivityStartMode = backgroundStartMode()
        }
        host.startAppWidgetConfigureActivityForResult(activity, widgetId, 0, requestCode, options.toBundle())
    }.onFailure { Log.w(TAG, "Widget configuration failed to start", it) }.isSuccess

    private fun backgroundStartMode(): Int =
        if (Build.VERSION.SDK_INT >= 36) ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE
        else @Suppress("DEPRECATION") ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED

    fun viewFor(widgetId: Int): WidgetCardView? {
        val info = infoFor(widgetId) ?: return null
        val view = views.getOrPut(widgetId) { host.createView(context, widgetId, info) as WidgetCardView }
        // A cached view may still be attached to a page that is being disposed.
        (view.parent as? ViewGroup)?.removeView(view)
        return view
    }

    fun existingView(widgetId: Int): WidgetCardView? = views[widgetId]

    fun updateSize(view: AppWidgetHostView, widthDp: Float, heightDp: Float) {
        // The framework subtracts its default padding, which our cards don't have; add it back.
        val padding = AppWidgetHostView.getDefaultPaddingForWidget(context, view.appWidgetInfo?.provider, null)
        val density = context.resources.displayMetrics.density
        val size = SizeF(widthDp + (padding.left + padding.right) / density, heightDp + (padding.top + padding.bottom) / density)
        view.updateAppWidgetSize(Bundle(), listOf(size))
    }

    suspend fun choices(cell: CellSize): List<WidgetChoice> = withContext(Dispatchers.Default) {
        val pm = context.packageManager
        manager.installedProviders
            .filter { it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0 }
            .filter { it.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER == 0 }
            .map { info ->
                val app = runCatching { pm.getApplicationInfo(info.provider.packageName, 0).loadLabel(pm).toString() }
                    .getOrDefault(info.provider.packageName)
                WidgetChoice(info, info.loadLabel(pm), app, defaultSpan(info, cell))
            }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER, WidgetChoice::appLabel).thenBy { it.label })
    }

    fun defaultSpan(info: AppWidgetProviderInfo, cell: CellSize): Span {
        if (info.targetCellWidth > 0 && info.targetCellHeight > 0) {
            return clamp(info.targetCellWidth, info.targetCellHeight)
        }
        return spanFor(info.minWidth, info.minHeight, cell)
    }

    /** Allowed spans while resizing. A provider that isn't resizable on an axis stays at its default there. */
    fun resizeRange(widgetId: Int, cell: CellSize): Pair<Span, Span> {
        val info = infoFor(widgetId) ?: return Span() to Span(GRID_COLS, GRID_ROWS)
        val default = defaultSpan(info, cell)
        val min = spanFor(
            info.minResizeWidth.takeIf { it > 0 } ?: info.minWidth,
            info.minResizeHeight.takeIf { it > 0 } ?: info.minHeight,
            cell,
        )
        val max = Span(
            if (info.maxResizeWidth > 0) spanFor(info.maxResizeWidth, 1, cell).cols else GRID_COLS,
            if (info.maxResizeHeight > 0) spanFor(1, info.maxResizeHeight, cell).rows else GRID_ROWS,
        )
        val horizontal = info.resizeMode and AppWidgetProviderInfo.RESIZE_HORIZONTAL != 0
        val vertical = info.resizeMode and AppWidgetProviderInfo.RESIZE_VERTICAL != 0
        val low = Span(if (horizontal) min.cols else default.cols, if (vertical) min.rows else default.rows)
        return low to Span(
            (if (horizontal) max.cols else default.cols).coerceAtLeast(low.cols),
            (if (vertical) max.rows else default.rows).coerceAtLeast(low.rows),
        )
    }

    private fun spanFor(widthPx: Int, heightPx: Int, cell: CellSize): Span {
        val density = context.resources.displayMetrics.density
        return spanForDp(widthPx / density, heightPx / density, cell)
    }

    companion object {
        private const val TAG = "NovalWidgets"
        private const val HOST_ID = 0x4C55

        internal fun spanForDp(width: Float, height: Float, cell: CellSize) =
            clamp(ceil((width + cell.gapX) / cell.width).toInt(), ceil((height + cell.gapY) / cell.height).toInt())

        private fun clamp(cols: Int, rows: Int) = Span(cols.coerceIn(1, GRID_COLS), rows.coerceIn(1, GRID_ROWS))
    }
}

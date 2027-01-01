package dev.novalos.launcher.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Picture
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.UserHandle
import android.util.Log
import android.util.LruCache
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import dev.novalos.launcher.data.IconRepository
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** [surface] says what the picture still needs around it; [isIcon] marks the app-icon stand-in. */
class WidgetPreview(val image: ImageBitmap, val surface: WidgetSurface, val isIcon: Boolean = false)

/**
 * Finds a picture for every widget. Apps describe previews in three different ways depending on
 * their age, and any of them can be missing, broken or blank, so each is tried in turn, newest
 * first. The last resort is the app's icon: the picker never shows an empty space.
 */
class WidgetPreviews(private val context: Context) {
    private val manager = AppWidgetManager.getInstance(context)
    private val cache = object : LruCache<Pair<ComponentName, UserHandle>, WidgetPreview>(24 * 1024 * 1024) {
        override fun sizeOf(key: Pair<ComponentName, UserHandle>, value: WidgetPreview) = value.image.width * value.image.height * 4
    }

    fun cached(info: AppWidgetProviderInfo): WidgetPreview? = cache.get(info.provider to info.profile)

    fun clear() = cache.evictAll()

    /**
     * Call on the main thread. [card] is the widget's real size on the home screen and [box] the
     * space the preview has. [host] must be attached: clocks and lists fill in only once they are.
     */
    suspend fun load(info: AppWidgetProviderInfo, card: IntSize, box: IntSize, host: ViewGroup): WidgetPreview =
        cached(info) ?: (generated(info, card, box, host) ?: layout(info, card, box, host) ?: image(info, box) ?: icon(info))
            .also { cache.put(info.provider to info.profile, it) }

    /** Android 15+: a live-looking preview the app published itself. */
    private suspend fun generated(info: AppWidgetProviderInfo, card: IntSize, box: IntSize, host: ViewGroup): WidgetPreview? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return null
        val category = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
        if (info.generatedPreviewCategories and category == 0) return null
        val views = runCatching { manager.getWidgetPreview(info.provider, info.profile, category) }.getOrNull() ?: return null
        return render(info, views, card, box, host)
    }

    /** Android 12+: a layout filled with sample content. */
    private suspend fun layout(info: AppWidgetProviderInfo, card: IntSize, box: IntSize, host: ViewGroup): WidgetPreview? {
        if (info.previewLayout == 0) return null
        // Without RemoteViews the host view inflates the initial layout, so present the preview as that.
        return render(info.clone().apply { initialLayout = info.previewLayout }, null, card, box, host)
    }

    /** The original way: a picture. */
    private suspend fun image(info: AppWidgetProviderInfo, box: IntSize): WidgetPreview? = withContext(Dispatchers.IO) {
        val drawable = attempt(info) { info.loadPreviewImage(context, 0) } ?: return@withContext null
        attempt(info) { draw(drawable, box) }?.takeIf(::hasContent)?.let { WidgetPreview(it.asImageBitmap(), WidgetSurface.Inset) }
    }

    private suspend fun icon(info: AppWidgetProviderInfo): WidgetPreview = withContext(Dispatchers.IO) {
        val drawable = attempt(info) { context.packageManager.getApplicationIcon(info.provider.packageName) }
            ?: context.packageManager.defaultActivityIcon
        val density = context.resources.displayMetrics.density
        val bitmap = IconRepository.maskIcon(drawable, (IconRepository.ICON_DP * density).roundToInt(), density)
        WidgetPreview(bitmap.asImageBitmap(), WidgetSurface.None, isIcon = true)
    }

    internal suspend fun render(info: AppWidgetProviderInfo, views: RemoteViews?, card: IntSize, box: IntSize, host: ViewGroup): WidgetPreview? {
        val view = WidgetCardView(context)
        val bitmap = attempt(info) {
            try {
                view.setAppWidget(AppWidgetManager.INVALID_APPWIDGET_ID, info)
                view.updateAppWidget(views)
                if (view.failed) return@attempt null
                host.addView(view, FrameLayout.LayoutParams(card.width, card.height))
                view.measure(
                    MeasureSpec.makeMeasureSpec(card.width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(card.height, MeasureSpec.EXACTLY),
                )
                view.layout(0, 0, card.width, card.height)
                val scale = fit(card.width, card.height, box)
                // A Picture, unlike a plain bitmap canvas, also accepts views that show hardware bitmaps.
                val picture = Picture()
                val canvas = picture.beginRecording((card.width * scale).roundToInt().coerceAtLeast(1), (card.height * scale).roundToInt().coerceAtLeast(1))
                canvas.scale(scale, scale)
                view.draw(canvas)
                picture.endRecording()
                Bitmap.createBitmap(picture)
            } finally {
                host.removeView(view)
            }
        } ?: return null
        val good = withContext(Dispatchers.Default) { attempt(info) { hasContent(bitmap) } == true }
        return if (good) WidgetPreview(bitmap.asImageBitmap(), view.surface) else null
    }

    private fun draw(drawable: Drawable, box: IntSize): Bitmap {
        // Shapes and colours have no size of their own.
        val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: box.width
        val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: box.height
        val scale = fit(w, h, box)
        val picture = Picture()
        val outW = (w * scale).roundToInt().coerceAtLeast(1)
        val outH = (h * scale).roundToInt().coerceAtLeast(1)
        val canvas = picture.beginRecording(outW, outH)
        drawable.setBounds(0, 0, outW, outH)
        drawable.draw(canvas)
        picture.endRecording()
        return Bitmap.createBitmap(picture)
    }

    private fun fit(w: Int, h: Int, box: IntSize) = min(1f, min(box.width / w.toFloat(), box.height / h.toFloat()))

    /** One app's faulty preview must never take the launcher down. */
    private inline fun <T> attempt(info: AppWidgetProviderInfo, block: () -> T?): T? =
        try { block() } catch (e: Exception) {
            Log.w("NovalWidgets", "No preview from ${info.provider.flattenToShortString()}", e)
            null
        }

    internal companion object {
        /** False for pictures that are empty, or just a bare card whose content never arrived. */
        fun hasContent(bitmap: Bitmap): Boolean {
            val soft = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
            val pixels = IntArray(soft.width * soft.height)
            soft.getPixels(pixels, 0, soft.width, 0, 0, soft.width, soft.height)
            val visible = pixels.filter { Color.alpha(it) > 40 }
            val few = pixels.size / 500
            if (visible.size <= few) return false
            if (visible.size < pixels.size / 2) return true
            val base = visible[visible.size / 2]
            fun differs(c: Int) = abs(Color.red(c) - Color.red(base)) > 20 || abs(Color.green(c) - Color.green(base)) > 20 ||
                abs(Color.blue(c) - Color.blue(base)) > 20
            return visible.count(::differs) > few
        }
    }
}

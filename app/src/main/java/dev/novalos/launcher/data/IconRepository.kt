package dev.novalos.launcher.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Process
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.novalos.launcher.model.AppKey
import dev.novalos.launcher.ui.common.Rim
import dev.novalos.launcher.ui.common.squirclePath
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Bakes the squircle mask and lit rim into each icon once, off the main thread. Drawing an icon is then a
 * plain textured quad: no clip path, no offscreen layer, nothing that costs frame time.
 */
class IconRepository(private val context: Context, private val apps: AppRepository) {
    private val size = (ICON_DP * context.resources.displayMetrics.density).roundToInt()
    private val cache = object : LruCache<Pair<AppKey, Int>, ImageBitmap>(32 * 1024 * 1024) {
        override fun sizeOf(key: Pair<AppKey, Int>, value: ImageBitmap) = value.width * value.height * 4
    }
    private val permits = Semaphore(4)

    fun cached(key: AppKey, revision: Int): ImageBitmap? = cache.get(key to revision)

    suspend fun load(key: AppKey, revision: Int): ImageBitmap? = cached(key, revision) ?: withContext(Dispatchers.Default) {
        permits.withPermit {
            cached(key, revision) ?: render(key)?.also { cache.put(key to revision, it) }
        }
    }

    private fun render(key: AppKey): ImageBitmap? {
        val info = apps.activityInfo(key) ?: return null
        val icon = runCatching { info.getIcon(context.resources.displayMetrics.densityDpi) }.getOrNull() ?: return null
        val bitmap = maskIcon(icon, size, Rim.width.value * context.resources.displayMetrics.density)
        if (info.user == Process.myUserHandle()) return bitmap.asImageBitmap()
        val badged = context.packageManager.getUserBadgedIcon(BitmapDrawable(context.resources, bitmap), info.user)
        return draw(size) { badged.setBounds(0, 0, size, size); badged.draw(it) }.asImageBitmap()
    }

    companion object {
        const val ICON_DP = 64f

        internal fun maskIcon(icon: Drawable, size: Int, rim: Float): Bitmap = draw(size) { canvas ->
            val shape = squirclePath(size.toFloat())
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            // Paint the mask, then keep only the artwork inside it: unlike clipPath this is antialiased.
            canvas.drawPath(shape, paint)
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            canvas.saveLayer(null, paint)
            if (icon is AdaptiveIconDrawable) {
                // Layers are 108dp with the middle 72dp visible, so overdraw by a quarter per side.
                val bleed = (size * AdaptiveIconDrawable.getExtraInsetFraction()).roundToInt()
                listOfNotNull(icon.background, icon.foreground).forEach {
                    it.setBounds(-bleed, -bleed, size + bleed, size + bleed)
                    it.draw(canvas)
                }
            } else {
                // Legacy icons come in any silhouette; iOS-style, they sit on a white tile.
                canvas.drawColor(Color.WHITE)
                val inset = (size * 0.13f).roundToInt()
                icon.setBounds(inset, inset, size - inset, size - inset)
                icon.draw(canvas)
            }
            canvas.restore()
            // The same lit edge that glass and widgets have; SRC_ATOP keeps it inside the mask.
            canvas.drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = rim * 2
                shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), Rim.colors, Rim.stops, Shader.TileMode.CLAMP)
                xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
            })
        }

        private inline fun draw(size: Int, block: (Canvas) -> Unit): Bitmap =
            Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { block(Canvas(it)) }
    }
}

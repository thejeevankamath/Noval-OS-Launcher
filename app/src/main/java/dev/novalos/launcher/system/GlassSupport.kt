package dev.novalos.launcher.system

import android.content.Context
import android.view.Window
import android.view.WindowManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Whether the system currently allows wallpaper blur (battery saver and weak GPUs turn it off). */
class GlassSupport(context: Context) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val _blurEnabled = MutableStateFlow(windowManager.isCrossWindowBlurEnabled)
    val blurEnabled: StateFlow<Boolean> = _blurEnabled.asStateFlow()

    init { windowManager.addCrossWindowBlurEnabledListener { _blurEnabled.value = it } }
}

/** Blurs the wallpaper behind the launcher window. Each call is a relayout, so callers quantise. */
fun Window.setWallpaperBlur(radiusPx: Int) {
    val params = attributes
    if (params.blurBehindRadius == radiusPx) return
    params.blurBehindRadius = radiusPx
    params.flags = if (radiusPx > 0) params.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
    else params.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
    attributes = params
}

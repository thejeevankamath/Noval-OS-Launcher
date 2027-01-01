package dev.novalos.launcher.widget

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableContainer
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.RemoteViews
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** What a widget paints behind its content, which decides what the launcher has to add. */
enum class WidgetSurface {
    /** Nothing: it gets a glass card. */
    None,

    /** Its own card, smaller than the slot: left exactly as its app drew it. */
    Inset,

    /** A background reaching every edge: cut to the launcher's corners. */
    Full,
}

/**
 * Hosts a widget so it can wear the launcher's own corners. Apps round widget backgrounds by
 * different amounts, which would show as a second curve inside ours, so full-size backgrounds are
 * squared off here and the launcher clips them to the same curve as everything else.
 */
class WidgetCardView(context: Context) : AppWidgetHostView(context) {
    var surface by mutableStateOf(WidgetSurface.Full)
        private set

    /** True once the widget's layout could not be built, and the framework's error text is showing. */
    var failed = false
        private set

    override fun getErrorView(): View {
        failed = true
        return super.getErrorView()
    }

    override fun setAppWidget(appWidgetId: Int, info: AppWidgetProviderInfo?) {
        super.setAppWidget(appWidgetId, info)
        // The framework's default padding would pull the widget off the icon grid lines.
        setPadding(0, 0, 0, 0)
    }

    override fun updateAppWidget(remoteViews: RemoteViews?) {
        super.updateAppWidget(remoteViews)
        // An update that only swaps backgrounds triggers no layout pass.
        if (isLaidOut && !isLayoutRequested) fitToCard()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        fitToCard()
    }

    private fun fitToCard() {
        if (width == 0 || height == 0) return
        surface = (0 until childCount).maxOfOrNull { inspect(getChildAt(it)) } ?: WidgetSurface.None
    }

    private fun inspect(view: View): WidgetSurface {
        if (view.visibility != VISIBLE || !view.covers(INSET_SHARE)) return WidgetSurface.None
        val full = view.covers(FULL_SHARE)
        // Rounding set from code rather than by the background drawable.
        if (full) view.clipToOutline = false
        val painted = view.background?.let { paints(it, squareOff = full, view) } == true ||
            view is ImageView && view.drawable != null
        val own = if (!painted) WidgetSurface.None else if (full) WidgetSurface.Full else WidgetSurface.Inset
        if (view !is ViewGroup) return own
        return (0 until view.childCount).maxOfOrNull { inspect(view.getChildAt(it)) }?.let { maxOf(it, own) } ?: own
    }

    private fun View.covers(share: Float) =
        width >= this@WidgetCardView.width * share && height >= this@WidgetCardView.height * share

    /** True if [drawable] is a visible card. Ovals, touch ripples and clear fills are not. */
    private fun paints(drawable: Drawable, squareOff: Boolean, view: View): Boolean = when (drawable) {
        is ColorDrawable -> Color.alpha(drawable.color) > 0
        is GradientDrawable -> {
            val card = drawable.shape == GradientDrawable.RECTANGLE && drawable.alpha > 0 &&
                (drawable.color == null || Color.alpha(drawable.color!!.getColorForState(view.drawableState, 0)) > 0)
            // mutate() first: drawables share state with every other view using the resource.
            if (card && squareOff) (drawable.mutate() as GradientDrawable).cornerRadius = 0f
            card
        }
        is LayerDrawable -> (0 until drawable.numberOfLayers)
            .filterNot { drawable is RippleDrawable && drawable.getId(it) == android.R.id.mask }
            .map { paints(drawable.getDrawable(it), squareOff, view) }.any { it }
        is DrawableWrapper -> drawable.drawable?.let { paints(it, squareOff, view) } == true
        is DrawableContainer -> drawable.current.let { it !== drawable && paints(it, squareOff, view) }
        else -> true
    }

    private companion object {
        const val FULL_SHARE = 0.95f
        const val INSET_SHARE = 0.8f
    }
}

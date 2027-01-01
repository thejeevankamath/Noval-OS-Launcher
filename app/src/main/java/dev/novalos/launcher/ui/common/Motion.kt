package dev.novalos.launcher.ui.common

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring

/**
 * Every animation is a spring, and every one is driven by an Animatable, so retargeting
 * mid-flight keeps the current value and velocity. The tuning starts from the constants recovered
 * from the reference launcher (see docs/ANALYSIS.md), loosened slightly for an iOS-like settle.
 */
object Motion {
    /** Home content receding when an app opens. Reference window spring: 0.96 / 260. */
    fun <T> launch(): SpringSpec<T> = spring(0.96f, 260f)

    /** Home content returning. Reference rect-centre spring: 0.82 / 140, stiffened as the travel is short. */
    fun <T> home(): SpringSpec<T> = spring(0.78f, 220f)

    /** Folders, categories, search and sheets. Reference shrink spring: 0.75 / 200. */
    fun <T> overlay(): SpringSpec<T> = spring(0.84f, 320f)

    /** Icons making room. Reference reorder springs: 0.67 / 225 and 0.99 / 360. */
    fun <T> reflow(): SpringSpec<T> = spring(0.78f, 360f)

    /** A dragged icon landing in its slot. */
    fun <T> drop(): SpringSpec<T> = spring(0.74f, 380f)

    /** Press feedback and badges. */
    fun <T> snappy(): SpringSpec<T> = spring(0.7f, Spring.StiffnessMediumLow * 2)

    /** Reference homeScale on launch. */
    const val LAUNCH_SCALE = 0.85f
}

package dev.novalos.launcher

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageInfo
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Process
import android.os.UserHandle
import android.view.View
import androidx.test.core.app.ApplicationProvider
import dev.novalos.launcher.model.AppKey
import java.io.File
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers

/** Installs fake apps into Robolectric's package manager and LauncherApps. */
object LauncherHarness {
    val names = listOf(
        "Phone", "Messages", "Chrome", "Camera", "Calendar", "Photos", "Maps", "Weather", "Notes", "Music",
        "Clock", "Mail", "YouTube", "Spotify", "Netflix", "Wallet", "Health", "Books", "Podcasts", "Drive",
        "Slack", "Telegram", "Chess Game", "Files", "Translate", "Amazon Shop", "Uber", "Calculator", "Reddit", "News",
    )

    fun key(name: String) = AppKey("com.test." + name.lowercase().replace(" ", ""), "com.test.Main")

    fun install(app: Context = ApplicationProvider.getApplicationContext()) {
        val pm = shadowOf(app.packageManager)
        val launcherApps = shadowOf(app.getSystemService(LauncherApps::class.java))
        names.forEachIndexed { i, name ->
            val key = key(name)
            val appInfo = ApplicationInfo().apply {
                packageName = key.packageName; nonLocalizedLabel = name; category = -1; flags = ApplicationInfo.FLAG_INSTALLED
            }
            val activity = ActivityInfo().apply {
                packageName = key.packageName; this.name = key.className; nonLocalizedLabel = name; applicationInfo = appInfo
            }
            pm.installPackage(PackageInfo().apply {
                packageName = key.packageName; applicationInfo = appInfo; activities = arrayOf(activity); firstInstallTime = i * 1000L
            })
            pm.addActivityIcon(ComponentName(key.packageName, key.className), icon(i, name))
            defaultFor(name)?.let { intent ->
                pm.addResolveInfoForIntent(intent, ResolveInfo().apply { activityInfo = activity })
            }
            launcherApps.addActivity(Process.myUserHandle(), launcherActivity(app, activity))
        }
    }

    fun installWidget(app: Context, label: String = "Test Widget", pkg: String = "com.test.clock", change: AppWidgetProviderInfo.() -> Unit = {}) {
        val name = ComponentName(pkg, "com.test." + label.replace(" ", ""))
        val receiver = ActivityInfo().apply {
            packageName = name.packageName; this.name = name.className; nonLocalizedLabel = label
            applicationInfo = app.packageManager.getApplicationInfo(name.packageName, 0)
        }
        val info = AppWidgetProviderInfo().apply {
            provider = name
            initialLayout = android.R.layout.simple_list_item_1
            targetCellWidth = 2; targetCellHeight = 2
            minWidth = 300; minHeight = 300; minResizeWidth = 150; minResizeHeight = 150
            resizeMode = AppWidgetProviderInfo.RESIZE_BOTH
            widgetCategory = AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
        }
        ReflectionHelpers.setField(info, "providerInfo", receiver)
        @Suppress("DEPRECATION") run { info.label = label }
        info.change()
        shadowOf(AppWidgetManager.getInstance(app)).apply { addInstalledProvider(info); setAllowedToBindAppWidgets(true) }
    }

    private fun defaultFor(name: String): Intent? = when (name) {
        "Phone" -> Intent(Intent.ACTION_DIAL)
        "Messages" -> Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))
        "Chrome" -> Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
        "Camera" -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        else -> null
    }

    /** LauncherActivityInfo has no public constructor. Signatures are those of API 36. */
    private fun launcherActivity(context: Context, info: ActivityInfo): LauncherActivityInfo {
        val statesClass = Class.forName("android.content.pm.IncrementalStatesInfo")
        val states = statesClass.getConstructor(Boolean::class.java, Float::class.java, Long::class.java).newInstance(false, 1f, 0L)
        val internalClass = Class.forName("android.content.pm.LauncherActivityInfoInternal")
        val internal = internalClass
            .getConstructor(ActivityInfo::class.java, statesClass, UserHandle::class.java, Boolean::class.java)
            .newInstance(info, states, Process.myUserHandle(), false)
        return LauncherActivityInfo::class.java.getDeclaredConstructor(Context::class.java, internalClass)
            .apply { isAccessible = true }.newInstance(context, internal)
    }

    /** A colourful adaptive icon with the first letter's worth of variety; one in six is a legacy icon. */
    private fun icon(i: Int, name: String): Drawable {
        val hue = i * 47f % 360
        val back = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(hsv(hue, 0.55f, 1f), hsv(hue + 20, 0.9f, 0.75f)))
        val mark = GradientDrawable().apply {
            setColor(Color.WHITE); shape = if (i % 2 == 0) GradientDrawable.OVAL else GradientDrawable.RECTANGLE; cornerRadius = 20f
        }
        if (name.hashCode() % 6 == 0) return back.apply { shape = GradientDrawable.OVAL }
        return AdaptiveIconDrawable(back, LayerDrawable(arrayOf(mark)).apply { setLayerInset(0, 60, 60, 60, 60) })
    }

    private fun hsv(h: Float, s: Float, v: Float) = Color.HSVToColor(floatArrayOf(h % 360, s, v))

    /** Stands in for the wallpaper, which the real system draws behind our window. */
    fun wallpaper(): Drawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(0xFF12205C.toInt(), 0xFF6A3FA0.toInt(), 0xFFE0708A.toInt(), 0xFFF6B26B.toInt()),
    )

    fun save(view: View, name: String): Bitmap {
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val dir = File(System.getProperty("novalos.screenshots")!!).apply { mkdirs() }
        view.draw(android.graphics.Canvas(bitmap))
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bitmap
    }
}

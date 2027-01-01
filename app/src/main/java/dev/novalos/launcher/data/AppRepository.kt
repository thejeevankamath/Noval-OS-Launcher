package dev.novalos.launcher.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.os.UserManager
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import dev.novalos.launcher.model.AppKey
import java.text.Collator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AppInfo(
    val key: AppKey,
    val label: String,
    val installedAt: Long,
)

/** Live list of launchable activities for every unlocked profile. Null until first loaded. */
class AppRepository(private val context: Context, scope: CoroutineScope) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)

    private val _apps = MutableStateFlow<List<AppInfo>?>(null)
    val apps: StateFlow<List<AppInfo>?> = _apps.asStateFlow()

    /** Bumped whenever packages change so cached icons can be refreshed. */
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private val reload = Channel<Unit>(Channel.CONFLATED)

    init {
        launcherApps.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageAdded(packageName: String, user: UserHandle) = changed()
            override fun onPackageRemoved(packageName: String, user: UserHandle) = changed()
            override fun onPackageChanged(packageName: String, user: UserHandle) = changed()
            override fun onPackagesAvailable(packages: Array<String>, user: UserHandle, replacing: Boolean) = changed()
            override fun onPackagesUnavailable(packages: Array<String>, user: UserHandle, replacing: Boolean) = changed()
        }, Handler(Looper.getMainLooper()))
        scope.launch {
            for (request in reload) {
                _apps.value = query()
                _revision.value++
            }
        }
        reload.trySend(Unit)
    }

    private fun changed() { reload.trySend(Unit) }

    private fun query(): List<AppInfo> {
        val collator = Collator.getInstance()
        return launcherApps.profiles
            .flatMap { user -> launcherApps.getActivityList(null, user) }
            .map { info ->
                AppInfo(
                    key = info.key(),
                    label = info.label.toString().trim(),
                    installedAt = info.firstInstallTime,
                )
            }
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    private fun LauncherActivityInfo.key() =
        AppKey(componentName.packageName, componentName.className, userManager.getSerialNumberForUser(user))

    fun userOf(key: AppKey): UserHandle? = userManager.getUserForSerialNumber(key.userSerial)

    /**
     * True when the package is really gone, as opposed to temporarily unavailable (paused work
     * profile, app being updated, unmounted storage). Only the former may prune the home screen.
     */
    fun isUninstalled(key: AppKey): Boolean {
        val user = userOf(key) ?: return true
        if (userManager.isQuietModeEnabled(user) || !userManager.isUserUnlocked(user)) return false
        return runCatching {
            launcherApps.getApplicationInfo(key.packageName, android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES, user)
        }.isFailure
    }

    fun activityInfo(key: AppKey): LauncherActivityInfo? {
        val user = userOf(key) ?: return null
        return runCatching { launcherApps.getActivityList(key.packageName, user) }.getOrNull()
            ?.firstOrNull { it.componentName.className == key.className }
    }

    fun launch(key: AppKey, bounds: Rect?, options: Bundle?): Boolean {
        val user = userOf(key) ?: return false
        return runCatching {
            launcherApps.startMainActivity(ComponentName(key.packageName, key.className), user, bounds, options)
        }.onFailure { Log.w("NovalOS", "Could not launch ${key.packageName}", it) }.isSuccess
    }

    fun showDetails(key: AppKey) {
        val user = userOf(key) ?: return
        runCatching { launcherApps.startAppDetailsActivity(ComponentName(key.packageName, key.className), user, null, null) }
            .onFailure { Log.w("NovalOS", "No details page for ${key.packageName}", it) }
    }

    fun requestUninstall(key: AppKey) {
        val intent = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", key.packageName, null))
            .putExtra(Intent.EXTRA_USER, userOf(key))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }.onFailure { Log.w("NovalOS", "Could not request uninstall", it) }
    }

    /** Phone, messages, browser and camera, whichever of them exist, for the initial dock. */
    fun defaultDock(all: List<AppInfo>): List<AppInfo> {
        val pm = context.packageManager
        return listOf(
            Intent(Intent.ACTION_DIAL),
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
            Intent(Settings.ACTION_SETTINGS),
        ).mapNotNull { intent ->
            val target = pm.resolveActivity(intent, 0)?.activityInfo ?: return@mapNotNull null
            // Prefer the exact activity: Phone and Contacts often share one package.
            all.firstOrNull { it.key.packageName == target.packageName && it.key.className == target.name }
                ?: all.firstOrNull { it.key.packageName == target.packageName }
        }.distinct().take(4)
    }
}

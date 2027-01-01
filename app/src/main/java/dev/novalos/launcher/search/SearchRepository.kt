package dev.novalos.launcher.search

import android.Manifest
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.net.Uri
import android.os.Process
import android.provider.ContactsContract.Contacts
import android.provider.Settings
import android.widget.Toast
import dev.novalos.launcher.data.AppInfo
import dev.novalos.launcher.data.AppRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface SearchHit {
    val key: String
    val title: String

    data class Shortcut(val info: ShortcutInfo, override val title: String, val appLabel: String) : SearchHit {
        override val key get() = "shortcut:${info.`package`}:${info.id}"
    }

    data class Contact(val uri: Uri, override val title: String) : SearchHit {
        override val key get() = "contact:$uri"
    }

    data class Setting(val action: String, override val title: String) : SearchHit {
        override val key get() = "setting:$action"
    }
}

data class SearchResults(
    val query: String = "",
    val apps: List<AppInfo> = emptyList(),
    val hits: List<SearchHit> = emptyList(),
)

/** Everything is matched on the device. Web and store searches are handed to other apps only on tap. */
class SearchRepository(private val context: Context, private val apps: AppRepository) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)

    suspend fun search(query: String, includeContacts: Boolean): SearchResults = withContext(Dispatchers.Default) {
        val all = apps.apps.value.orEmpty()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return@withContext SearchResults("", all.sortedByDescending { it.installedAt }.take(8))
        }
        val matched = rank(trimmed, all) { it.label }.take(8)
        val settings = rank(trimmed, settingsPages) { it.title }.take(3)
        SearchResults(trimmed, matched, shortcuts(trimmed, all, matched) + settings + contacts(trimmed, includeContacts))
    }

    private fun <T> rank(query: String, items: List<T>, label: (T) -> String): List<T> =
        items.map { it to SearchRanker.score(query, label(it)) }.filter { it.second > 0 }
            .sortedByDescending { it.second }.map { it.first }

    private fun shortcuts(query: String, all: List<AppInfo>, matched: List<AppInfo>): List<SearchHit> {
        // Only the default home app may read shortcuts.
        if (!launcherApps.hasShortcutHostPermission()) return emptyList()
        val labels = all.associate { it.key.packageName to it.label }
        val topApps = matched.take(2).map { it.key.packageName }.toSet()
        val request = LauncherApps.ShortcutQuery().setQueryFlags(
            LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC,
        )
        val found = runCatching { launcherApps.getShortcuts(request, Process.myUserHandle()) }.getOrNull().orEmpty()
            .filter { it.isEnabled }
            .mapNotNull { info ->
                val title = info.shortLabel?.toString() ?: return@mapNotNull null
                SearchHit.Shortcut(info, title, labels[info.`package`] ?: return@mapNotNull null)
            }
        val direct = rank(query, found) { it.title }
        return (direct + found.filter { it.info.`package` in topApps }).distinctBy { it.key }.take(5)
    }

    private fun contacts(query: String, enabled: Boolean): List<SearchHit> {
        if (!enabled || query.length < 2) return emptyList()
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val uri = Uri.withAppendedPath(Contacts.CONTENT_FILTER_URI, Uri.encode(query))
        val columns = arrayOf(Contacts._ID, Contacts.LOOKUP_KEY, Contacts.DISPLAY_NAME_PRIMARY)
        return runCatching {
            context.contentResolver.query(uri, columns, null, null, null)?.use { c ->
                buildList {
                    while (size < 4 && c.moveToNext()) {
                        add(SearchHit.Contact(Contacts.getLookupUri(c.getLong(0), c.getString(1)), c.getString(2) ?: continue))
                    }
                }
            }
        }.getOrNull().orEmpty()
    }

    fun open(hit: SearchHit) = when (hit) {
        is SearchHit.Shortcut -> attempt { launcherApps.startShortcut(hit.info, null, null) }
        is SearchHit.Contact -> attempt { start(Intent(Intent.ACTION_VIEW, hit.uri)) }
        is SearchHit.Setting -> attempt { start(Intent(hit.action)) }
    }

    fun searchWeb(query: String) = attempt {
        try {
            start(Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, query))
        } catch (_: ActivityNotFoundException) {
            val url = Uri.parse("https://duckduckgo.com/").buildUpon().appendQueryParameter("q", query).build()
            start(Intent(Intent.ACTION_VIEW, url))
        }
    }

    fun searchStore(query: String) = attempt {
        start(Intent(Intent.ACTION_VIEW, Uri.parse("market://search").buildUpon().appendQueryParameter("q", query).build()))
    }

    private fun start(intent: Intent) = context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    private inline fun attempt(block: () -> Unit) {
        runCatching(block).onFailure { Toast.makeText(context, "No app can open this", Toast.LENGTH_SHORT).show() }
    }

    private companion object {
        val settingsPages = listOf(
            SearchHit.Setting(Settings.ACTION_WIFI_SETTINGS, "Wi-Fi"),
            SearchHit.Setting(Settings.ACTION_BLUETOOTH_SETTINGS, "Bluetooth"),
            SearchHit.Setting(Settings.ACTION_DISPLAY_SETTINGS, "Display & Brightness"),
            SearchHit.Setting(Settings.ACTION_SOUND_SETTINGS, "Sound & Vibration"),
            SearchHit.Setting(Intent.ACTION_POWER_USAGE_SUMMARY, "Battery"),
            SearchHit.Setting(Settings.ACTION_INTERNAL_STORAGE_SETTINGS, "Storage"),
            SearchHit.Setting(Settings.ACTION_APPLICATION_SETTINGS, "Apps"),
            SearchHit.Setting(Settings.ACTION_LOCATION_SOURCE_SETTINGS, "Location"),
            SearchHit.Setting(Settings.ACTION_SECURITY_SETTINGS, "Security"),
            SearchHit.Setting(Settings.ACTION_PRIVACY_SETTINGS, "Privacy"),
            SearchHit.Setting(Settings.ACTION_ACCESSIBILITY_SETTINGS, "Accessibility"),
            SearchHit.Setting(Settings.ACTION_DATE_SETTINGS, "Date & Time"),
            SearchHit.Setting(Settings.ACTION_LOCALE_SETTINGS, "Language"),
            SearchHit.Setting(Settings.ACTION_AIRPLANE_MODE_SETTINGS, "Airplane Mode"),
            SearchHit.Setting(Settings.ACTION_HOME_SETTINGS, "Default Home App"),
            SearchHit.Setting(Settings.ACTION_SETTINGS, "Settings"),
        )
    }
}

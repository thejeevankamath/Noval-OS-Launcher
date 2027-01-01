package dev.novalos.launcher.ui.settings

import android.Manifest
import android.app.role.RoleManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.novalos.launcher.NovalApp
import dev.novalos.launcher.model.LauncherSettings
import dev.novalos.launcher.ui.common.Corners
import dev.novalos.launcher.ui.common.Label
import dev.novalos.launcher.ui.common.LocalPalette
import dev.novalos.launcher.ui.common.Motion
import dev.novalos.launcher.ui.common.NovalTheme
import kotlinx.coroutines.launch

class SettingsActivity : ComponentActivity() {
    private val roles by lazy { getSystemService(RoleManager::class.java) }
    private var isDefault by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as NovalApp
        setContent {
            val settings by app.store.settings.collectAsStateWithLifecycle(LauncherSettings())
            val systemBlur by app.glass.blurEnabled.collectAsStateWithLifecycle()
            val scope = rememberCoroutineScope()
            val save = { change: (LauncherSettings) -> LauncherSettings -> scope.launch { app.store.updateSettings(change) }; Unit }
            val contacts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                save { it.copy(searchContacts = granted) }
            }
            val role = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refreshRole() }
            NovalTheme(reduceGlass = true) {
                SettingsScreen(
                    settings, systemBlur, isDefault, save,
                    onContacts = { on -> if (on) contacts.launch(Manifest.permission.READ_CONTACTS) else save { it.copy(searchContacts = false) } },
                    onMakeDefault = {
                        if (isDefault || !roles.isRoleAvailable(RoleManager.ROLE_HOME)) startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
                        else role.launch(roles.createRequestRoleIntent(RoleManager.ROLE_HOME))
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshRole()
    }

    private fun refreshRole() { isDefault = roles.isRoleHeld(RoleManager.ROLE_HOME) }
}

@Composable
internal fun SettingsScreen(
    settings: LauncherSettings,
    systemBlur: Boolean,
    isDefault: Boolean,
    save: ((LauncherSettings) -> LauncherSettings) -> Unit,
    onContacts: (Boolean) -> Unit,
    onMakeDefault: () -> Unit,
) {
    val palette = LocalPalette.current
    Column(
        Modifier.fillMaxSize().background(if (palette.dark) Color.Black else palette.solid)
            .verticalScroll(rememberScrollState()).systemBarsPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Label("Noval OS Launcher", Modifier.padding(start = 8.dp, top = 24.dp, bottom = 8.dp), size = 34.sp, weight = FontWeight.Bold)
        Group {
            ToggleRow("Reduce Glass", settings.reduceGlass) { on -> save { it.copy(reduceGlass = on) } }
        }
        Footnote(
            if (systemBlur) "Turns off all live blur and translucency. Recommended on slower devices."
            else "Turns off all live blur and translucency. Android has wallpaper blur switched off right now, usually because of Battery Saver or the GPU.",
        )
        Group {
            ToggleRow("App Names on Home Screen", settings.showLabels) { on -> save { it.copy(showLabels = on) } }
            ToggleRow("Contacts in Search", settings.searchContacts, onContacts)
        }
        Footnote("Search runs entirely on this device. Noval OS Launcher has no internet permission, ads or analytics.")
        Group {
            Row(Modifier.fillMaxWidth().clickable(onClick = onMakeDefault).padding(16.dp), Arrangement.SpaceBetween) {
                Label(if (isDefault) "Change Default Home App" else "Set as Default Home App", color = palette.accent)
            }
        }
        Footnote("Noval OS Launcher must be the default home app for the Home button and app shortcuts in Search to work.")
    }
}

@Composable
private fun Group(content: @Composable () -> Unit) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxWidth().clip(Corners.card).background(if (palette.dark) palette.solid else Color.White)) { content() }
}

@Composable
private fun Footnote(text: String) {
    Label(text, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), color = LocalPalette.current.secondary, size = 13.sp, maxLines = 4)
}

@Composable
private fun ToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val knob by animateFloatAsState(if (checked) 1f else 0f, Motion.snappy(), label = "toggle")
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(horizontal = 16.dp, vertical = 11.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Label(title, Modifier.weight(1f))
        Box(
            Modifier.size(52.dp, 31.dp)
                .background(lerp(Color(0x55787880), Color(0xFF34C759), knob.coerceIn(0f, 1f)), CircleShape).padding(2.dp),
        ) {
            Box(Modifier.offset(x = 21.dp * knob.coerceIn(0f, 1f)).size(27.dp).background(Color.White, CircleShape))
        }
    }
}

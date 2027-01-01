package dev.novalos.launcher.data

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStore
import dev.novalos.launcher.model.HomeLayout
import dev.novalos.launcher.model.LauncherSettings
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

private val json = Json { ignoreUnknownKeys = true }

private class JsonSerializer<T>(override val defaultValue: T, private val serializer: KSerializer<T>) : Serializer<T> {
    override suspend fun readFrom(input: InputStream): T = try {
        json.decodeFromString(serializer, input.readBytes().decodeToString())
    } catch (e: SerializationException) {
        throw CorruptionException("Unreadable launcher data", e)
    }

    override suspend fun writeTo(t: T, output: OutputStream) = withContext(Dispatchers.IO) {
        output.write(json.encodeToString(serializer, t).encodeToByteArray())
    }
}

private val Context.layoutStore: DataStore<HomeLayout> by dataStore(
    "layout.json",
    JsonSerializer(HomeLayout(), HomeLayout.serializer()),
    ReplaceFileCorruptionHandler { HomeLayout() },
)

private val Context.settingsStore: DataStore<LauncherSettings> by dataStore(
    "settings.json",
    JsonSerializer(LauncherSettings(), LauncherSettings.serializer()),
    ReplaceFileCorruptionHandler { LauncherSettings() },
)

/** Atomic on-device persistence for the layout and the settings. */
class LauncherStore(private val context: Context) {
    val layout: Flow<HomeLayout> get() = context.layoutStore.data
    val settings: Flow<LauncherSettings> get() = context.settingsStore.data

    suspend fun saveLayout(layout: HomeLayout) { context.layoutStore.updateData { layout } }
    suspend fun updateSettings(change: (LauncherSettings) -> LauncherSettings) {
        context.settingsStore.updateData { change(it) }
    }
}

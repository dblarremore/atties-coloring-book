package com.hayesbh.averyscoloringbook.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

enum class DefaultDrawingTool {
    BRUSH,
    FILL,
    ERASER,
}

enum class DefaultDrawingEffect {
    SOLID,
    LINEAR_GRADIENT,
    SPARKLE,
    RADIAL_GRADIENT,
}

data class AppSettings(
    val strictMode: Boolean = true,
    val soundEnabled: Boolean = false,
    val immersiveMode: Boolean = false,
    val defaultTool: DefaultDrawingTool = DefaultDrawingTool.BRUSH,
    val defaultEffect: DefaultDrawingEffect = DefaultDrawingEffect.SOLID,
)

private val Context.coloringSettingsDataStore by preferencesDataStore(
    name = "coloring_settings",
)

class SettingsRepository internal constructor(
    private val dataStore: DataStore<Preferences>,
) {
    val settings: Flow<AppSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { preferences ->
            AppSettings(
                strictMode = preferences[STRICT_MODE] ?: true,
                soundEnabled = preferences[SOUND_ENABLED] ?: false,
                immersiveMode = preferences[IMMERSIVE_MODE] ?: false,
                defaultTool = preferences[DEFAULT_TOOL].toEnumOrDefault(
                    DefaultDrawingTool.BRUSH,
                ),
                defaultEffect = preferences[DEFAULT_EFFECT].toEnumOrDefault(
                    DefaultDrawingEffect.SOLID,
                ),
            )
        }

    suspend fun setStrictMode(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[STRICT_MODE] = enabled
        }
    }

    suspend fun setSoundEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[SOUND_ENABLED] = enabled
        }
    }

    suspend fun setImmersiveMode(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[IMMERSIVE_MODE] = enabled
        }
    }

    suspend fun setDefaultTool(tool: DefaultDrawingTool) {
        dataStore.edit { preferences ->
            preferences[DEFAULT_TOOL] = tool.name
        }
    }

    suspend fun setDefaultEffect(effect: DefaultDrawingEffect) {
        dataStore.edit { preferences ->
            preferences[DEFAULT_EFFECT] = effect.name
        }
    }

    suspend fun replaceAll(settings: AppSettings) {
        dataStore.edit { preferences ->
            preferences[STRICT_MODE] = settings.strictMode
            preferences[SOUND_ENABLED] = settings.soundEnabled
            preferences[IMMERSIVE_MODE] = settings.immersiveMode
            preferences[DEFAULT_TOOL] = settings.defaultTool.name
            preferences[DEFAULT_EFFECT] = settings.defaultEffect.name
        }
    }

    companion object {
        private val STRICT_MODE = booleanPreferencesKey("strict_mode")
        private val SOUND_ENABLED = booleanPreferencesKey("sound_enabled")
        private val IMMERSIVE_MODE = booleanPreferencesKey("immersive_mode")
        private val DEFAULT_TOOL = stringPreferencesKey("default_tool")
        private val DEFAULT_EFFECT = stringPreferencesKey("default_effect")

        @Volatile
        private var instance: SettingsRepository? = null

        fun from(context: Context): SettingsRepository =
            instance ?: synchronized(this) {
                instance ?: SettingsRepository(
                    context.applicationContext.coloringSettingsDataStore,
                ).also { instance = it }
            }
    }
}

private inline fun <reified T : Enum<T>> String?.toEnumOrDefault(default: T): T =
    this
        ?.let { storedValue ->
            enumValues<T>().firstOrNull { value -> value.name == storedValue }
        }
        ?: default

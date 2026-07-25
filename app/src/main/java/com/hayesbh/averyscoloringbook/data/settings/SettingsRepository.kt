package com.hayesbh.averyscoloringbook.data.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

data class AppSettings(
    val strictMode: Boolean = true,
)

private val Context.coloringSettingsDataStore by preferencesDataStore(
    name = "coloring_settings",
)

class SettingsRepository private constructor(
    private val applicationContext: Context,
) {
    val settings: Flow<AppSettings> = applicationContext.coloringSettingsDataStore.data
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
            )
        }

    suspend fun setStrictMode(enabled: Boolean) {
        applicationContext.coloringSettingsDataStore.edit { preferences ->
            preferences[STRICT_MODE] = enabled
        }
    }

    companion object {
        private val STRICT_MODE = booleanPreferencesKey("strict_mode")

        @Volatile
        private var instance: SettingsRepository? = null

        fun from(context: Context): SettingsRepository =
            instance ?: synchronized(this) {
                instance ?: SettingsRepository(
                    context.applicationContext,
                ).also { instance = it }
            }
    }
}


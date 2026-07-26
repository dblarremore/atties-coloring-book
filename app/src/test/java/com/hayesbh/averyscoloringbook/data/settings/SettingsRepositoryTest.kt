package com.hayesbh.averyscoloringbook.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsRepositoryTest {
    @Test
    fun absentPreferencesUseSafeDefaults() = runBlocking {
        val repository = SettingsRepository(InMemoryPreferencesDataStore())

        assertEquals(AppSettings(), repository.settings.first())
    }

    @Test
    fun everyParentPreferencePersists() = runBlocking {
        val repository = SettingsRepository(InMemoryPreferencesDataStore())

        repository.setStrictMode(false)
        repository.setSoundEnabled(true)
        repository.setImmersiveMode(true)
        repository.setDefaultTool(DefaultDrawingTool.FILL)
        repository.setDefaultEffect(DefaultDrawingEffect.SPARKLE)

        assertEquals(
            AppSettings(
                strictMode = false,
                soundEnabled = true,
                immersiveMode = true,
                defaultTool = DefaultDrawingTool.FILL,
                defaultEffect = DefaultDrawingEffect.SPARKLE,
            ),
            repository.settings.first(),
        )
    }

    @Test
    fun unknownEnumValuesFallBackWithoutCrashing() = runBlocking {
        val dataStore = InMemoryPreferencesDataStore(
            preferencesOf(
                stringPreferencesKey("default_tool") to "AIRBRUSH",
                stringPreferencesKey("default_effect") to "RAINBOW",
            ),
        )

        assertEquals(
            AppSettings(),
            SettingsRepository(dataStore).settings.first(),
        )
    }

    @Test
    fun restoreReplacesAllPreferencesAtomically() = runBlocking {
        val repository = SettingsRepository(InMemoryPreferencesDataStore())
        repository.setStrictMode(false)
        repository.setDefaultTool(DefaultDrawingTool.ERASER)
        val restored = AppSettings(
            strictMode = true,
            soundEnabled = true,
            immersiveMode = true,
            defaultTool = DefaultDrawingTool.FILL,
            defaultEffect = DefaultDrawingEffect.RADIAL_GRADIENT,
        )

        repository.replaceAll(restored)

        assertEquals(restored, repository.settings.first())
    }
}

private class InMemoryPreferencesDataStore(
    initialPreferences: Preferences = emptyPreferences(),
) : DataStore<Preferences> {
    private val state = MutableStateFlow(initialPreferences)

    override val data: Flow<Preferences> = state

    override suspend fun updateData(
        transform: suspend (t: Preferences) -> Preferences,
    ): Preferences {
        val updated = transform(state.value)
        state.value = updated
        return updated
    }
}

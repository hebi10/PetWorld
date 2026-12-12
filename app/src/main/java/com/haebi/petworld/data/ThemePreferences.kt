package com.haebi.petworld.data

import android.content.Context
import com.haebi.petworld.data.account.LocalAccountScope
import com.haebi.petworld.data.account.selectedPetPreferenceKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.haebi.petworld.data.backup.PetWorldMutationGate
import kotlinx.coroutines.sync.withLock
import com.haebi.petworld.ui.theme.ThemeMode
import kotlinx.coroutines.flow.map

private val Context.petWorldDataStore by preferencesDataStore(name = "petworld_settings")

class ThemePreferences(
    private val context: Context,
    private val scope: LocalAccountScope = LocalAccountScope.Guest,
) {
    private val themeModeKey = stringPreferencesKey("theme_mode")
    private val selectedPetKey = stringPreferencesKey(scope.selectedPetPreferenceKey)

    private val lastBackupKey = longPreferencesKey("last_successful_local_export")
    val lastBackupMillis = context.petWorldDataStore.data.map { it[lastBackupKey] }

    suspend fun markBackupCreated() {
        context.petWorldDataStore.edit { it[lastBackupKey] = System.currentTimeMillis() }
    }

    val themeMode = context.petWorldDataStore.data.map { preferences ->
        ThemeMode.fromStoredValue(preferences[themeModeKey])
    }

    val selectedPetId = context.petWorldDataStore.data.map { preferences ->
        preferences[selectedPetKey]
    }

    suspend fun setThemeMode(mode: ThemeMode) = PetWorldMutationGate.mutex.withLock {
        applyThemeWithoutGate(mode)
    }

    private suspend fun applyThemeWithoutGate(mode: ThemeMode) {
        context.petWorldDataStore.edit { preferences -> preferences[themeModeKey] = mode.name }
    }

    suspend fun selectPet(id: String?) = PetWorldMutationGate.mutex.withLock {
        context.petWorldDataStore.edit { preferences ->
            if (id == null) preferences.remove(selectedPetKey)
            else preferences[selectedPetKey] = id
        }
    }

    /** Called only while the global mutation gate is already held.
     * Keep the global appearance preference and all other accounts unchanged.
     */
    internal suspend fun clearAccountSelectionUnderGate() {
        check(scope is LocalAccountScope.SignedIn)
        context.petWorldDataStore.edit { it.remove(selectedPetKey) }
    }

    /** Called only while the global mutation gate is already held. */
    suspend fun applyRestoredSettings(mode: ThemeMode, id: String?) {
        context.petWorldDataStore.edit { preferences ->
            preferences[themeModeKey] = mode.name
            if (id == null) preferences.remove(selectedPetKey)
            else preferences[selectedPetKey] = id
        }
    }
}

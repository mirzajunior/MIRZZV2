package com.example.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.themeDataStore by preferencesDataStore(name = "karya_preferences")

data class LocalSessionProfile(
    val active: Boolean = false,
    val displayName: String = "",
    val email: String = ""
)

class ThemePreferences(private val context: Context) {
    private val themeKey = stringPreferencesKey("theme_preference")
    private val localActiveKey = booleanPreferencesKey("local_session_active")
    private val localNameKey = stringPreferencesKey("local_session_name")
    private val localEmailKey = stringPreferencesKey("local_session_email")

    val themePreference: Flow<ThemePreference> = context.themeDataStore.data.map { prefs ->
        when (prefs[themeKey]) {
            ThemePreference.LIGHT.name -> ThemePreference.LIGHT
            ThemePreference.DARK.name -> ThemePreference.DARK
            else -> ThemePreference.SYSTEM
        }
    }

    val localSession: Flow<LocalSessionProfile> = context.themeDataStore.data.map { prefs ->
        LocalSessionProfile(
            active = prefs[localActiveKey] == true,
            displayName = prefs[localNameKey].orEmpty(),
            email = prefs[localEmailKey].orEmpty()
        )
    }

    suspend fun setThemePreference(preference: ThemePreference) {
        context.themeDataStore.edit { prefs ->
            prefs[themeKey] = preference.name
        }
    }

    suspend fun setLocalSession(displayName: String, email: String) {
        context.themeDataStore.edit { prefs ->
            prefs[localActiveKey] = true
            prefs[localNameKey] = displayName.trim()
            prefs[localEmailKey] = email.trim()
        }
    }

    suspend fun clearLocalSession() {
        context.themeDataStore.edit { prefs ->
            prefs[localActiveKey] = false
            prefs.remove(localNameKey)
            prefs.remove(localEmailKey)
        }
    }
}

package com.example.blackhat.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.blackhat.model.AppLanguage
import com.example.blackhat.model.AppSettings
import com.example.blackhat.model.AppThemeMode
import com.example.blackhat.model.DohProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "multiosint_settings"
)

class SettingsStore(private val context: Context) {
    private object Keys {
        val DOH_PROVIDER = stringPreferencesKey("doh_provider")
        val TIMEOUT_SECONDS = intPreferencesKey("timeout_seconds")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LANGUAGE = stringPreferencesKey("language")
    }

    val settingsFlow: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        val doh = prefs[Keys.DOH_PROVIDER]?.let { name ->
            DohProvider.entries.firstOrNull { it.name == name }
        } ?: DohProvider.CLOUDFLARE

        val timeout = prefs[Keys.TIMEOUT_SECONDS] ?: 10

        val theme = prefs[Keys.THEME_MODE]?.let { name ->
            AppThemeMode.entries.firstOrNull { it.name == name }
        } ?: AppThemeMode.CYBER_DARK

        val lang = prefs[Keys.LANGUAGE]?.let { name ->
            AppLanguage.entries.firstOrNull { it.name == name }
        } ?: AppLanguage.BN

        AppSettings(
            dohProvider = doh,
            timeoutSeconds = timeout,
            themeMode = theme,
            language = lang,
        )
    }

    suspend fun setDohProvider(provider: DohProvider) {
        context.settingsDataStore.edit { it[Keys.DOH_PROVIDER] = provider.name }
    }

    suspend fun setTimeoutSeconds(seconds: Int) {
        context.settingsDataStore.edit { it[Keys.TIMEOUT_SECONDS] = seconds.coerceIn(5, 20) }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.settingsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.settingsDataStore.edit { it[Keys.LANGUAGE] = language.name }
    }
}

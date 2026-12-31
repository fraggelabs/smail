package dev.fraggelabs.smail.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.fraggelabs.smail.domain.model.AppSettings
import dev.fraggelabs.smail.domain.model.SyncInterval
import dev.fraggelabs.smail.domain.model.ThemeMode
import dev.fraggelabs.smail.sync.SyncScheduleController
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsRepository @Inject constructor(
    private val preferencesDataStore: DataStore<Preferences>,
    private val syncScheduler: SyncScheduleController,
) {
    val settings: Flow<AppSettings> = preferencesDataStore.data.map { prefs ->
        AppSettings(
            syncInterval = prefs[KEY_SYNC_INTERVAL]
                ?.let { runCatching { SyncInterval.valueOf(it) }.getOrNull() }
                ?: SyncInterval.MINUTES_30,
            wifiOnlySync = prefs[KEY_WIFI_ONLY_SYNC] ?: false,
            themeMode = prefs[KEY_THEME_MODE]
                ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.SYSTEM,
            dynamicColor = prefs[KEY_DYNAMIC_COLOR] ?: true,
            blockRemoteImagesByDefault = prefs[KEY_BLOCK_REMOTE_IMAGES] ?: true,
            confirmSuspiciousLinks = prefs[KEY_CONFIRM_SUSPICIOUS_LINKS] ?: true,
            blockScreenshots = prefs[KEY_BLOCK_SCREENSHOTS] ?: false,
        )
    }

    suspend fun getCurrentSettings(): AppSettings = settings.first()

    suspend fun setSyncInterval(interval: SyncInterval) {
        preferencesDataStore.edit { prefs ->
            prefs[KEY_SYNC_INTERVAL] = interval.name
        }
        val current = getCurrentSettings()
        syncScheduler.applyPeriodicSchedule(interval, current.wifiOnlySync)
    }

    suspend fun setWifiOnlySync(wifiOnly: Boolean) {
        preferencesDataStore.edit { prefs ->
            prefs[KEY_WIFI_ONLY_SYNC] = wifiOnly
        }
        val current = getCurrentSettings()
        syncScheduler.applyPeriodicSchedule(current.syncInterval, wifiOnly)
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        preferencesDataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = mode.name
        }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        preferencesDataStore.edit { prefs ->
            prefs[KEY_DYNAMIC_COLOR] = enabled
        }
    }

    suspend fun setBlockRemoteImagesByDefault(enabled: Boolean) {
        preferencesDataStore.edit { prefs ->
            prefs[KEY_BLOCK_REMOTE_IMAGES] = enabled
        }
    }

    suspend fun setConfirmSuspiciousLinks(enabled: Boolean) {
        preferencesDataStore.edit { prefs ->
            prefs[KEY_CONFIRM_SUSPICIOUS_LINKS] = enabled
        }
    }

    suspend fun setBlockScreenshots(enabled: Boolean) {
        preferencesDataStore.edit { prefs ->
            prefs[KEY_BLOCK_SCREENSHOTS] = enabled
        }
    }

    companion object {
        private val KEY_SYNC_INTERVAL = stringPreferencesKey("sync_interval")
        private val KEY_WIFI_ONLY_SYNC = booleanPreferencesKey("wifi_only_sync")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        private val KEY_BLOCK_REMOTE_IMAGES = booleanPreferencesKey("block_remote_images")
        private val KEY_CONFIRM_SUSPICIOUS_LINKS = booleanPreferencesKey("confirm_suspicious_links")
        private val KEY_BLOCK_SCREENSHOTS = booleanPreferencesKey("block_screenshots")
    }
}

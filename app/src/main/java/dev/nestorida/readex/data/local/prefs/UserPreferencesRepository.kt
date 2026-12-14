package dev.nestorida.readex.data.local.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.nestorida.readex.domain.model.AppPreferences
import dev.nestorida.readex.domain.model.ContentRating
import dev.nestorida.readex.domain.model.PageFit
import dev.nestorida.readex.domain.model.ReaderMode
import dev.nestorida.readex.domain.model.ReadingLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.readexDataStore: DataStore<Preferences> by preferencesDataStore(name = "readex_preferences")

class UserPreferencesRepository(context: Context) {
    private val dataStore = context.applicationContext.readexDataStore

    private object Keys {
        val READER_MODE = stringPreferencesKey("reader_mode")
        val PAGE_FIT = stringPreferencesKey("page_fit")
        val ZOOM = floatPreferencesKey("reader_zoom")
        val SIMULTANEOUS_LOADS = intPreferencesKey("simultaneous_page_loads")
        val PAGES_TO_PRELOAD = intPreferencesKey("pages_to_preload")
        val LANGUAGES = stringSetPreferencesKey("enabled_languages")
        val CONTENT_RATINGS = stringSetPreferencesKey("enabled_content_ratings")
        val AUTO_DOWNLOAD = booleanPreferencesKey("auto_download_next")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only_downloads")
        val STORAGE_QUOTA_MB = intPreferencesKey("storage_quota_mb")
        val NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
        val STORAGE_FOLDER_URI = stringPreferencesKey("storage_folder_uri")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val LOCK_TIMEOUT_SECONDS = intPreferencesKey("lock_timeout_seconds")
        val SECURE_SCREEN_ENABLED = booleanPreferencesKey("secure_screen_enabled")
    }

    val preferences: Flow<AppPreferences> = dataStore.data.map { prefs ->
        val rawLangs = prefs[Keys.LANGUAGES]
        val langs = rawLangs
            ?.mapNotNull { ReadingLanguage.fromApi(it) }
            ?.toSet()
            ?.takeIf { it.isNotEmpty() }
            ?: ReadingLanguage.defaultEnabled.toSet()

        val rawRatings = prefs[Keys.CONTENT_RATINGS]
        val ratings = rawRatings
            ?.mapNotNull { ContentRating.fromApi(it) }
            ?.toSet()
            ?.takeIf { it.isNotEmpty() }
            ?: ContentRating.defaultEnabled

        AppPreferences(
            readerMode = ReaderMode.fromId(prefs[Keys.READER_MODE]),
            pageFit = PageFit.fromId(prefs[Keys.PAGE_FIT]),
            zoom = (prefs[Keys.ZOOM] ?: 1f).coerceIn(0.75f, 3.0f),
            simultaneousPageLoads = (prefs[Keys.SIMULTANEOUS_LOADS] ?: 2).coerceIn(1, 4),
            pagesToPreload = (prefs[Keys.PAGES_TO_PRELOAD] ?: 2).coerceIn(0, 4),
            enabledLanguages = langs,
            enabledContentRatings = ratings,
            autoDownloadNextChapter = prefs[Keys.AUTO_DOWNLOAD] ?: true,
            wifiOnlyDownloads = prefs[Keys.WIFI_ONLY] ?: true,
            storageQuotaMb = (prefs[Keys.STORAGE_QUOTA_MB] ?: 250).coerceIn(50, 10_000),
            notificationsEnabled = prefs[Keys.NOTIFICATIONS] ?: true,
            storageFolderUri = prefs[Keys.STORAGE_FOLDER_URI].orEmpty(),
            appLockEnabled = prefs[Keys.APP_LOCK_ENABLED] ?: false,
            lockTimeoutSeconds = (prefs[Keys.LOCK_TIMEOUT_SECONDS] ?: 0).coerceIn(0, 3600),
            secureScreenEnabled = prefs[Keys.SECURE_SCREEN_ENABLED] ?: true,
        )
    }

    suspend fun setReaderMode(mode: ReaderMode) {
        dataStore.edit { it[Keys.READER_MODE] = mode.id }
    }

    suspend fun setPageFit(fit: PageFit) {
        dataStore.edit { it[Keys.PAGE_FIT] = fit.id }
    }

    suspend fun setZoom(zoom: Float) {
        dataStore.edit { it[Keys.ZOOM] = zoom.coerceIn(0.75f, 3.0f) }
    }

    suspend fun setSimultaneousLoads(count: Int) {
        dataStore.edit { it[Keys.SIMULTANEOUS_LOADS] = count.coerceIn(1, 4) }
    }

    suspend fun setPagesToPreload(count: Int) {
        dataStore.edit { it[Keys.PAGES_TO_PRELOAD] = count.coerceIn(0, 4) }
    }

    suspend fun toggleLanguage(language: ReadingLanguage, enabled: Boolean) {
        dataStore.edit { prefs ->
            val current = prefs[Keys.LANGUAGES]
                ?.mapNotNull { ReadingLanguage.fromApi(it) }
                ?.toMutableSet()
                ?: ReadingLanguage.defaultEnabled.toMutableSet()
            if (enabled) current.add(language) else if (current.size > 1) current.remove(language)
            prefs[Keys.LANGUAGES] = current.map { it.apiCode }.toSet()
        }
    }

    suspend fun toggleContentRating(rating: ContentRating, enabled: Boolean) {
        dataStore.edit { prefs ->
            val current = prefs[Keys.CONTENT_RATINGS]
                ?.mapNotNull { ContentRating.fromApi(it) }
                ?.toMutableSet()
                ?: ContentRating.defaultEnabled.toMutableSet()
            if (enabled) current.add(rating) else if (current.size > 1) current.remove(rating)
            prefs[Keys.CONTENT_RATINGS] = current.map { it.apiValue }.toSet()
        }
    }

    suspend fun setAutoDownload(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_DOWNLOAD] = enabled }
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        dataStore.edit { it[Keys.WIFI_ONLY] = enabled }
    }

    suspend fun setStorageQuotaMb(mb: Int) {
        dataStore.edit { it[Keys.STORAGE_QUOTA_MB] = mb.coerceIn(50, 10_000) }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.NOTIFICATIONS] = enabled }
    }

    suspend fun setStorageFolderUri(uri: String) {
        dataStore.edit { it[Keys.STORAGE_FOLDER_URI] = uri }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.APP_LOCK_ENABLED] = enabled }
    }

    suspend fun setLockTimeoutSeconds(seconds: Int) {
        dataStore.edit { it[Keys.LOCK_TIMEOUT_SECONDS] = seconds.coerceIn(0, 3600) }
    }

    suspend fun setSecureScreenEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.SECURE_SCREEN_ENABLED] = enabled }
    }
}

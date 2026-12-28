package com.tessellators.reader.settings

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.tessellators.reader.BuildConfig
import com.tessellators.reader.ui.reader.DefaultPageMode
import com.tessellators.reader.ui.reader.PageMode
import com.tessellators.reader.update.Version
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class AppTheme { System, Light, Dark }

data class Settings(
    val theme: AppTheme = AppTheme.System,
    val defaultPageMode: DefaultPageMode = DefaultPageMode.MatchSystem,
    val keepAwake: Boolean = true,
    val volumeKeys: Boolean = false,
    val dimGesture: Boolean = true,
    /** Two pages side by side when the window is wider than tall. */
    val twoPages: Boolean = false,
    val lockRotation: Boolean = false,
    /** Photos keep their colours in the inverted page modes. */
    val keepPhotos: Boolean = true,
    /** The offer to become the default PDF app was answered. */
    val defaultOffered: Boolean = false,
    /** null until the user has answered the question at first launch. */
    val updateChecks: Boolean? = null,
    val lastUpdateCheck: Long = 0,
    /** Newest version seen by the last check, e.g. "0.5.0-beta". Only set if newer than this one. */
    val availableUpdate: String? = null,
    /** Text size in Markdown files and books, one of [TEXT_SCALES]. */
    val textScale: Float = 1f,
    /** Dim level per page mode. No entry means the system brightness is left alone. */
    val dimLevels: Map<PageMode, Float> = emptyMap(),
) {
    companion object {
        val TEXT_SCALES = listOf(0.8f, 0.9f, 1f, 1.1f, 1.25f, 1.4f, 1.6f, 1.85f, 2.1f)
    }
}

private val Context.dataStore by preferencesDataStore(
    name = "settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

class SettingsStore(context: Context) {
    private val store = context.dataStore

    val settings: Flow<Settings> = store.data.map(::read)

    suspend fun setTheme(value: AppTheme) = store.edit { it[THEME] = value.name }.let {}
    suspend fun setDefaultPageMode(value: DefaultPageMode) = store.edit { it[PAGE_MODE] = value.name }.let {}
    suspend fun setKeepAwake(value: Boolean) = store.edit { it[KEEP_AWAKE] = value }.let {}
    suspend fun setVolumeKeys(value: Boolean) = store.edit { it[VOLUME_KEYS] = value }.let {}

    suspend fun setDimGesture(value: Boolean) = store.edit { it[DIM_GESTURE] = value }.let {}
    suspend fun setTwoPages(value: Boolean) = store.edit { it[TWO_PAGES] = value }.let {}
    suspend fun setLockRotation(value: Boolean) = store.edit { it[LOCK_ROTATION] = value }.let {}

    suspend fun setKeepPhotos(value: Boolean) = store.edit { it[KEEP_PHOTOS] = value }.let {}
    suspend fun setTextScale(value: Float) = store.edit { it[TEXT_SCALE] = value }.let {}
    suspend fun setDefaultOffered(value: Boolean) = store.edit { it[DEFAULT_OFFERED] = value }.let {}

    suspend fun setUpdateChecks(value: Boolean) {
        store.edit {
            it[UPDATE_CHECKS] = value
            if (!value) { it.remove(LAST_CHECK); it.remove(AVAILABLE) }
        }
    }

    suspend fun setUpdateResult(checkedAt: Long, available: String?) {
        store.edit {
            it[LAST_CHECK] = checkedAt
            if (available == null) it.remove(AVAILABLE) else it[AVAILABLE] = available
        }
    }

    suspend fun setDimLevel(mode: PageMode, level: Float) = store.edit { it[dimKey(mode)] = level }.let {}

    suspend fun clearDimLevels() {
        store.edit { prefs -> PageMode.entries.forEach { prefs.remove(dimKey(it)) } }
    }

    private fun read(p: Preferences) = Settings(
        theme = AppTheme.entries.firstOrNull { it.name == p[THEME] } ?: AppTheme.System,
        defaultPageMode = DefaultPageMode.entries.firstOrNull { it.name == p[PAGE_MODE] } ?: DefaultPageMode.MatchSystem,
        keepAwake = p[KEEP_AWAKE] ?: true,
        volumeKeys = p[VOLUME_KEYS] ?: false,
        dimGesture = p[DIM_GESTURE] ?: true,
        twoPages = p[TWO_PAGES] ?: false,
        lockRotation = p[LOCK_ROTATION] ?: false,
        keepPhotos = p[KEEP_PHOTOS] ?: true,
        defaultOffered = p[DEFAULT_OFFERED] ?: false,
        updateChecks = p[UPDATE_CHECKS],
        lastUpdateCheck = p[LAST_CHECK] ?: 0,
        // Saved before the app was updated, it may name the version that is installed by now.
        availableUpdate = p[AVAILABLE]?.let { Version.newest(BuildConfig.VERSION_NAME, listOf(it))?.toString() },
        textScale = p[TEXT_SCALE]?.takeIf { it in Settings.TEXT_SCALES } ?: 1f,
        dimLevels = buildMap { PageMode.entries.forEach { mode -> p[dimKey(mode)]?.let { put(mode, it) } } },
    )

    private companion object {
        val THEME = stringPreferencesKey("theme")
        val PAGE_MODE = stringPreferencesKey("page_mode")
        val KEEP_AWAKE = booleanPreferencesKey("keep_awake")
        val VOLUME_KEYS = booleanPreferencesKey("volume_keys")
        val DIM_GESTURE = booleanPreferencesKey("dim_gesture")
        val TWO_PAGES = booleanPreferencesKey("two_pages")
        val LOCK_ROTATION = booleanPreferencesKey("lock_rotation")
        val KEEP_PHOTOS = booleanPreferencesKey("keep_photos")
        val DEFAULT_OFFERED = booleanPreferencesKey("default_offered")
        val UPDATE_CHECKS = booleanPreferencesKey("update_checks")
        val LAST_CHECK = longPreferencesKey("last_update_check")
        val AVAILABLE = stringPreferencesKey("available_update")
        val TEXT_SCALE = floatPreferencesKey("text_scale")
        fun dimKey(mode: PageMode) = floatPreferencesKey("dim_${mode.name}")
    }
}

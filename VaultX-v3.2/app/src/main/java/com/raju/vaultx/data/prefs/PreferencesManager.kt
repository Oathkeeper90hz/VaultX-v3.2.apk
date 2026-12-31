package com.raju.vaultx.data.prefs

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "vaultx_prefs_v2")

enum class AppThemeMode(val label: String) {
    LIGHT("Light"),
    DARK("Dark"),
    AMOLED("AMOLED"),
    SYSTEM("System")
}

enum class IconPackStyle(val label: String) {
    CLASSIC_GOLDEN("Classic Golden"),
    MODERN_FLAT("Modern Flat"),
    MINIMAL_OUTLINE("Minimal Outline"),
    VIBRANT_COLOR("Vibrant Color")
}

enum class SortField(val label: String) {
    NAME("Name"),
    SIZE("Size"),
    DATE("Date Modified"),
    TYPE("File Type")
}

enum class ViewLayoutMode(val label: String, val columns: Int) {
    DETAILED_LIST("Detailed List", 1),
    COMPACT_LIST("Compact List", 1),
    GRID_3("Grid (3 cols)", 3),
    GRID_4("Grid (4 cols)", 4),
    GRID_5("Grid (5 cols)", 5)
}

@Immutable
data class UserPreferences(
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val iconPack: IconPackStyle = IconPackStyle.CLASSIC_GOLDEN,
    val sortField: SortField = SortField.NAME,
    val sortAscending: Boolean = true,
    val foldersFirst: Boolean = true,
    val viewMode: ViewLayoutMode = ViewLayoutMode.DETAILED_LIST,
    val showHiddenFiles: Boolean = false,
    val scrollSensitivity: Float = 1.15f,       // 0.6x to 2.0x adjustable screen scroll & fling response!
    val splitRatio: Float = 0.50f,              // Remembered movable split-screen divider ratio (0.22..0.78)
    val targetRefreshHz: Int = 0,               // 0 = Auto Max Hz, 60, 90, 120
    val vaultEncryptFiles: Boolean = false,
    val vaultStealthHideShortcut: Boolean = false,
    val vaultHidePatternLine: Boolean = false,
    val sdCardTreeUri: String = "",
    // Remember last played audio song & folder across restarts!
    val lastAudioPath: String = "",
    val lastAudioFolder: String = "",
    val lastAudioPositionMs: Long = 0L,
    val lastAudioMode: String = "LOOP_ALL"
)

class PreferencesManager(private val context: Context) {

    private object Keys {
        val THEME = stringPreferencesKey("theme_mode")
        val ICON_PACK = stringPreferencesKey("icon_pack")
        val SORT_FIELD = stringPreferencesKey("sort_field")
        val SORT_ASC = booleanPreferencesKey("sort_asc")
        val FOLDERS_FIRST = booleanPreferencesKey("folders_first")
        val VIEW_MODE = stringPreferencesKey("view_mode")
        val SHOW_HIDDEN = booleanPreferencesKey("show_hidden")
        val SCROLL_SENS = floatPreferencesKey("scroll_sens")
        val SPLIT_RATIO = floatPreferencesKey("split_ratio")
        val REFRESH_HZ = intPreferencesKey("refresh_hz")
        val VAULT_ENCRYPT = booleanPreferencesKey("vault_encrypt")
        val VAULT_STEALTH = booleanPreferencesKey("vault_stealth")
        val VAULT_HIDE_PATTERN = booleanPreferencesKey("vault_hide_pattern")
        val SD_TREE_URI = stringPreferencesKey("sd_tree_uri")
        val LAST_AUDIO_PATH = stringPreferencesKey("last_audio_path")
        val LAST_AUDIO_FOLDER = stringPreferencesKey("last_audio_folder")
        val LAST_AUDIO_POS = longPreferencesKey("last_audio_pos")
        val LAST_AUDIO_MODE = stringPreferencesKey("last_audio_mode")
    }

    val prefsFlow: Flow<UserPreferences> = context.dataStore.data.map { p ->
        UserPreferences(
            themeMode = runCatching { AppThemeMode.valueOf(p[Keys.THEME] ?: "") }.getOrDefault(AppThemeMode.DARK),
            iconPack = runCatching { IconPackStyle.valueOf(p[Keys.ICON_PACK] ?: "") }.getOrDefault(IconPackStyle.CLASSIC_GOLDEN),
            sortField = runCatching { SortField.valueOf(p[Keys.SORT_FIELD] ?: "") }.getOrDefault(SortField.NAME),
            sortAscending = p[Keys.SORT_ASC] ?: true,
            foldersFirst = p[Keys.FOLDERS_FIRST] ?: true,
            viewMode = runCatching { ViewLayoutMode.valueOf(p[Keys.VIEW_MODE] ?: "") }.getOrDefault(ViewLayoutMode.DETAILED_LIST),
            showHiddenFiles = p[Keys.SHOW_HIDDEN] ?: false,
            scrollSensitivity = (p[Keys.SCROLL_SENS] ?: 1.15f).coerceIn(0.6f, 2.0f),
            splitRatio = (p[Keys.SPLIT_RATIO] ?: 0.50f).coerceIn(0.22f, 0.78f),
            targetRefreshHz = p[Keys.REFRESH_HZ] ?: 0,
            vaultEncryptFiles = p[Keys.VAULT_ENCRYPT] ?: false,
            vaultStealthHideShortcut = p[Keys.VAULT_STEALTH] ?: false,
            vaultHidePatternLine = p[Keys.VAULT_HIDE_PATTERN] ?: false,
            sdCardTreeUri = p[Keys.SD_TREE_URI] ?: "",
            lastAudioPath = p[Keys.LAST_AUDIO_PATH] ?: "",
            lastAudioFolder = p[Keys.LAST_AUDIO_FOLDER] ?: "",
            lastAudioPositionMs = p[Keys.LAST_AUDIO_POS] ?: 0L,
            lastAudioMode = p[Keys.LAST_AUDIO_MODE] ?: "LOOP_ALL"
        )
    }

    suspend fun setThemeMode(mode: AppThemeMode) { context.dataStore.edit { it[Keys.THEME] = mode.name } }
    suspend fun setIconPack(pack: IconPackStyle) { context.dataStore.edit { it[Keys.ICON_PACK] = pack.name } }
    suspend fun setGlobalSort(field: SortField, ascending: Boolean, foldersFirst: Boolean, viewMode: ViewLayoutMode) {
        context.dataStore.edit {
            it[Keys.SORT_FIELD] = field.name
            it[Keys.SORT_ASC] = ascending
            it[Keys.FOLDERS_FIRST] = foldersFirst
            it[Keys.VIEW_MODE] = viewMode.name
        }
    }
    suspend fun setShowHiddenFiles(show: Boolean) { context.dataStore.edit { it[Keys.SHOW_HIDDEN] = show } }
    suspend fun setScrollSensitivity(value: Float) { context.dataStore.edit { it[Keys.SCROLL_SENS] = value.coerceIn(0.6f, 2.0f) } }
    suspend fun setSplitRatio(ratio: Float) { context.dataStore.edit { it[Keys.SPLIT_RATIO] = ratio.coerceIn(0.22f, 0.78f) } }
    suspend fun setTargetRefreshHz(hz: Int) { context.dataStore.edit { it[Keys.REFRESH_HZ] = hz } }
    suspend fun setVaultEncryptFiles(encrypt: Boolean) { context.dataStore.edit { it[Keys.VAULT_ENCRYPT] = encrypt } }
    suspend fun setVaultStealth(stealth: Boolean) { context.dataStore.edit { it[Keys.VAULT_STEALTH] = stealth } }
    suspend fun setVaultHidePatternLine(hide: Boolean) { context.dataStore.edit { it[Keys.VAULT_HIDE_PATTERN] = hide } }
    suspend fun setSdCardTreeUri(uri: String) { context.dataStore.edit { it[Keys.SD_TREE_URI] = uri } }

    suspend fun saveLastPlayedAudio(path: String, folder: String, posMs: Long, mode: String) {
        context.dataStore.edit {
            it[Keys.LAST_AUDIO_PATH] = path
            it[Keys.LAST_AUDIO_FOLDER] = folder
            it[Keys.LAST_AUDIO_POS] = posMs
            it[Keys.LAST_AUDIO_MODE] = mode
        }
    }
}

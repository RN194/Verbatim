package app.verbatim.data.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore("settings")

data class Settings(
    /** SAF tree URIs of the picked library folders (permissions are persisted). */
    val folders: Set<String> = emptySet(),
    val gridLayout: Boolean = true,
    /** When true the player seek bar shows the current chapter instead of the whole book. */
    val chapterSeekBar: Boolean = false,
)

@Singleton
class SettingsRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private object Keys {
        val folders = stringSetPreferencesKey("folders")
        val grid = booleanPreferencesKey("grid_layout")
        val chapterSeek = booleanPreferencesKey("chapter_seek_bar")
    }

    val settings: Flow<Settings> = context.dataStore.data.map { p ->
        Settings(
            folders = p[Keys.folders].orEmpty(),
            gridLayout = p[Keys.grid] ?: true,
            chapterSeekBar = p[Keys.chapterSeek] ?: false,
        )
    }

    suspend fun addFolder(uri: String) = context.dataStore.edit { it[Keys.folders] = it[Keys.folders].orEmpty() + uri }
    suspend fun removeFolder(uri: String) = context.dataStore.edit { it[Keys.folders] = it[Keys.folders].orEmpty() - uri }
    suspend fun setGridLayout(grid: Boolean) = context.dataStore.edit { it[Keys.grid] = grid }
    suspend fun setChapterSeekBar(chapter: Boolean) = context.dataStore.edit { it[Keys.chapterSeek] = chapter }
}

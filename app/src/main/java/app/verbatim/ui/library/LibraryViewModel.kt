package app.verbatim.ui.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.verbatim.data.db.BookDao
import app.verbatim.data.db.BookEntity
import app.verbatim.data.scan.LibraryScanner
import app.verbatim.data.settings.SettingsRepository
import app.verbatim.playback.PlayerConnection
import app.verbatim.playback.PlayerState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LibraryUiState(
    /** Null until the first database emission. */
    val books: List<BookEntity>? = null,
    val folders: List<String> = emptyList(),
    val gridLayout: Boolean = true,
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    dao: BookDao,
    private val settings: SettingsRepository,
    private val scanner: LibraryScanner,
    private val player: PlayerConnection,
) : ViewModel() {

    val uiState: StateFlow<LibraryUiState> = combine(dao.observeBooks(), settings.settings) { books, s ->
        LibraryUiState(books = books, folders = s.folders.sorted(), gridLayout = s.gridLayout)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    val isScanning: StateFlow<Boolean> = scanner.isScanning
    val playerState: StateFlow<PlayerState> = player.state

    init {
        scanner.rescan()
    }

    fun rescan() = scanner.rescan()

    fun setGridLayout(grid: Boolean) {
        viewModelScope.launch { settings.setGridLayout(grid) }
    }

    fun addFolder(uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        viewModelScope.launch {
            settings.addFolder(uri.toString())
            scanner.rescan()
        }
    }

    fun removeFolder(folder: String) {
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(folder),
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        viewModelScope.launch {
            settings.removeFolder(folder)
            scanner.rescan()
        }
    }

    fun playBook(id: String) {
        val current = player.state.value
        if (current.book?.id == id && current.isPlaying) return
        player.playBook(id)
    }

    fun togglePlayPause() = player.togglePlayPause()
}

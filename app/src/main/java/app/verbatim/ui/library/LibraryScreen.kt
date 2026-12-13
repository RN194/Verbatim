package app.verbatim.ui.library

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.verbatim.data.db.BookEntity
import app.verbatim.playback.PlayerState
import app.verbatim.ui.LocalRequestNotificationPermission
import app.verbatim.ui.components.BookCover
import app.verbatim.ui.components.ThinProgress
import app.verbatim.ui.components.formatHoursMinutes

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onOpenPlayer: () -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val scanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    val requestNotifications = LocalRequestNotificationPermission.current
    var showFolders by remember { mutableStateOf(false) }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) viewModel.addFolder(uri)
    }
    val addFolder = { folderPicker.launch(null) }

    val openBook: (BookEntity) -> Unit = { book ->
        viewModel.playBook(book.id)
        requestNotifications()
        onOpenPlayer()
    }

    // Keep the last non-null player state so the mini player can animate out gracefully.
    val lastWithBook = remember { arrayOf(playerState) }
    if (playerState.book != null) lastWithBook[0] = playerState

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Library") },
                actions = {
                    IconButton(onClick = { viewModel.setGridLayout(!ui.gridLayout) }) {
                        Icon(
                            if (ui.gridLayout) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                            contentDescription = if (ui.gridLayout) "Show as list" else "Show as grid",
                        )
                    }
                    IconButton(onClick = viewModel::rescan, enabled = !scanning) {
                        if (scanning) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Rescan library")
                        }
                    }
                    IconButton(onClick = { showFolders = true }) {
                        Icon(Icons.Rounded.Folder, contentDescription = "Folders")
                    }
                },
            )
        },
        bottomBar = {
            AnimatedVisibility(
                visible = playerState.book != null,
                enter = slideInVertically { it } + fadeIn(),
                exit = slideOutVertically { it } + fadeOut(),
            ) {
                MiniPlayer(
                    state = lastWithBook[0],
                    onClick = onOpenPlayer,
                    onTogglePlay = {
                        if (!lastWithBook[0].isPlaying) requestNotifications()
                        viewModel.togglePlayPause()
                    },
                )
            }
        },
    ) { padding ->
        val books = ui.books
        when {
            books == null -> Unit
            books.isEmpty() -> EmptyState(
                hasFolders = ui.folders.isNotEmpty(),
                onAddFolder = addFolder,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            )
            else -> {
                val contentPadding = padding.inset(16.dp)
                AnimatedContent(
                    targetState = ui.gridLayout,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "layout",
                ) { grid ->
                    if (grid) {
                        BookGrid(books, contentPadding, openBook)
                    } else {
                        BookList(books, contentPadding, openBook)
                    }
                }
            }
        }
    }

    if (showFolders) {
        FoldersSheet(
            folders = ui.folders,
            onAdd = addFolder,
            onRemove = viewModel::removeFolder,
            onDismiss = { showFolders = false },
        )
    }
}

@Composable
private fun PaddingValues.inset(extra: androidx.compose.ui.unit.Dp): PaddingValues {
    val dir = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(dir) + extra,
        end = calculateEndPadding(dir) + extra,
        top = calculateTopPadding() + 8.dp,
        bottom = calculateBottomPadding() + extra,
    )
}

private fun progressOf(book: BookEntity): Float =
    if (book.durationMs > 0) book.positionMs.toFloat() / book.durationMs else 0f

@Composable
private fun BookGrid(books: List<BookEntity>, padding: PaddingValues, onClick: (BookEntity) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(160.dp),
        contentPadding = padding,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(books, key = { it.id }) { book -> BookGridItem(book, onClick = { onClick(book) }) }
    }
}

@Composable
private fun BookGridItem(book: BookEntity, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
    ) {
        BookCover(
            title = book.title,
            coverPath = book.coverPath,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            cornerRadius = 16.dp,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            book.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            book.author.orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        if (book.positionMs > 0) {
            ThinProgress(progressOf(book))
        } else {
            Spacer(Modifier.height(3.dp))
        }
    }
}

@Composable
private fun BookList(books: List<BookEntity>, padding: PaddingValues, onClick: (BookEntity) -> Unit) {
    LazyColumn(
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(books, key = { it.id }) { book -> BookListItem(book, onClick = { onClick(book) }) }
    }
}

@Composable
private fun BookListItem(book: BookEntity, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        BookCover(book.title, book.coverPath, Modifier.size(72.dp))
        Column(Modifier.weight(1f)) {
            Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                book.author.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            if (book.positionMs > 0) {
                ThinProgress(progressOf(book))
                Spacer(Modifier.height(4.dp))
            }
            Text(
                "${formatHoursMinutes(book.durationMs - book.positionMs)} left",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EmptyState(hasFolders: Boolean, onAddFolder: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Rounded.Headphones,
            contentDescription = null,
            modifier = Modifier.size(72.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            if (hasFolders) "No audiobooks found" else "Your library is empty",
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            if (hasFolders) {
                "We could not find any .m4b files or mp3 folders in your folders. Try adding another one."
            } else {
                "Add a folder that contains your audiobooks to get started."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onAddFolder) {
            Icon(Icons.Rounded.CreateNewFolder, contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text("Add folder")
        }
    }
}

@Composable
private fun MiniPlayer(state: PlayerState, onClick: () -> Unit, onTogglePlay: () -> Unit) {
    val book = state.book ?: return
    Surface(
        tonalElevation = 3.dp,
        shadowElevation = 6.dp,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
            ThinProgress(
                progress = if (state.durationMs > 0) state.positionMs.toFloat() / state.durationMs else 0f,
                height = 2.dp,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onClick)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BookCover(book.title, book.coverPath, Modifier.size(48.dp), cornerRadius = 8.dp)
                Column(Modifier.weight(1f)) {
                    Text(book.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        state.currentChapter?.title ?: book.author.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onTogglePlay) {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.isPlaying) "Pause" else "Play",
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FoldersSheet(
    folders: List<String>,
    onAdd: () -> Unit,
    onRemove: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text("Folders", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 8.dp))
            Spacer(Modifier.height(8.dp))
            if (folders.isEmpty()) {
                Text(
                    "No folders yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(8.dp),
                )
            }
            folders.forEach { folder ->
                val (name, path) = folderLabel(folder)
                ListItem(
                    headlineContent = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(path, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingContent = { Icon(Icons.Rounded.Folder, contentDescription = null) },
                    trailingContent = {
                        IconButton(onClick = { onRemove(folder) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Remove $name")
                        }
                    },
                    colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                )
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.CreateNewFolder, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("Add folder")
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** Returns (short name, readable path) for a tree URI, e.g. "primary:Audiobooks" -> ("Audiobooks", "primary:Audiobooks"). */
private fun folderLabel(treeUri: String): Pair<String, String> {
    val id = runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(treeUri)) }.getOrNull()
        ?: return Uri.decode(treeUri).trimEnd('/').substringAfterLast('/') to treeUri
    val name = id.substringAfter(':', id).trimEnd('/').substringAfterLast('/').ifEmpty { "Storage root" }
    return name to id
}

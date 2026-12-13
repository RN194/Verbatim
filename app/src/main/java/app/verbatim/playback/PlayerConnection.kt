package app.verbatim.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import app.verbatim.data.db.BookDao
import app.verbatim.data.db.BookEntity
import app.verbatim.di.AppScope
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/** The UI's only entry point to playback. Must be used from the main thread. */
@Singleton
class PlayerConnection @Inject constructor(
    @ApplicationContext private val context: Context,
    private val bookDao: BookDao,
    @AppScope appScope: CoroutineScope,
) {
    private val scope = appScope + Dispatchers.Main.immediate
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    private val bookId = MutableStateFlow<String?>(null)

    /** A book the user tapped before the controller finished connecting. */
    private var pendingBookId: String? = null

    private class Content(val book: BookEntity, val timeline: BookTimeline?)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val content: StateFlow<Content?> = bookId.flatMapLatest { id ->
        if (id == null) flow { emit(bookDao.lastPlayedBook()?.let { Content(it, null) }) }
        else bookDao.observeBookWithContent(id).map { c -> c?.let { Content(it.book, BookTimeline.of(it)) } }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh()
    }

    init {
        scope.launch { content.collect { refresh() } }
        scope.launch {
            while (true) {
                delay(250)
                if (controller?.isPlaying == true) refresh()
            }
        }
    }

    fun connect() {
        if (controllerFuture != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener({
            val c = runCatching { future.get() }.getOrNull()
            if (c != null && controllerFuture === future) {
                controller = c
                c.addListener(listener)
                refresh()
                pendingBookId?.let { pendingBookId = null; playBook(it) }
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun disconnect() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller?.removeListener(listener)
        controller = null
        _state.value = _state.value.copy(isPlaying = false, isBuffering = false)
    }

    fun playBook(bookId: String) {
        val c = controller ?: run { pendingBookId = bookId; return }
        if (this.bookId.value == bookId && c.mediaItemCount > 0) c.play() else loadBook(c, bookId, true)
    }

    fun togglePlayPause() {
        val c = controller ?: return
        when {
            c.mediaItemCount == 0 -> state.value.book?.let { loadBook(c, it.id, true) }
            c.isPlaying -> c.pause()
            else -> c.play()
        }
    }

    fun seekTo(globalMs: Long) {
        val c = controller ?: return
        val tl = state.value.timeline ?: return
        val p = tl.toFilePosition(globalMs)
        c.seekTo(p.fileIndex, p.offsetMs)
        // Reflect the seek immediately so the slider and rapid repeated skips don't use a stale position.
        _state.value = state.value.copy(positionMs = globalMs.coerceIn(0, tl.durationMs))
    }

    fun skipBy(deltaMs: Long) {
        val s = state.value
        seekTo((s.positionMs + deltaMs).coerceIn(0, s.durationMs))
    }

    fun nextChapter() {
        val s = state.value
        s.timeline?.chapters?.firstOrNull { it.startMs > s.positionMs }?.let { seekTo(it.startMs) }
    }

    fun previousChapter() {
        val s = state.value
        val tl = s.timeline ?: return
        val ch = tl.chapterAt(s.positionMs) ?: return seekTo(0)
        if (s.positionMs - ch.startMs > 3_000) seekTo(ch.startMs)
        else seekTo(tl.chapters.getOrNull(ch.index - 1)?.startMs ?: 0)
    }

    fun setSpeed(speed: Float) {
        val c = controller ?: return
        c.setPlaybackSpeed(((speed * 10).roundToInt() / 10f).coerceIn(0.5f, 3.0f))
    }

    private fun loadBook(c: MediaController, id: String, play: Boolean) {
        val args = Bundle().apply {
            putString(PlaybackCommands.EXTRA_BOOK_ID, id)
            putBoolean(PlaybackCommands.EXTRA_PLAY, play)
        }
        c.sendCustomCommand(SessionCommand(PlaybackCommands.LOAD_BOOK, Bundle.EMPTY), args)
    }

    private fun refresh() {
        val c = controller
        val id = c?.currentMediaItem?.mediaId?.substringAfter('|')
        if (bookId.value != id) bookId.value = id
        val cur = content.value
        if (c == null || id == null) {
            // Nothing loaded: offer the last played book.
            val b = cur?.book?.takeIf { cur.timeline == null }
            _state.value = PlayerState(book = b, positionMs = b?.positionMs ?: 0, speed = b?.speed ?: 1f)
            return
        }
        val tl = cur?.timeline.takeIf { cur?.book?.id == id }
        _state.value = PlayerState(
            book = cur?.book?.takeIf { it.id == id },
            timeline = tl,
            isPlaying = c.isPlaying,
            isBuffering = c.playbackState == Player.STATE_BUFFERING,
            positionMs = tl?.toGlobal(c.currentMediaItemIndex, c.currentPosition) ?: 0L,
            speed = c.playbackParameters.speed,
        )
    }
}

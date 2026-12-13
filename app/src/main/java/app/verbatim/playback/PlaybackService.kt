package app.verbatim.playback

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import app.verbatim.data.db.BookDao
import app.verbatim.data.db.BookWithContent
import app.verbatim.di.AppScope
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

object PlaybackCommands {
    const val LOAD_BOOK = "app.verbatim.LOAD_BOOK"
    const val SKIP_BACK_15 = "app.verbatim.SKIP_BACK_15"
    const val SKIP_FWD_15 = "app.verbatim.SKIP_FWD_15"
    const val SKIP_BACK_60 = "app.verbatim.SKIP_BACK_60"
    const val SKIP_FWD_60 = "app.verbatim.SKIP_FWD_60"
    const val EXTRA_BOOK_ID = "bookId"
    const val EXTRA_PLAY = "play"
}

/** Builds one MediaItem per file of the book. */
private fun BookWithContent.toMediaItems(): List<MediaItem> = sortedFiles.map { f ->
    val meta = MediaMetadata.Builder()
        .setTitle(book.title)
        .setArtist(book.author)
        .apply { book.coverPath?.let { setArtworkUri(Uri.fromFile(File(it))) } }
        .build()
    MediaItem.Builder()
        .setMediaId("${f.index}|${book.id}")
        .setUri(Uri.parse(f.uri))
        .setMediaMetadata(meta)
        .build()
}

/** Start position (file index, offset) from the saved position; restarts a finished book. */
private fun BookWithContent.startPosition(timeline: BookTimeline): FilePosition {
    val pos = if (book.positionMs >= timeline.durationMs - 2_000) 0L else book.positionMs
    return timeline.toFilePosition(pos)
}

@OptIn(UnstableApi::class)
@AndroidEntryPoint
class PlaybackService : MediaSessionService() {
    @Inject lateinit var bookDao: BookDao
    @Inject lateinit var sleepTimer: SleepTimer
    @field:AppScope @Inject lateinit var appScope: CoroutineScope

    private lateinit var player: ExoPlayer
    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tickerJob: Job? = null

    private var currentBookId: String? = null
    private var timeline: BookTimeline? = null

    private val backButton15 = button(CommandButton.ICON_SKIP_BACK_15, "Back 15 s", PlaybackCommands.SKIP_BACK_15, CommandButton.SLOT_BACK)
    private val fwdButton15 = button(CommandButton.ICON_SKIP_FORWARD_15, "Forward 15 s", PlaybackCommands.SKIP_FWD_15, CommandButton.SLOT_FORWARD)
    private val backButton60 = button(CommandButton.ICON_REWIND, "Back 1 min", PlaybackCommands.SKIP_BACK_60, CommandButton.SLOT_OVERFLOW)
    private val fwdButton60 = button(CommandButton.ICON_FAST_FORWARD, "Forward 1 min", PlaybackCommands.SKIP_FWD_60, CommandButton.SLOT_OVERFLOW)
    private val buttons = ImmutableList.of(backButton15, fwdButton15, backButton60, fwdButton60)

    private fun button(icon: Int, name: String, action: String, slot: Int) =
        CommandButton.Builder(icon)
            .setDisplayName(name)
            .setSessionCommand(SessionCommand(action, Bundle.EMPTY))
            .setSlots(slot)
            .build()

    override fun onCreate() {
        super.onCreate()
        val extractors = DefaultExtractorsFactory()
            .setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)
            .setConstantBitrateSeekingEnabled(true)
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this, extractors))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.addListener(PlayerListener())

        val activityIntent = packageManager.getLaunchIntentForPackage(packageName)
        val sessionActivity = PendingIntent.getActivity(this, 0, activityIntent, PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession.Builder(this, player)
            .setCallback(SessionCallback())
            .setSessionActivity(sessionActivity)
            .setMediaButtonPreferences(buttons)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        saveNow()
        if (!player.playWhenReady) stopSelf()
    }

    override fun onDestroy() {
        // Capture before release; write on the app scope so it outlives this service.
        val id = currentBookId
        val pos = globalPosition()
        if (id != null) appScope.launch { bookDao.updatePosition(id, pos) }
        scope.cancel()
        session?.release()
        session = null
        player.release()
        super.onDestroy()
    }

    // ---- helpers ----

    private fun globalPosition(): Long =
        timeline?.toGlobal(player.currentMediaItemIndex, player.currentPosition) ?: 0L

    private fun saveNow(position: Long = globalPosition()) {
        val id = currentBookId ?: return
        scope.launch { bookDao.updatePosition(id, position) }
    }

    private fun skipBy(deltaMs: Long) {
        val tl = timeline ?: return
        val target = (globalPosition() + deltaMs).coerceIn(0, tl.durationMs)
        val p = tl.toFilePosition(target)
        player.seekTo(p.fileIndex, p.offsetMs)
    }

    private fun loadBook(bookId: String, play: Boolean) {
        scope.launch {
            if (bookId == currentBookId && player.mediaItemCount > 0) {
                if (play) player.play() else player.pause()
                return@launch
            }
            saveNow()
            val content = bookDao.bookWithContent(bookId) ?: return@launch
            val tl = BookTimeline.of(content)
            val start = content.startPosition(tl)
            currentBookId = bookId
            timeline = tl
            player.setMediaItems(content.toMediaItems(), start.fileIndex, start.offsetMs)
            player.setPlaybackSpeed(content.book.speed)
            player.prepare()
            player.playWhenReady = play
            bookDao.updatePosition(bookId, tl.fileStartMs(start.fileIndex) + start.offsetMs)
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            var sinceSave = 0L
            while (true) {
                delay(500)
                checkSleepTimer()
                sinceSave += 500
                if (sinceSave >= 5_000) {
                    sinceSave = 0
                    saveNow()
                }
            }
        }
    }

    private fun checkSleepTimer() {
        val fire = when (val s = sleepTimer.state.value) {
            SleepTimerState.Off -> false
            is SleepTimerState.Countdown -> SystemClock.elapsedRealtime() >= s.endsAtElapsedMs
            is SleepTimerState.EndOfChapter -> globalPosition() >= s.chapterEndMs - 250
        }
        if (fire) {
            player.pause()
            sleepTimer.cancel()
        }
    }

    private inner class PlayerListener : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                startTicker()
            } else {
                tickerJob?.cancel()
                saveNow()
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            // Seeks while paused (e.g. chapter taps) aren't covered by the playing ticker.
            if (!player.isPlaying) saveNow()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                timeline?.let { saveNow(it.durationMs) }
            }
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            val id = currentBookId ?: return
            scope.launch { bookDao.updateSpeed(id, playbackParameters.speed) }
        }
    }

    private inner class SessionCallback : MediaSession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                .add(SessionCommand(PlaybackCommands.LOAD_BOOK, Bundle.EMPTY))
                .add(SessionCommand(PlaybackCommands.SKIP_BACK_15, Bundle.EMPTY))
                .add(SessionCommand(PlaybackCommands.SKIP_FWD_15, Bundle.EMPTY))
                .add(SessionCommand(PlaybackCommands.SKIP_BACK_60, Bundle.EMPTY))
                .add(SessionCommand(PlaybackCommands.SKIP_FWD_60, Bundle.EMPTY))
                .build()
            val builder = MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailableSessionCommands(commands)
                .setMediaButtonPreferences(buttons)
            if (session.isMediaNotificationController(controller)) {
                // Free the prev/next slots so the system shows our skip buttons there.
                val playerCommands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                    .remove(Player.COMMAND_SEEK_TO_NEXT)
                    .remove(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    .remove(Player.COMMAND_SEEK_TO_PREVIOUS)
                    .remove(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                    .build()
                builder.setAvailablePlayerCommands(playerCommands)
            }
            return builder.build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                PlaybackCommands.LOAD_BOOK -> args.getString(PlaybackCommands.EXTRA_BOOK_ID)?.let {
                    loadBook(it, args.getBoolean(PlaybackCommands.EXTRA_PLAY, true))
                }
                PlaybackCommands.SKIP_BACK_15 -> skipBy(-15_000)
                PlaybackCommands.SKIP_FWD_15 -> skipBy(15_000)
                PlaybackCommands.SKIP_BACK_60 -> skipBy(-60_000)
                PlaybackCommands.SKIP_FWD_60 -> skipBy(60_000)
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = scope.future {
            val last = bookDao.lastPlayedBook() ?: throw UnsupportedOperationException("Nothing to resume")
            val content = bookDao.bookWithContent(last.id) ?: throw UnsupportedOperationException("Book missing")
            val tl = BookTimeline.of(content)
            val start = content.startPosition(tl)
            currentBookId = last.id
            timeline = tl
            player.setPlaybackSpeed(last.speed)
            MediaSession.MediaItemsWithStartPosition(content.toMediaItems(), start.fileIndex, start.offsetMs)
        }
    }
}

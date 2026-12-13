package app.verbatim.ui.player

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.palette.graphics.Palette
import app.verbatim.data.settings.SettingsRepository
import app.verbatim.playback.PlayerConnection
import app.verbatim.playback.PlayerState
import app.verbatim.playback.SleepTimer
import app.verbatim.playback.SleepTimerState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import kotlin.math.max

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val connection: PlayerConnection,
    private val sleepTimer: SleepTimer,
    private val settings: SettingsRepository,
) : ViewModel() {

    val state: StateFlow<PlayerState> = connection.state
    val sleepState: StateFlow<SleepTimerState> = sleepTimer.state

    val chapterSeekBar: StateFlow<Boolean> = settings.settings
        .map { it.chapterSeekBar }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Accent derived from the current cover, or null when there is none. */
    val accent: StateFlow<Color?> = connection.state
        .map { it.book?.coverPath }
        .distinctUntilChanged()
        .mapLatest { path -> loadAccent(path) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun togglePlayPause() = connection.togglePlayPause()
    fun seekTo(globalMs: Long) = connection.seekTo(globalMs)
    fun skipBy(deltaMs: Long) = connection.skipBy(deltaMs)
    fun nextChapter() = connection.nextChapter()
    fun previousChapter() = connection.previousChapter()
    fun setSpeed(speed: Float) = connection.setSpeed(speed)

    fun startSleepTimer(minutes: Int) = sleepTimer.start(minutes)
    fun sleepAtEndOfChapter(chapterEndMs: Long) = sleepTimer.endOfChapter(chapterEndMs)
    fun cancelSleepTimer() = sleepTimer.cancel()

    fun setChapterSeekBar(chapter: Boolean) {
        viewModelScope.launch { settings.setChapterSeekBar(chapter) }
    }

    private suspend fun loadAccent(path: String?): Color? {
        if (path == null) return null
        return withContext(Dispatchers.Default) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                val maxDim = max(bounds.outWidth, bounds.outHeight)
                var sample = 1
                while (maxDim / (sample * 2) >= 128) sample *= 2
                val options = BitmapFactory.Options().apply { inSampleSize = sample }
                val bitmap = BitmapFactory.decodeFile(path, options)
                if (bitmap == null) {
                    null
                } else {
                    val palette = Palette.from(bitmap).generate()
                    val swatch = palette.vibrantSwatch ?: palette.dominantSwatch
                    swatch?.let { Color(it.rgb) }
                }
            }.getOrNull()
        }
    }
}

package app.verbatim.playback

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Holds the sleep timer setting; [PlaybackService] enforces it. */
@Singleton
class SleepTimer @Inject constructor() {
    private val _state = MutableStateFlow<SleepTimerState>(SleepTimerState.Off)
    val state: StateFlow<SleepTimerState> = _state.asStateFlow()

    fun start(minutes: Int) {
        _state.value = SleepTimerState.Countdown(SystemClock.elapsedRealtime() + minutes * 60_000L)
    }

    fun endOfChapter(chapterEndMs: Long) {
        _state.value = SleepTimerState.EndOfChapter(chapterEndMs)
    }

    fun cancel() {
        _state.value = SleepTimerState.Off
    }
}

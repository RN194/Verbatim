package app.verbatim.playback

import app.verbatim.data.db.BookEntity

/** Snapshot of playback for the UI. All times are book-global milliseconds. */
data class PlayerState(
    /** The loaded book, or the last played one (not yet loaded) so the mini player can offer it. */
    val book: BookEntity? = null,
    val timeline: BookTimeline? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0,
    val speed: Float = 1f,
) {
    val durationMs get() = timeline?.durationMs ?: book?.durationMs ?: 0L
    val currentChapter: Chapter? get() = timeline?.chapterAt(positionMs)
}

sealed interface SleepTimerState {
    data object Off : SleepTimerState
    /** Pauses when SystemClock.elapsedRealtime() reaches [endsAtElapsedMs]. */
    data class Countdown(val endsAtElapsedMs: Long) : SleepTimerState
    /** Pauses when playback reaches [chapterEndMs] (book-global). */
    data class EndOfChapter(val chapterEndMs: Long) : SleepTimerState
}

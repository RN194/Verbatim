package app.verbatim.chapters

/** A chapter start, in milliseconds relative to the start of the file it was read from. */
data class RawChapter(val title: String, val startMs: Long)

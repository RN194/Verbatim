package app.verbatim.playback

import app.verbatim.data.db.BookWithContent

/** A chapter with its resolved end, in book-global milliseconds. */
data class Chapter(val index: Int, val title: String, val startMs: Long, val endMs: Long) {
    val durationMs get() = endMs - startMs
}

/** Position inside one file of a book's playlist. */
data class FilePosition(val fileIndex: Int, val offsetMs: Long)

/**
 * Maps between book-global time and (file index, offset) for a book's playlist,
 * and resolves chapters. Pure; shared by the playback service and the UI.
 */
class BookTimeline(fileDurationsMs: List<Long>, chapterStarts: List<Pair<String, Long>>) {
    /** Start of each file in book-global ms. */
    private val fileStarts: LongArray
    val durationMs: Long

    init {
        val starts = LongArray(fileDurationsMs.size)
        var acc = 0L
        fileDurationsMs.forEachIndexed { i, d -> starts[i] = acc; acc += d }
        fileStarts = starts
        durationMs = acc
    }

    val chapters: List<Chapter> = chapterStarts
        .sortedBy { it.second }
        .let { sorted ->
            sorted.mapIndexed { i, (title, start) ->
                val end = if (i + 1 < sorted.size) sorted[i + 1].second else durationMs
                Chapter(i, title, start, maxOf(end, start))
            }
        }

    val fileCount get() = fileStarts.size

    fun fileStartMs(fileIndex: Int): Long = fileStarts.getOrElse(fileIndex) { durationMs }

    fun toGlobal(fileIndex: Int, offsetMs: Long): Long = fileStartMs(fileIndex) + offsetMs.coerceAtLeast(0)

    fun toFilePosition(globalMs: Long): FilePosition {
        if (fileStarts.isEmpty()) return FilePosition(0, 0)
        val g = globalMs.coerceIn(0, durationMs)
        var i = fileStarts.indexOfLast { it <= g }.coerceAtLeast(0)
        // At the very end, stay in the last file rather than pointing past it.
        if (i == fileStarts.lastIndex || g < fileStarts[i + 1]) return FilePosition(i, g - fileStarts[i])
        i = fileStarts.lastIndex
        return FilePosition(i, g - fileStarts[i])
    }

    fun chapterAt(globalMs: Long): Chapter? =
        chapters.lastOrNull { it.startMs <= globalMs } ?: chapters.firstOrNull()

    companion object {
        fun of(content: BookWithContent) = BookTimeline(
            content.sortedFiles.map { it.durationMs },
            content.sortedChapters.map { it.title to it.startMs },
        )
    }
}

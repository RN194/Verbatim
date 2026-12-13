package app.verbatim.chapters

import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** Reads exactly [length] bytes at [position] (big-endian buffer, ready to read), or null if the file is too short. */
internal fun FileChannel.readAt(position: Long, length: Int): ByteBuffer? {
    if (length < 0 || position < 0) return null
    val buf = ByteBuffer.allocate(length)
    while (buf.hasRemaining()) {
        val n = read(buf, position + buf.position())
        if (n < 0) return null
    }
    buf.flip()
    return buf
}

internal fun ByteBuffer.u8(): Int = get().toInt() and 0xFF
internal fun ByteBuffer.u16(): Int = getShort().toInt() and 0xFFFF
internal fun ByteBuffer.u32(): Long = getInt().toLong() and 0xFFFFFFFFL

/** Sorts, drops duplicate start times, trims titles and names blank ones "Chapter N". */
internal fun List<RawChapter>.normalized(): List<RawChapter> =
    sortedBy { it.startMs }
        .distinctBy { it.startMs }
        .mapIndexed { i, c ->
            val t = c.title.replace("\u0000", "").trim()
            RawChapter(t.ifEmpty { "Chapter ${i + 1}" }, c.startMs)
        }

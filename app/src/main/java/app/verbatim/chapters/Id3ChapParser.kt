package app.verbatim.chapters

import java.nio.channels.FileChannel
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

/** Reads ID3v2.3/2.4 CHAP frames (with TIT2 titles) from the start of an MP3. */
object Id3ChapParser {
    private const val MAX_TAG = 16 shl 20
    private val LATIN1 = StandardCharsets.ISO_8859_1

    fun parse(channel: FileChannel): List<RawChapter> = try {
        parseInternal(channel)
    } catch (e: Exception) {
        emptyList()
    }

    private fun parseInternal(ch: FileChannel): List<RawChapter> {
        val h = ch.readAt(0, 10) ?: return emptyList()
        val magic = ByteArray(3)
        h.get(magic)
        if (String(magic, LATIN1) != "ID3") return emptyList()
        val major = h.u8()
        h.u8() // revision
        val flags = h.u8()
        if (major != 3 && major != 4) return emptyList()
        if (major == 3 && flags and 0x80 != 0) return emptyList() // unsynchronised v2.3 tag
        val declared = syncsafe(h.u32())
        val len = minOf(declared, MAX_TAG.toLong(), ch.size() - 10).toInt()
        if (len <= 0) return emptyList()
        val tag = ch.readAt(10, len)?.array() ?: return emptyList()

        var start = 0L
        if (flags and 0x40 != 0 && tag.size >= 4) {
            start = if (major == 3) 4 + be32(tag, 0) else syncsafe(be32(tag, 0))
        }
        if (start < 0 || start > tag.size) return emptyList()

        val out = ArrayList<RawChapter>()
        frames(tag, start.toInt(), tag.size, major) { id, s, e ->
            if (id == "CHAP") chapter(tag, s, e, major)?.let { out.add(it) }
        }
        return out.normalized()
    }

    private fun chapter(d: ByteArray, s: Int, e: Int, major: Int): RawChapter? {
        var nul = s
        while (nul < e && d[nul] != 0.toByte()) nul++
        if (nul >= e) return null
        val elementId = String(d, s, nul - s, LATIN1)
        val q = nul + 1
        if (q + 16 > e) return null
        val startMs = be32(d, q) // then end time, start offset, end offset (unused)
        var title: String? = null
        frames(d, q + 16, e, major) { id, fs, fe -> if (id == "TIT2" && title == null) title = decodeText(d, fs, fe) }
        return RawChapter(title ?: elementId, startMs)
    }

    /** Iterates frames in d[from, to); calls [visit] with the frame ID and body bounds. Stops at padding. */
    private fun frames(d: ByteArray, from: Int, to: Int, major: Int, visit: (String, Int, Int) -> Unit) {
        var p = from
        while (p + 10 <= to) {
            if (d[p] == 0.toByte()) break
            val id = String(d, p, 4, LATIN1)
            val raw = be32(d, p + 4)
            val size = if (major == 4) syncsafe(raw) else raw
            var s = p + 10
            val e = s + size
            if (e > to) break
            if (major == 4 && d[p + 9].toInt() and 0x01 != 0) s += 4 // data length indicator
            if (s <= e) visit(id, s, e.toInt())
            p = e.toInt()
        }
    }

    /** Text frame body: encoding byte then text; keeps only text before the first terminator. */
    private fun decodeText(d: ByteArray, s: Int, e: Int): String {
        if (e <= s) return ""
        val cs: Charset = when (d[s].toInt()) {
            1 -> StandardCharsets.UTF_16 // BOM decides endianness
            2 -> StandardCharsets.UTF_16BE
            3 -> StandardCharsets.UTF_8
            else -> LATIN1
        }
        return String(d, s + 1, e - s - 1, cs).substringBefore('\u0000')
    }

    private fun be32(d: ByteArray, o: Int): Long {
        if (o + 4 > d.size) throw IndexOutOfBoundsException()
        return ((d[o].toLong() and 0xFF) shl 24) or ((d[o + 1].toLong() and 0xFF) shl 16) or
            ((d[o + 2].toLong() and 0xFF) shl 8) or (d[o + 3].toLong() and 0xFF)
    }

    private fun syncsafe(v: Long): Long =
        ((v shr 24) and 0x7F shl 21) or ((v shr 16) and 0x7F shl 14) or ((v shr 8) and 0x7F shl 7) or (v and 0x7F)
}

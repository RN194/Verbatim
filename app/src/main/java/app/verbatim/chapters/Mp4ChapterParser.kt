package app.verbatim.chapters

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

/** Minimal ISO-BMFF reader extracting chapters from .m4b/.m4a files without loading them into memory. */
object Mp4ChapterParser {
    private const val MAX_ENTRIES = 100_000
    private const val MAX_PAYLOAD = 16L shl 20

    private class Box(val type: String, val contentStart: Long, val end: Long)

    fun parse(channel: FileChannel): List<RawChapter> = try {
        parseInternal(channel)
    } catch (e: Exception) {
        emptyList()
    }

    private fun parseInternal(ch: FileChannel): List<RawChapter> {
        val size = ch.size()
        val moov = children(ch, 0, size).firstOrNull { it.type == "moov" } ?: return emptyList()
        val moovKids = children(ch, moov.contentStart, moov.end)
        val qt = try { quickTime(ch, moovKids).normalized() } catch (e: Exception) { emptyList() }
        if (qt.isNotEmpty()) return qt
        return try { chpl(ch, moovKids).normalized() } catch (e: Exception) { emptyList() }
    }

    // ---- box walking ----

    private fun children(ch: FileChannel, start: Long, end: Long): List<Box> {
        val out = ArrayList<Box>()
        var pos = start
        while (pos + 8 <= end && out.size < 10_000) {
            val h = ch.readAt(pos, 8) ?: break
            var size = h.u32()
            val tb = ByteArray(4)
            h.get(tb)
            var header = 8L
            if (size == 1L) { // 64-bit largesize follows the type
                size = ch.readAt(pos + 8, 8)?.getLong() ?: break
                header = 16
            } else if (size == 0L) { // box extends to the end of its parent
                size = end - pos
            }
            if (size < header) break
            val boxEnd = minOf(pos + size, end) // clamp truncated boxes
            out.add(Box(String(tb, StandardCharsets.ISO_8859_1), pos + header, boxEnd))
            pos = boxEnd
        }
        return out
    }

    private fun find(ch: FileChannel, parent: Box, vararg path: String): Box? {
        var cur = parent
        for (name in path) cur = children(ch, cur.contentStart, cur.end).firstOrNull { it.type == name } ?: return null
        return cur
    }

    private fun payload(ch: FileChannel, box: Box?): ByteBuffer? {
        if (box == null) return null
        val len = box.end - box.contentStart
        if (len < 0 || len > MAX_PAYLOAD) return null
        return ch.readAt(box.contentStart, len.toInt())
    }

    // ---- QuickTime chapter text track ----

    private fun quickTime(ch: FileChannel, moovKids: List<Box>): List<RawChapter> {
        val traks = moovKids.filter { it.type == "trak" }
        val ids = traks.firstNotNullOfOrNull { chapterTrackIds(ch, it) } ?: return emptyList()
        for (trak in traks) {
            if (trackId(ch, trak) in ids) {
                val r = readTextTrack(ch, trak)
                if (r.isNotEmpty()) return r
            }
        }
        return emptyList()
    }

    private fun chapterTrackIds(ch: FileChannel, trak: Box): Set<Long>? {
        val chap = find(ch, trak, "tref", "chap") ?: return null
        val p = payload(ch, chap) ?: return null
        val ids = HashSet<Long>()
        while (p.remaining() >= 4) ids.add(p.u32())
        return ids
    }

    private fun trackId(ch: FileChannel, trak: Box): Long {
        val p = payload(ch, find(ch, trak, "tkhd")) ?: return -1
        val version = p.u8()
        p.position(if (version == 1) 20 else 12) // after version/flags + creation + modification
        return p.u32()
    }

    private fun readTextTrack(ch: FileChannel, trak: Box): List<RawChapter> {
        val mdia = find(ch, trak, "mdia") ?: return emptyList()
        val mdhd = payload(ch, find(ch, mdia, "mdhd")) ?: return emptyList()
        mdhd.position(if (mdhd.u8() == 1) 20 else 12)
        val timescale = mdhd.u32()
        if (timescale <= 0) return emptyList()

        val stbl = find(ch, mdia, "minf", "stbl") ?: return emptyList()
        val kids = children(ch, stbl.contentStart, stbl.end)
        fun table(vararg types: String): Pair<String, ByteBuffer>? {
            val box = kids.firstOrNull { it.type in types } ?: return null
            val p = payload(ch, box) ?: return null
            p.position(4) // version/flags
            return box.type to p
        }

        // stsz: constant size or per-sample table
        val stsz = table("stsz")?.second ?: return emptyList()
        val constSize = stsz.u32()
        val n = stsz.u32()
        if (n <= 0 || n > MAX_ENTRIES) return emptyList()
        val sizes = LongArray(n.toInt()) { if (constSize != 0L) constSize else stsz.u32() }

        // stts: per-sample start times in media timescale units
        val stts = table("stts")?.second ?: return emptyList()
        val sttsCount = minOf(stts.u32(), (stts.remaining() / 8).toLong()).toInt()
        val starts = LongArray(sizes.size)
        var i = 0
        var t = 0L
        for (e in 0 until sttsCount) {
            val c = stts.u32()
            val d = stts.u32()
            var k = 0L
            while (k < c && i < starts.size) { starts[i++] = t; t += d; k++ }
        }

        // stsc: (first_chunk, samples_per_chunk) runs
        val stsc = table("stsc")?.second ?: return emptyList()
        val runs = minOf(stsc.u32(), (stsc.remaining() / 12).toLong()).toInt()
        if (runs <= 0) return emptyList()
        val firstChunk = LongArray(runs)
        val perChunk = LongArray(runs)
        for (r in 0 until runs) { firstChunk[r] = stsc.u32(); perChunk[r] = stsc.u32(); stsc.u32() }

        // stco (32-bit) or co64 (64-bit) chunk offsets
        val (type, co) = table("stco", "co64") ?: return emptyList()
        val width = if (type == "co64") 8 else 4
        val chunks = minOf(co.u32(), (co.remaining() / width).toLong(), MAX_ENTRIES.toLong()).toInt()
        val chunkOffsets = LongArray(chunks) { if (width == 8) co.getLong() else co.u32() }

        // Expand chunks into per-sample file offsets.
        val offsets = LongArray(sizes.size)
        var s = 0
        var run = 0
        for (c in 1..chunks) {
            while (run + 1 < runs && firstChunk[run + 1] <= c) run++
            var off = chunkOffsets[c - 1]
            var k = 0L
            while (k < perChunk[run] && s < offsets.size) { offsets[s] = off; off += sizes[s]; s++; k++ }
            if (s >= offsets.size) break
        }
        val count = minOf(s, i)

        val out = ArrayList<RawChapter>()
        for (j in 0 until count) {
            val title = readText(ch, offsets[j], sizes[j]) ?: continue
            out.add(RawChapter(title, starts[j] * 1000 / timescale))
        }
        return out
    }

    /** Text sample: uint16 length, text bytes, optional trailing atoms (ignored). */
    private fun readText(ch: FileChannel, offset: Long, sampleSize: Long): String? {
        var len = ch.readAt(offset, 2)?.u16() ?: return null
        if (sampleSize >= 2 && len > sampleSize - 2) len = (sampleSize - 2).toInt()
        val bytes = ByteArray(len)
        if (len > 0) ch.readAt(offset + 2, len)?.get(bytes) ?: return null
        val utf16 = bytes.size >= 2 &&
            ((bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) || (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()))
        val cs: Charset = if (utf16) StandardCharsets.UTF_16 else StandardCharsets.UTF_8 // UTF_16 honours the BOM
        return String(bytes, cs)
    }

    // ---- Nero chpl ----

    private fun chpl(ch: FileChannel, moovKids: List<Box>): List<RawChapter> {
        val udta = moovKids.firstOrNull { it.type == "udta" } ?: return emptyList()
        val p = payload(ch, find(ch, udta, "chpl")) ?: return emptyList()
        val version = p.u8()
        p.position(4) // flags
        if (version == 1) p.position(p.position() + 4) // reserved
        val count = p.u8()
        val out = ArrayList<RawChapter>()
        for (i in 0 until count) {
            if (p.remaining() < 9) break
            val ts = p.getLong() // 100 ns units
            val len = p.u8()
            if (p.remaining() < len) break
            val b = ByteArray(len)
            p.get(b)
            out.add(RawChapter(String(b, StandardCharsets.UTF_8), ts / 10_000))
        }
        return out
    }
}

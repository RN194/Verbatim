package app.verbatim.chapters

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Mp4ChapterParserTest {

    private fun cat(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        parts.forEach { out.write(it) }
        return out.toByteArray()
    }

    private fun u8(v: Int) = byteArrayOf(v.toByte())
    private fun u16(v: Int) = byteArrayOf((v shr 8).toByte(), v.toByte())
    private fun u32(v: Long) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())
    private fun u64(v: Long) = u32(v shr 32) + u32(v and 0xFFFFFFFFL)

    private fun box(type: String, vararg children: ByteArray): ByteArray {
        val body = cat(*children)
        return u32(8L + body.size) + type.toByteArray(StandardCharsets.ISO_8859_1) + body
    }

    private fun tkhd(id: Long) = box("tkhd", u32(0), u32(0), u32(0), u32(id), ByteArray(8))
    private fun mdhd(timescale: Long) = box("mdhd", u32(0), u32(0), u32(0), u32(timescale), u32(0))

    private fun chplBox(entries: List<Pair<String, Long>>): ByteArray {
        val body = ByteArrayOutputStream()
        entries.forEach { (title, ms) ->
            val t = title.toByteArray(StandardCharsets.UTF_8)
            body.write(u64(ms * 10_000)); body.write(u8(t.size)); body.write(t)
        }
        return box("udta", box("chpl", u32(0x01000000), u32(0), u8(entries.size), body.toByteArray()))
    }

    private fun textSample(title: String, trailingAtom: Boolean = false): ByteArray {
        val t = title.toByteArray(StandardCharsets.UTF_8)
        val s = u16(t.size) + t
        return if (trailingAtom) s + box("encd", u32(256)) else s
    }

    private val ftyp = box("ftyp", "M4B ".toByteArray(), u32(0))

    /** ftyp, mdat (with 4 text samples in 2 chunks), moov with audio trak + chapter text trak. */
    private fun quickTimeFile(chplTitles: List<Pair<String, Long>>? = null): ByteArray {
        val titles = listOf("Intro", "Chapter Two", "Zażółć", "End")
        val samples = titles.mapIndexed { i, t -> textSample(t, trailingAtom = i == 0) }
        val mdatBase = ftyp.size + 8L
        val chunk1 = cat(samples[0], samples[1])
        val chunk2 = cat(samples[2], samples[3])
        val mdat = box("mdat", chunk1, chunk2)
        val sizes = cat(*samples.map { u32(it.size.toLong()) }.toTypedArray())

        val stbl = box(
            "stbl",
            box("stts", u32(0), u32(2), u32(2), u32(6000), u32(2), u32(3000)),
            box("stsz", u32(0), u32(0), u32(4), sizes),
            box("stsc", u32(0), u32(1), u32(1), u32(2), u32(1)),
            box("stco", u32(0), u32(2), u32(mdatBase), u32(mdatBase + chunk1.size)),
        )
        val textTrak = box("trak", tkhd(2), box("mdia", mdhd(600), box("minf", stbl)))
        val audioTrak = box("trak", tkhd(1), box("tref", box("chap", u32(2))), box("mdia", mdhd(44100)))
        val moov = if (chplTitles != null) box("moov", audioTrak, textTrak, chplBox(chplTitles))
        else box("moov", audioTrak, textTrak)
        return cat(ftyp, mdat, moov)
    }

    private fun parse(bytes: ByteArray): List<RawChapter> {
        val f = File.createTempFile("verbatim", ".bin")
        try {
            f.writeBytes(bytes)
            FileInputStream(f).use { return Mp4ChapterParser.parse(it.channel) }
        } finally {
            f.delete()
        }
    }

    @Test
    fun chplOnly() {
        val file = cat(ftyp, box("moov", chplBox(listOf("One" to 0L, "Two" to 60_000L, "Three" to 125_500L))))
        assertEquals(
            listOf(RawChapter("One", 0), RawChapter("Two", 60_000), RawChapter("Three", 125_500)),
            parse(file),
        )
    }

    @Test
    fun quickTimeTextTrack() {
        assertEquals(
            listOf(
                RawChapter("Intro", 0),
                RawChapter("Chapter Two", 10_000),
                RawChapter("Zażółć", 20_000),
                RawChapter("End", 25_000),
            ),
            parse(quickTimeFile()),
        )
    }

    @Test
    fun quickTimeWinsOverChpl() {
        val result = parse(quickTimeFile(listOf("X" to 0L, "Y" to 5_000L)))
        assertEquals(4, result.size)
        assertEquals("Intro", result[0].title)
    }

    @Test
    fun blankTitleBecomesChapterN() {
        val file = cat(ftyp, box("moov", chplBox(listOf("A" to 0L, "  " to 1_000L))))
        assertEquals("Chapter 2", parse(file)[1].title)
    }

    @Test
    fun garbageGivesEmpty() {
        assertTrue(parse(ByteArray(0)).isEmpty())
        assertTrue(parse(ByteArray(500) { (it * 37 + 11).toByte() }).isEmpty())
        // moov claiming a huge size, truncated
        assertTrue(parse(cat(u32(0x7FFFFFFFL), "moov".toByteArray(), ByteArray(20) { 0x7F })).isEmpty())
    }
}

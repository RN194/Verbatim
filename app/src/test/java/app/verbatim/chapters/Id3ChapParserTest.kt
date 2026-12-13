package app.verbatim.chapters

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Id3ChapParserTest {

    private fun cat(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        parts.forEach { out.write(it) }
        return out.toByteArray()
    }

    private fun u32(v: Long) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())
    private fun syncsafe(v: Int) = byteArrayOf(((v shr 21) and 0x7F).toByte(), ((v shr 14) and 0x7F).toByte(), ((v shr 7) and 0x7F).toByte(), (v and 0x7F).toByte())
    private fun latin1(s: String) = s.toByteArray(StandardCharsets.ISO_8859_1)

    private fun frame(major: Int, id: String, body: ByteArray): ByteArray {
        val size = if (major == 4) syncsafe(body.size) else u32(body.size.toLong())
        return latin1(id) + size + byteArrayOf(0, 0) + body
    }

    private fun tit2Latin1(s: String) = byteArrayOf(0) + latin1(s) + byteArrayOf(0)
    private fun tit2Utf16(s: String) = byteArrayOf(1) + s.toByteArray(StandardCharsets.UTF_16) + byteArrayOf(0, 0) // UTF_16 writes a BOM

    private fun chap(major: Int, elementId: String, startMs: Long, title: ByteArray?): ByteArray {
        val sub = if (title != null) frame(major, "TIT2", title) else ByteArray(0)
        return frame(major, "CHAP", cat(latin1(elementId), byteArrayOf(0), u32(startMs), u32(startMs + 1000), u32(-1L), u32(-1L), sub))
    }

    private fun tag(major: Int, vararg frames: ByteArray): ByteArray {
        val body = cat(*frames, ByteArray(10)) // padding
        return cat(latin1("ID3"), byteArrayOf(major.toByte(), 0, 0), syncsafe(body.size), body, ByteArray(100) { 0x55 })
    }

    private fun parse(bytes: ByteArray): List<RawChapter> {
        val f = File.createTempFile("verbatim", ".mp3")
        try {
            f.writeBytes(bytes)
            FileInputStream(f).use { return Id3ChapParser.parse(it.channel) }
        } finally {
            f.delete()
        }
    }

    @Test
    fun v23Chapters() {
        val t = tag(
            3,
            frame(3, "TIT2", tit2Latin1("Book title")),
            chap(3, "ch1", 0, tit2Latin1("Opening")),
            chap(3, "ch2", 90_000, tit2Latin1("Middle")),
            chap(3, "ch3", 200_000, null),
        )
        assertEquals(
            listOf(RawChapter("Opening", 0), RawChapter("Middle", 90_000), RawChapter("ch3", 200_000)),
            parse(t),
        )
    }

    @Test
    fun v24ChaptersWithUtf16Title() {
        val t = tag(
            4,
            chap(4, "c2", 30_000, tit2Latin1("Second")),
            chap(4, "c1", 0, tit2Utf16("Привет")),
        )
        assertEquals(listOf(RawChapter("Привет", 0), RawChapter("Second", 30_000)), parse(t))
    }

    @Test
    fun v24Utf8Title() {
        val t = tag(4, chap(4, "c1", 5, byteArrayOf(3) + "Café".toByteArray(StandardCharsets.UTF_8)))
        assertEquals(listOf(RawChapter("Café", 5)), parse(t))
    }

    @Test
    fun noTagGivesEmpty() {
        assertTrue(parse(ByteArray(300) { 0x42 }).isEmpty())
        assertTrue(parse(ByteArray(0)).isEmpty())
    }

    @Test
    fun truncatedTagDoesNotThrow() {
        val t = tag(3, chap(3, "a", 0, tit2Latin1("A")))
        parse(t.copyOf(30)) // must not throw
    }
}

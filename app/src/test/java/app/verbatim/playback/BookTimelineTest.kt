package app.verbatim.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class BookTimelineTest {
    private val timeline = BookTimeline(
        fileDurationsMs = listOf(10_000, 20_000, 5_000),
        chapterStarts = listOf("B" to 12_000L, "A" to 0L, "C" to 30_000L),
    )

    @Test fun duration() = assertEquals(35_000, timeline.durationMs)

    @Test fun globalToFile() {
        assertEquals(FilePosition(0, 0), timeline.toFilePosition(0))
        assertEquals(FilePosition(1, 0), timeline.toFilePosition(10_000))
        assertEquals(FilePosition(1, 5_000), timeline.toFilePosition(15_000))
        assertEquals(FilePosition(2, 5_000), timeline.toFilePosition(35_000))
        assertEquals(FilePosition(2, 5_000), timeline.toFilePosition(99_000))
    }

    @Test fun fileToGlobal() = assertEquals(32_000, timeline.toGlobal(2, 2_000))

    @Test fun chaptersSortedWithEnds() {
        assertEquals(listOf("A", "B", "C"), timeline.chapters.map { it.title })
        assertEquals(12_000, timeline.chapters[0].endMs)
        assertEquals(35_000, timeline.chapters[2].endMs)
        assertEquals("B", timeline.chapterAt(29_999)?.title)
    }
}

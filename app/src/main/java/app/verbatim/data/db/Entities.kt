package app.verbatim.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

/**
 * One audiobook: either a single .m4b file or a folder of .mp3 files.
 * [id] is the SAF document URI of the .m4b file or of the mp3 folder, which is stable across rescans.
 * All times are book-global milliseconds.
 */
@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val id: String,
    /** Tree URI of the library folder the user picked that contains this book. */
    val rootUri: String,
    val title: String,
    val author: String?,
    /** Absolute path of the cached cover image in app storage, if the tags had one. */
    val coverPath: String?,
    val durationMs: Long,
    /** Change detector: file count, sizes and last-modified times. Rescans skip unchanged books. */
    val signature: String,
    val positionMs: Long = 0,
    val speed: Float = 1f,
    /** 0 = never played. */
    val lastPlayedAt: Long = 0,
    val addedAt: Long = System.currentTimeMillis(),
)

/** One audio file of a book, in play order. An .m4b book has exactly one. */
@Entity(
    tableName = "book_files",
    primaryKeys = ["bookId", "idx"],
    foreignKeys = [ForeignKey(BookEntity::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("bookId")],
)
data class BookFileEntity(
    val bookId: String,
    @ColumnInfo(name = "idx") val index: Int,
    val uri: String,
    val durationMs: Long,
)

/** A chapter starting at [startMs] (book-global). It ends where the next chapter starts, or at the book's end. */
@Entity(
    tableName = "chapters",
    primaryKeys = ["bookId", "idx"],
    foreignKeys = [ForeignKey(BookEntity::class, ["id"], ["bookId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("bookId")],
)
data class ChapterEntity(
    val bookId: String,
    @ColumnInfo(name = "idx") val index: Int,
    val title: String,
    val startMs: Long,
)

data class BookWithContent(
    @Embedded val book: BookEntity,
    @Relation(parentColumn = "id", entityColumn = "bookId")
    val files: List<BookFileEntity>,
    @Relation(parentColumn = "id", entityColumn = "bookId")
    val chapters: List<ChapterEntity>,
) {
    val sortedFiles get() = files.sortedBy { it.index }
    val sortedChapters get() = chapters.sortedBy { it.index }
}

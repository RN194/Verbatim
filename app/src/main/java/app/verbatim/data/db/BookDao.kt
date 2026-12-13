package app.verbatim.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM books ORDER BY lastPlayedAt DESC, title COLLATE NOCASE ASC")
    fun observeBooks(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books")
    suspend fun allBooks(): List<BookEntity>

    @Query("SELECT * FROM books WHERE id = :id")
    fun observeBook(id: String): Flow<BookEntity?>

    @Transaction
    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun bookWithContent(id: String): BookWithContent?

    @Transaction
    @Query("SELECT * FROM books WHERE id = :id")
    fun observeBookWithContent(id: String): Flow<BookWithContent?>

    @Query("SELECT * FROM books WHERE lastPlayedAt > 0 ORDER BY lastPlayedAt DESC LIMIT 1")
    suspend fun lastPlayedBook(): BookEntity?

    @Query("UPDATE books SET positionMs = :positionMs, lastPlayedAt = :at WHERE id = :id")
    suspend fun updatePosition(id: String, positionMs: Long, at: Long = System.currentTimeMillis())

    @Query("UPDATE books SET speed = :speed WHERE id = :id")
    suspend fun updateSpeed(id: String, speed: Float)

    @Query("DELETE FROM books WHERE id IN (:ids)")
    suspend fun deleteBooks(ids: List<String>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBook(book: BookEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFiles(files: List<BookFileEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChapters(chapters: List<ChapterEntity>)

    @Query("DELETE FROM book_files WHERE bookId = :bookId")
    suspend fun deleteFiles(bookId: String)

    @Query("DELETE FROM chapters WHERE bookId = :bookId")
    suspend fun deleteChapters(bookId: String)

    /**
     * Inserts or replaces a scanned book with its files and chapters.
     * Keeps playback state (position, speed, last played, added date) of an existing book with the same id.
     */
    @Transaction
    suspend fun upsertScanned(book: BookEntity, files: List<BookFileEntity>, chapters: List<ChapterEntity>) {
        val existing = bookWithContent(book.id)?.book
        val merged = if (existing == null) book else book.copy(
            positionMs = existing.positionMs.coerceAtMost(book.durationMs),
            speed = existing.speed,
            lastPlayedAt = existing.lastPlayedAt,
            addedAt = existing.addedAt,
        )
        // REPLACE on books would cascade-delete children, so clear and reinsert them explicitly.
        deleteFiles(book.id)
        deleteChapters(book.id)
        insertBook(merged)
        insertFiles(files)
        insertChapters(chapters)
    }
}

package app.verbatim.data.scan

import android.content.Context
import android.net.Uri
import app.verbatim.chapters.Id3ChapParser
import app.verbatim.chapters.Mp4ChapterParser
import app.verbatim.data.db.BookDao
import app.verbatim.data.db.BookEntity
import app.verbatim.data.db.BookFileEntity
import app.verbatim.data.db.ChapterEntity
import app.verbatim.data.settings.SettingsRepository
import app.verbatim.di.AppScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "LibraryScanner"

private fun sha1(s: String): String =
    MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

/** A book found on disk, before its metadata has been read. */
private class Candidate(
    val id: String,
    val rootUri: String,
    val fallbackTitle: String,
    val files: List<SafFile>,
    val isM4b: Boolean,
) {
    val signature: String by lazy {
        sha1(files.joinToString("\n") { "${it.name}|${it.size}|${it.lastModified}" })
    }
}

@Singleton
class LibraryScanner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val bookDao: BookDao,
    private val settings: SettingsRepository,
    @AppScope private val scope: CoroutineScope,
) {
    private val running = AtomicBoolean(false)
    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val reader = MetadataReader(context)
    private val coversDir = File(context.filesDir, "covers")

    /** Pending request that arrived while a scan was running (e.g. a folder was just added). */
    private val pending = AtomicBoolean(false)

    /** Launches a full scan of all library folders in the app scope. If one is running, another follows it. */
    fun rescan() {
        pending.set(true)
        if (!running.compareAndSet(false, true)) return
        _isScanning.value = true
        scope.launch(Dispatchers.IO) {
            try {
                while (pending.getAndSet(false)) {
                    try {
                        scanAll()
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        android.util.Log.e(TAG, "Scan failed", e)
                    }
                }
            } finally {
                _isScanning.value = false
                running.set(false)
            }
        }
    }

    private suspend fun scanAll() {
        val folders = settings.settings.first().folders
        val existing = bookDao.allBooks().associateBy { it.id }
        val found = HashSet<String>()
        val walkedRoots = HashSet<String>()
        val candidates = ArrayList<Candidate>()

        for (root in folders) {
            val dirs = withContext(Dispatchers.IO) {
                runCatching { SafWalker.walk(context.contentResolver, Uri.parse(root)) }.getOrNull()
            }
            if (dirs == null) {
                android.util.Log.w(TAG, "Root unreadable, keeping its books: $root")
                // Keep this root's books untouched.
                existing.values.filter { it.rootUri == root }.forEach { found += it.id }
                continue
            }
            walkedRoots += root
            for (dir in dirs) {
                for (f in dir.m4b) {
                    candidates += Candidate(f.uri.toString(), root, f.name.substringBeforeLast('.'), listOf(f), true)
                }
                if (dir.mp3.isNotEmpty()) {
                    candidates += Candidate(dir.uri.toString(), root, dir.name, dir.mp3.sortedWith { a, b -> naturalCompare(a.name, b.name) }, false)
                }
            }
        }

        candidates.forEach { found += it.id }
        val sem = Semaphore(4)
        coroutineScope {
            candidates.map { c ->
                async {
                    sem.withPermit {
                        val old = existing[c.id]
                        if (old != null && old.signature == c.signature && old.rootUri == c.rootUri) return@withPermit
                        try {
                            val (book, files, chapters) = build(c)
                            bookDao.upsertScanned(book, files, chapters)
                        } catch (e: Exception) {
                            if (e is kotlinx.coroutines.CancellationException) throw e
                            android.util.Log.w(TAG, "Skipping unreadable book ${c.id}", e)
                        }
                    }
                }
            }.awaitAll()
        }

        val stale = existing.values.filter { it.rootUri !in folders || (it.rootUri in walkedRoots && it.id !in found) }
        if (stale.isNotEmpty()) {
            bookDao.deleteBooks(stale.map { it.id })
            stale.forEach { coverFile(it.id).delete() }
        }
    }

    private fun build(c: Candidate): Triple<BookEntity, List<BookFileEntity>, List<ChapterEntity>> =
        if (c.isM4b) buildM4b(c) else buildMp3(c)

    private fun buildM4b(c: Candidate): Triple<BookEntity, List<BookFileEntity>, List<ChapterEntity>> {
        val file = c.files.single()
        val meta = reader.read(file.uri) ?: error("unreadable ${file.name}")
        val title = meta.album ?: meta.title ?: c.fallbackTitle
        val raw = reader.chapters(file.uri) { Mp4ChapterParser.parse(it) }
        val chapters = raw.ifEmpty { listOf(app.verbatim.chapters.RawChapter(title, 0)) }
            .mapIndexed { i, ch -> ChapterEntity(c.id, i, ch.title, ch.startMs) }
        val cover = saveCover(c.id, reader.cover(file.uri))
        val book = BookEntity(c.id, c.rootUri, title, meta.author, cover, meta.durationMs, c.signature)
        return Triple(book, listOf(BookFileEntity(c.id, 0, file.uri.toString(), meta.durationMs)), chapters)
    }

    private fun buildMp3(c: Candidate): Triple<BookEntity, List<BookFileEntity>, List<ChapterEntity>> {
        val metas = c.files.map { it to reader.read(it.uri) }
        val sorted = metas.sortedWith(
            compareBy<Pair<SafFile, FileMeta?>> { it.second?.disc ?: Int.MAX_VALUE }
                .thenBy { it.second?.track ?: Int.MAX_VALUE }
                .thenComparator { a, b -> naturalCompare(a.first.name, b.first.name) },
        )
        val title = sorted.firstNotNullOfOrNull { it.second?.album ?: it.second?.title } ?: c.fallbackTitle
        val author = sorted.firstNotNullOfOrNull { it.second?.author }

        val fileEntities = ArrayList<BookFileEntity>()
        val perFile = ArrayList<List<app.verbatim.chapters.RawChapter>>()
        val starts = ArrayList<Long>()
        var offset = 0L
        sorted.forEachIndexed { i, (f, m) ->
            starts += offset
            val d = m?.durationMs ?: 0L
            fileEntities += BookFileEntity(c.id, i, f.uri.toString(), d)
            perFile += reader.chapters(f.uri) { Id3ChapParser.parse(it) }
            offset += d
        }

        val hasChap = perFile.any { it.isNotEmpty() }
        val chapters = ArrayList<ChapterEntity>()
        sorted.forEachIndexed { i, (f, m) ->
            val raw = perFile[i]
            if (hasChap && raw.isNotEmpty()) {
                raw.forEach { chapters += ChapterEntity(c.id, chapters.size, it.title, starts[i] + it.startMs) }
            } else {
                val t = m?.title ?: f.name.substringBeforeLast('.')
                chapters += ChapterEntity(c.id, chapters.size, t, starts[i])
            }
        }

        var coverBytes: ByteArray? = null
        for ((f, _) in sorted) {
            coverBytes = reader.cover(f.uri)
            if (coverBytes != null) break
        }
        val cover = saveCover(c.id, coverBytes)
        val book = BookEntity(c.id, c.rootUri, title, author, cover, offset, c.signature)
        return Triple(book, fileEntities, chapters)
    }

    private fun coverFile(bookId: String) = File(coversDir, "${sha1(bookId)}.img")

    private fun saveCover(bookId: String, bytes: ByteArray?): String? {
        val f = coverFile(bookId)
        if (bytes == null || bytes.isEmpty()) {
            f.delete()
            return null
        }
        return runCatching {
            coversDir.mkdirs()
            f.writeBytes(bytes)
            f.absolutePath
        }.getOrNull()
    }
}

/** Compares strings treating digit runs as numbers, case-insensitively ("2" < "10"). */
internal fun naturalCompare(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        if (a[i].isDigit() && b[j].isDigit()) {
            var ei = i
            while (ei < a.length && a[ei].isDigit()) ei++
            var ej = j
            while (ej < b.length && b[ej].isDigit()) ej++
            val na = a.substring(i, ei).trimStart('0')
            val nb = b.substring(j, ej).trimStart('0')
            if (na.length != nb.length) return na.length - nb.length
            val c = na.compareTo(nb)
            if (c != 0) return c
            i = ei
            j = ej
        } else {
            val c = a[i].lowercaseChar().compareTo(b[j].lowercaseChar())
            if (c != 0) return c
            i++
            j++
        }
    }
    return (a.length - i) - (b.length - j)
}

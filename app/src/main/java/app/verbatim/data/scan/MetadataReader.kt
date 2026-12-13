package app.verbatim.data.scan

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import app.verbatim.chapters.RawChapter
import java.io.FileInputStream
import java.nio.channels.FileChannel

data class FileMeta(
    val album: String?,
    val title: String?,
    val author: String?,
    val disc: Int?,
    val track: Int?,
    val durationMs: Long,
)

/** Reads tags, covers and raw chapters from audio documents. */
class MetadataReader(private val context: Context) {

    /** Returns null if the file cannot be read at all. */
    fun read(uri: Uri): FileMeta? = withRetriever(uri) { r ->
        fun key(k: Int) = r.extractMetadata(k)?.trim()?.takeIf { it.isNotEmpty() }
        FileMeta(
            album = key(MediaMetadataRetriever.METADATA_KEY_ALBUM),
            title = key(MediaMetadataRetriever.METADATA_KEY_TITLE),
            author = key(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?: key(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                ?: key(MediaMetadataRetriever.METADATA_KEY_AUTHOR),
            disc = leadingInt(key(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER)),
            track = leadingInt(key(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)),
            durationMs = key(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L,
        )
    }

    fun cover(uri: Uri): ByteArray? = withRetriever(uri) { it.embeddedPicture }

    /** Runs [parse] on a read channel of [uri]; empty list on any failure. */
    fun chapters(uri: Uri, parse: (FileChannel) -> List<RawChapter>): List<RawChapter> = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")!!.use { pfd ->
            FileInputStream(pfd.fileDescriptor).channel.use { parse(it) }
        }
    }.getOrDefault(emptyList())

    private fun <T> withRetriever(uri: Uri, block: (MediaMetadataRetriever) -> T?): T? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(context, uri)
            block(r)
        } catch (e: Exception) {
            android.util.Log.w("MetadataReader", "Cannot read $uri", e)
            null
        } finally {
            runCatching { r.release() }
        }
    }

    private fun leadingInt(s: String?): Int? = s?.takeWhile { it.isDigit() }?.toIntOrNull()
}

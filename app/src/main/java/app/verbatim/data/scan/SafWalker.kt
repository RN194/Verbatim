package app.verbatim.data.scan

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document

/** A file found in a SAF tree. */
data class SafFile(val name: String, val uri: Uri, val size: Long, val lastModified: Long)

/** A directory that directly contains audio files, with its audio files split by kind. */
data class SafDir(val uri: Uri, val name: String, val m4b: List<SafFile>, val mp3: List<SafFile>)

/** Recursive SAF tree walker using raw [DocumentsContract] queries (much faster than DocumentFile). */
object SafWalker {
    private val COLUMNS = arrayOf(
        Document.COLUMN_DOCUMENT_ID,
        Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_MIME_TYPE,
        Document.COLUMN_SIZE,
        Document.COLUMN_LAST_MODIFIED,
    )

    /** Returns all directories containing audio files, or null if the root itself could not be read. */
    fun walk(resolver: ContentResolver, treeUri: Uri): List<SafDir>? {
        val rootId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return null
        val out = ArrayList<SafDir>()
        val rootName = rootId.substringAfterLast('/').substringAfter(':')
        return if (walkDir(resolver, treeUri, rootId, rootName, out, isRoot = true)) out else null
    }

    private fun walkDir(
        resolver: ContentResolver,
        tree: Uri,
        docId: String,
        name: String,
        out: MutableList<SafDir>,
        isRoot: Boolean,
    ): Boolean {
        val m4b = ArrayList<SafFile>()
        val mp3 = ArrayList<SafFile>()
        val subDirs = ArrayList<Pair<String, String>>()
        try {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            val cursor = resolver.query(children, COLUMNS, null, null, null) ?: return false
            cursor.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val n = c.getString(1) ?: continue
                    if (n.startsWith('.')) continue
                    val mime = c.getString(2)
                    if (mime == Document.MIME_TYPE_DIR) {
                        subDirs += id to n
                        continue
                    }
                    val ext = n.substringAfterLast('.', "").lowercase()
                    if (ext != "m4b" && ext != "mp3") continue
                    val file = SafFile(
                        n,
                        DocumentsContract.buildDocumentUriUsingTree(tree, id),
                        if (c.isNull(3)) 0 else c.getLong(3),
                        if (c.isNull(4)) 0 else c.getLong(4),
                    )
                    if (ext == "m4b") m4b += file else mp3 += file
                }
            }
        } catch (e: Exception) {
            android.util.Log.w("SafWalker", "Cannot list $docId", e)
            if (isRoot) return false
            return true // unreadable sub folder: skip it, the rest of the tree is still valid
        }
        if (m4b.isNotEmpty() || mp3.isNotEmpty()) {
            out += SafDir(DocumentsContract.buildDocumentUriUsingTree(tree, docId), name, m4b, mp3)
        }
        for ((id, n) in subDirs) walkDir(resolver, tree, id, n, out, isRoot = false)
        return true
    }
}

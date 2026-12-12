package com.purefiles.explorer.integration

import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document as Doc
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructStat
import android.webkit.MimeTypeMap
import com.purefiles.explorer.R
import com.purefiles.explorer.core.storage.DocumentPaths
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

private const val ROOT = "downloads"
private val roots = arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE,
    Root.COLUMN_SUMMARY, Root.COLUMN_FLAGS, Root.COLUMN_ICON, Root.COLUMN_MIME_TYPES)
private val columns = arrayOf(Doc.COLUMN_DOCUMENT_ID, Doc.COLUMN_DISPLAY_NAME, Doc.COLUMN_MIME_TYPE,
    Doc.COLUMN_SIZE, Doc.COLUMN_LAST_MODIFIED, Doc.COLUMN_FLAGS)

class DownloadsProvider : DocumentsProvider() {
    private val paths by lazy {
        DocumentPaths(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS))
    }

    override fun onCreate() = true

    private data class Entry(val relative: String, val file: File, val stat: StructStat) {
        val directory = OsConstants.S_ISDIR(stat.st_mode)
        // Bind a grant to the file identity as well as the name.
        val id = if (relative.isEmpty()) ROOT else "${stat.st_ino}:$relative"
    }

    private fun inspect(relative: String): Entry {
        try {
            if (!Environment.isExternalStorageManager()) throw FileNotFoundException()
            val file = paths.resolve(relative)
            val stat = Os.lstat(file.path)
            if (!OsConstants.S_ISDIR(stat.st_mode) && !OsConstants.S_ISREG(stat.st_mode))
                throw FileNotFoundException()
            return Entry(relative, file, stat)
        } catch (_: ErrnoException) {
            throw FileNotFoundException()
        } catch (_: IOException) {
            throw FileNotFoundException()
        } catch (_: SecurityException) {
            throw FileNotFoundException()
        }
    }

    private fun entry(id: String): Entry {
        if (id == ROOT) return inspect("")
        if (id.length > 4120 || ':' !in id) throw FileNotFoundException()
        return inspect(id.substringAfter(':')).takeIf { it.id == id } ?: throw FileNotFoundException()
    }

    private fun MatrixCursor.row(values: Map<String, Any?>) {
        addRow(columnNames.map { values[it] })
    }

    override fun queryRoots(projection: Array<out String>?) = MatrixCursor(projection ?: roots).apply {
        try { entry(ROOT) } catch (_: FileNotFoundException) { return@apply }
        row(mapOf(Root.COLUMN_ROOT_ID to ROOT, Root.COLUMN_DOCUMENT_ID to ROOT,
            Root.COLUMN_TITLE to "PureFiles", Root.COLUMN_SUMMARY to context!!.getString(R.string.documents_root),
            Root.COLUMN_FLAGS to Root.FLAG_LOCAL_ONLY, Root.COLUMN_ICON to R.mipmap.ic_launcher,
            Root.COLUMN_MIME_TYPES to "*/*"))
    }

    private fun MatrixCursor.append(item: Entry) {
        val mime = if (item.directory) Doc.MIME_TYPE_DIR else
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(item.file.extension.lowercase())
                ?: "application/octet-stream"
        row(mapOf(Doc.COLUMN_DOCUMENT_ID to item.id, Doc.COLUMN_DISPLAY_NAME to item.file.name,
            Doc.COLUMN_MIME_TYPE to mime, Doc.COLUMN_SIZE to item.stat.st_size.takeUnless { item.directory },
            Doc.COLUMN_LAST_MODIFIED to item.stat.st_mtime * 1000L,
            Doc.COLUMN_FLAGS to if (item.directory) Doc.FLAG_DIR_BLOCKS_OPEN_DOCUMENT_TREE else 0))
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?) =
        MatrixCursor(projection ?: columns).apply { append(entry(documentId)) }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?) =
        MatrixCursor(projection ?: columns).apply {
            val parent = entry(parentDocumentId)
            if (!parent.directory) throw FileNotFoundException()
            val prefix = if (parent.relative.isEmpty()) "" else parent.relative + "/"
            for (name in parent.file.list() ?: throw FileNotFoundException()) {
                try { append(inspect(prefix + name)) } catch (_: FileNotFoundException) {
                    // Inaccessible, hidden or removed while listing.
                }
            }
        }

    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean = try {
        val parent = entry(parentDocumentId)
        val child = entry(documentId)
        parent.directory && parent.file != child.file && child.file.toPath().startsWith(parent.file.toPath())
    } catch (_: FileNotFoundException) { false }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException()
        signal?.throwIfCanceled()
        val item = entry(documentId)
        if (item.directory) throw FileNotFoundException()
        try {
            val fd = Os.open(item.file.path, OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW or OsConstants.O_NONBLOCK, 0)
            try {
                val actual = Os.fstat(fd)
                if (!OsConstants.S_ISREG(actual.st_mode) || actual.st_dev != item.stat.st_dev ||
                    actual.st_ino != item.stat.st_ino || entry(documentId).file != item.file)
                    throw FileNotFoundException()
                signal?.throwIfCanceled()
                return ParcelFileDescriptor.dup(fd)
            } finally { Os.close(fd) }
        } catch (_: ErrnoException) {
            throw FileNotFoundException()
        }
    }
}

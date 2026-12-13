package com.purefiles.explorer.integration

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.graphics.createBitmap
import com.purefiles.explorer.core.operations.availableBytes
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Process
import android.provider.DocumentsContract as Documents
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.UUID

data class Incoming(val uri: Uri, val mime: String, val name: String, val size: Long?)
data class Preview(val text: String? = null, val bom: Boolean = false, val bitmap: Bitmap? = null, val page: Int = 0, val pages: Int = 0,
    val entries: List<String>? = null)
data class Destination(val uri: Uri, val name: String)

class IncomingStore(private val context: Context) {
    private val resolver = context.contentResolver

    private fun readable(uri: Uri) {
        externalSource(uri, context.packageName + ".open")
        if (context.checkUriPermission(uri, Process.myPid(), Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException()
        }
    }

    fun inspect(uri: Uri, expected: String): Incoming {
        readable(uri)
        val actual = mimeType(resolver.getType(uri))
        require('*' !in actual && actual != Documents.Document.MIME_TYPE_DIR)
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(actual) ?: "bin"
        val fallback = "file-${UUID.randomUUID()}.$ext"
        fun checked(name: String, size: Long?): Incoming {
            val type = resolvedType(name, actual) ?: actual
            require(accepts(expected, actual) || resolvedType(name, expected) == type)
            return Incoming(uri, if (expected in previewTypes || expected in mediaViewTypes) type else actual, name, size)
        }
        val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        resolver.query(uri, columns, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val name = cursor.getColumnIndex(columns[0]).takeIf { it >= 0 }?.let(cursor::getString)
                val size = cursor.getColumnIndex(columns[1]).takeIf { it >= 0 && !cursor.isNull(it) }
                    ?.let(cursor::getLong)?.takeIf { it >= 0 }
                return checked(importName(name, fallback), size)
            }
        }
        return checked(fallback, null)
    }

    suspend fun preview(file: Incoming, page: Int = 0): Preview {
        require(file.mime in previewTypes)
        if (file.mime == "application/pdf") {
            val fd = requireNotNull(resolver.openFileDescriptor(file.uri, "r"))
            return renderPdf(fd, page)
        }
        if (file.mime == "application/zip" || file.mime == DOCX || file.mime == ODT) {
            val limit = 128L * 1024 * 1024
            require((file.size ?: 0) <= limit)
            val temp = java.io.File.createTempFile("preview", ".zip", context.cacheDir)
            try {
                requireNotNull(resolver.openInputStream(file.uri)).use { input ->
                    temp.outputStream().use { output ->
                        val buffer = ByteArray(65536)
                        var bytes = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            bytes += n
                            require(bytes <= limit && availableBytes(context.cacheDir) > 8388608 + n)
                            output.write(buffer, 0, n)
                        }
                    }
                }
                if (file.mime != "application/zip") return Preview(text = documentText(temp, file.mime == ODT))
                return Preview(entries = com.purefiles.explorer.core.operations.zipContents(temp))
            } finally { temp.delete() }
        }
        if (file.mime == "text/plain" || file.mime in sourceTypes) {
            val limit = 1024 * 1024
            if ((file.size ?: 0) > limit) throw TextLimit()
            val out = ByteArrayOutputStream()
            requireNotNull(resolver.openInputStream(file.uri)).use { input ->
                val buffer = ByteArray(16384)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (out.size() + n > limit) throw TextLimit()
                    out.write(buffer, 0, n)
                }
            }
            val text = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(out.toByteArray())).toString()
            require('\u0000' !in text)
            return Preview(text = text.removePrefix("\uFEFF"), bom = text.startsWith("\uFEFF"))
        }
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, file.uri)) { decoder, info, _ ->
            require(info.mimeType == file.mime)
            val longest = maxOf(info.size.width, info.size.height)
            val ratio = minOf(1.0, 2048.0 / longest)
            decoder.setTargetSize(maxOf(1, (info.size.width * ratio).toInt()),
                maxOf(1, (info.size.height * ratio).toInt()))
        }
        return Preview(bitmap = bitmap)
    }

    fun destination(tree: Uri): Destination {
        externalSource(tree, context.packageName + ".open")
        require(Documents.isTreeUri(tree))
        val root = Documents.buildDocumentUriUsingTree(tree, Documents.getTreeDocumentId(tree))
        val name = resolver.query(root, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        return Destination(root, requireNotNull(name))
    }

    suspend fun save(file: Incoming, dest: Destination, progress: (Long) -> Unit): String {
        readable(file.uri)
        return writeNew(file, dest, progress) { requireNotNull(resolver.openInputStream(file.uri)) }
    }

    suspend fun saveText(file: Incoming, tree: Uri, text: String, bom: Boolean): String {
        require(file.mime == "text/plain")
        val bytes = editorBytes(text, bom)
        return writeNew(file.copy(size = bytes.size.toLong()), destination(tree), {}) { bytes.inputStream() }
    }

    private suspend fun writeNew(file: Incoming, dest: Destination, progress: (Long) -> Unit,
                                 source: () -> java.io.InputStream): String {
        val root = dest.uri
        val children = Documents.buildChildDocumentsUriUsingTree(root, Documents.getDocumentId(root))
        val names = hashSetOf<String>()
        val ids = hashSetOf<String>()
        resolver.query(children, arrayOf(Documents.Document.COLUMN_DOCUMENT_ID, OpenableColumns.DISPLAY_NAME),
            null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                ids.add(cursor.getString(0))
                names.add(cursor.getString(1).lowercase())
            }
        } ?: throw IOException()
        val dot = file.name.lastIndexOf('.').takeIf { it > 0 } ?: file.name.length
        var name = file.name
        var index = 1
        while (name.lowercase() in names) {
            name = file.name.take(dot) + " (${index++})" + file.name.drop(dot)
        }
        val buffer = ByteArray(128 * 1024)
        source().use { input ->
            currentCoroutineContext().ensureActive()
            val target = Documents.createDocument(resolver, root, file.mime, name) ?: throw IOException()
            require(target.authority == root.authority && target != file.uri &&
                Documents.getDocumentId(target) !in ids && target != root)
            try {
                var count = 0L
                requireNotNull(resolver.openOutputStream(target, "w")).use { output ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        count += n
                        progress(count)
                    }
                }
                if (file.size != null && count != file.size) throw IOException()
                currentCoroutineContext().ensureActive()
            } catch (e: Exception) {
                try {
                    if (!Documents.deleteDocument(resolver, target)) throw IOException()
                } catch (_: Exception) {
                    throw IncompleteWrite()
                }
                throw e
            }
        }
        return name
    }
}

class TextLimit : IOException()
class IncompleteWrite : IOException()
internal fun renderPdf(fd: android.os.ParcelFileDescriptor, index: Int): Preview = fd.use {
    android.graphics.pdf.PdfRenderer(fd).use { renderer ->
        require(index in 0 until renderer.pageCount)
        renderer.openPage(index).use { page ->
            require(page.width > 0 && page.height > 0)
            val scale = 1800.0 / maxOf(page.width, page.height)
            val bitmap = createBitmap(maxOf(1, (page.width * scale).toInt()),
                maxOf(1, (page.height * scale).toInt()), Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.WHITE)
            page.render(bitmap, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            Preview(bitmap = bitmap, page = index, pages = renderer.pageCount)
        }
    }
}

internal fun editorBytes(text: String, bom: Boolean): ByteArray {
    require('\u0000' !in text)
    val bytes = (if (bom) "\uFEFF$text" else text).encodeToByteArray(throwOnInvalidSequence = true)
    if (bytes.size > 1024 * 1024) throw TextLimit()
    return bytes
}

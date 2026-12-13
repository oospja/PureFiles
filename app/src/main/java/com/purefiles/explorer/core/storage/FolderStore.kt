package com.purefiles.explorer.core.storage

import android.content.Context
import android.net.Uri
import android.graphics.Bitmap
import android.provider.MediaStore
import com.purefiles.explorer.data.Category
import com.purefiles.explorer.data.matches
import android.graphics.ImageDecoder
import android.util.LruCache
import android.os.Environment
import android.provider.DocumentsContract as Docs
import android.provider.DocumentsContract.Document as Doc
import android.system.Os
import android.system.OsConstants
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.purefiles.explorer.core.model.*
import kotlinx.coroutines.*
import java.io.*
import java.util.UUID
import com.purefiles.explorer.core.operations.createNew

private val readable = setOf(Capability.READ)
private val columns = arrayOf(Doc.COLUMN_DOCUMENT_ID, Doc.COLUMN_DISPLAY_NAME,
    Doc.COLUMN_MIME_TYPE, Doc.COLUMN_SIZE, Doc.COLUMN_LAST_MODIFIED)

class FolderStore(private val context: Context) {
    private val resolver = context.contentResolver
    private val base get() = Environment.getExternalStorageDirectory()

    fun root(tree: Uri?): FileRef = if (tree == null) FileRef.Local(base.path)
        else FileRef.Content(Docs.buildDocumentUriUsingTree(tree, Docs.getTreeDocumentId(tree)))

    private fun checked(file: File): File {
        val relative = file.relativeTo(base).invariantSeparatorsPath
        if (!Environment.isExternalStorageManager() || relative.split('/').contains("..") ||
            relative.lowercase().let { it == "android/data" || it == "android/obb" ||
                it.startsWith("android/data/") || it.startsWith("android/obb/") } ||
            file.canonicalFile != file) throw SecurityException()
        return file
    }

    fun create(parent: FileRef.Local, name: String, directory: Boolean) {
        val folder = checked(File(parent.path))
        checked(File(folder, name))
        createNew(folder, name, directory)
    }

    suspend fun category(category: Category, hidden: Boolean): List<FileEntry> {
        if (!Environment.isExternalStorageManager()) throw SecurityException()
        val root = base.path + "/"
        val result = mutableListOf<FileEntry>()
        val projection = arrayOf("_data", "mime_type", "_size", "date_modified")
        val media = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        resolver.query(media, projection, "is_pending=0 AND is_trashed=0", null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                val path = cursor.getString(0) ?: continue
                if (!path.startsWith(root) || (!hidden && "/." in path)) continue
                val relative = path.removePrefix(root)
                if (relative.startsWith("Android/data/", true) || relative.startsWith("Android/obb/", true)) continue
                val mime = cursor.getString(1) ?: continue
                val entry = FileEntry(FileRef.Local(path), path.substringAfterLast('/'), false, mime,
                    if (cursor.isNull(2)) null else cursor.getLong(2),
                    if (cursor.isNull(3)) null else cursor.getLong(3) * 1000, readable)
                if (category.matches(entry)) result.add(entry)
            }
        } ?: throw IOException()
        return result
    }

    suspend fun list(parent: FileRef): List<FileEntry> = list(parent, null)

    fun checkFolder(parent: FileRef.Local) {
        if (!checked(File(parent.path)).isDirectory) throw IOException()
    }

    suspend fun matching(parent: FileRef.Local, query: String, includeDirectories: Boolean = false): List<FileEntry> =
        list(parent, query, includeDirectories)

    private suspend fun list(parent: FileRef, query: String?, includeDirectories: Boolean = false): List<FileEntry> = when (parent) {
        is FileRef.Local -> {
            val folder = checked(File(parent.path))
            val protectedParent = folder.relativeTo(base).path.equals("Android", true)
            val names = folder.list() ?: throw IOException()
            names.mapNotNull { name ->
                currentCoroutineContext().ensureActive()
                val matches = query == null || name.contains(query, true)
                if (!matches && !includeDirectories) return@mapNotNull null
                val file = File(folder, name)
                try {
                    if (protectedParent && (file.name.equals("data", true) || file.name.equals("obb", true))) {
                        return@mapNotNull null
                    }
                    val stat = Os.lstat(file.path)
                    val dir = OsConstants.S_ISDIR(stat.st_mode)
                    if (!dir && (!matches || !OsConstants.S_ISREG(stat.st_mode))) return@mapNotNull null
                    val mime = if (dir) Doc.MIME_TYPE_DIR else
                        MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
                    FileEntry(FileRef.Local(file.path), file.name, dir, mime,
                        stat.st_size.takeUnless { dir }, stat.st_mtime * 1000, readable)
                } catch (_: SecurityException) { null }
                catch (_: android.system.ErrnoException) { null }

            }
        }
        is FileRef.Content -> {
            val uri = parent.uri
            val children = Docs.buildChildDocumentsUriUsingTree(uri, Docs.getDocumentId(uri))
            val items = mutableListOf<FileEntry>()
            resolver.query(children, columns, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    val id = cursor.getString(0) ?: continue
                    val name = cursor.getString(1) ?: continue
                    val child = Docs.buildDocumentUriUsingTree(uri, id)
                    val mime = cursor.getString(2)
                    val dir = mime == Doc.MIME_TYPE_DIR
                    items.add(FileEntry(FileRef.Content(child), name, dir, mime,
                        if (dir || cursor.isNull(3)) null else cursor.getLong(3),
                        if (cursor.isNull(4)) null else cursor.getLong(4), readable))
                }
            } ?: throw IOException()
            items
        }
    }

    private val thumbnails = object : LruCache<FileEntry, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: FileEntry, value: Bitmap) = value.allocationByteCount
    }
    @OptIn(ExperimentalCoroutinesApi::class)
    private val decoding = Dispatchers.IO.limitedParallelism(2)

    suspend fun thumbnail(item: FileEntry): Bitmap? = withContext(decoding) {
        thumbnails.get(item)?.let { return@withContext it }
        try {
            val source = when (val ref = item.ref) {
                is FileRef.Local -> ImageDecoder.createSource(checked(File(ref.path)))
                is FileRef.Content -> ImageDecoder.createSource(resolver, ref.uri)
            }
            if (item.mime?.startsWith("video/") == true) {
                val size = android.util.Size(160, 160)
                val frame = when (val ref = item.ref) {
                    is FileRef.Local -> android.media.ThumbnailUtils.createVideoThumbnail(checked(File(ref.path)), size, null)
                    is FileRef.Content -> resolver.loadThumbnail(ref.uri, size, null)
                }
                thumbnails.put(item, frame)
                return@withContext frame
            }
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val longest = maxOf(info.size.width, info.size.height)
                decoder.setTargetSampleSize(maxOf(1, (longest + 159) / 160))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }.also { thumbnails.put(item, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    // Pass only a seekable descriptor to the decoder, never a path or a network URL.
    fun <T> readMedia(ref: FileRef, read: (FileDescriptor, Long, Long) -> T): T = when (ref) {
        is FileRef.Local -> {
            val file = checked(File(ref.path))
            val fd = Os.open(file.path, OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW or
                OsConstants.O_NONBLOCK, 0)
            try {
                require(OsConstants.S_ISREG(Os.fstat(fd).st_mode))
                read(fd, 0, -1)
            } finally { Os.close(fd) }
        }
        is FileRef.Content -> requireNotNull(resolver.openAssetFileDescriptor(ref.uri, "r")).use {
            read(it.fileDescriptor, it.startOffset, it.declaredLength)
        }
    }

    suspend fun open(ref: FileRef): Uri {
        if (ref is FileRef.Content) {
            requireNotNull(resolver.openFileDescriptor(ref.uri, "r")).close()
            return ref.uri
        }
        val source = checked(File((ref as FileRef.Local).path))
        require(source.isFile)
        val cache = File(context.cacheDir, "open")
        cache.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86400000 }
            ?.forEach { dir ->
                dir.listFiles()?.forEach { it.delete() }
                dir.delete()
            }
        if (source.length() > com.purefiles.explorer.core.operations.availableBytes(context.cacheDir) / 2) throw IOException()
        val target = File(File(cache, UUID.randomUUID().toString()), source.name)
        if (!target.parentFile!!.mkdirs()) throw IOException()
        try {
            val fd = Os.open(source.path, OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW, 0)
            try {
                val input = FileInputStream(fd)
                target.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val size = input.read(buffer)
                        if (size < 0) break
                        output.write(buffer, 0, size)
                    }
                }
            } finally {
                Os.close(fd)
            }
            return FileProvider.getUriForFile(context, context.packageName + ".open", target)
        } catch (error: Exception) {
            target.delete()
            target.parentFile?.delete()
            throw error
        }
    }
}
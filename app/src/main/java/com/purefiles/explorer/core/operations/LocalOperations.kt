package com.purefiles.explorer.core.operations

import com.purefiles.explorer.core.model.Conflict
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.UUID

enum class Action { COPY, MOVE, PACK, EXTRACT, TRASH, DELETE, RENAME }
data class Collision(val name: String, val replaceable: Boolean)
data class Progress(val name: String, val bytes: Long, val total: Long, val verifying: Boolean = false)
class NoSpace : IOException()
class InvalidDestination : IOException()
class ChangedSource : IOException()

// Only count bytes available now. Reclaimable caches are not reserved for this operation.
internal fun availableBytes(folder: File): Long = folder.usableSpace

class LocalOperations(
    private val root: File,
    private val allowed: () -> Boolean,
    private val space: (File) -> Long = ::availableBytes,
) {
    private fun checkPath(file: File) {
        if (!allowed()) throw SecurityException()
        val path = file.toPath()
        val base = root.toPath()
        if (!path.startsWith(base) || path.normalize() != path || file.canonicalFile != file) {
            throw SecurityException()
        }
        val relative = base.relativize(path)
        if (relative.nameCount >= 2 && relative.getName(0).toString().equals("Android", true) &&
            relative.getName(1).toString().lowercase() in setOf("data", "obb")) throw SecurityException()
    }

    internal fun attributes(file: File): BasicFileAttributes {
        checkPath(file)
        val info = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        if (!info.isRegularFile && !info.isDirectory) throw SecurityException()
        return info
    }

    private fun same(file: File, before: BasicFileAttributes, content: Boolean = true) {
        val now = attributes(file)
        if (now.fileKey() != before.fileKey() || now.isDirectory != before.isDirectory ||
            content && (now.size() != before.size() || now.lastModifiedTime() != before.lastModifiedTime())) {
            throw ChangedSource()
        }
    }

    private fun exists(file: File) = Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)

    internal fun alternative(target: File): File {
        val extension = if (target.name.lastIndexOf('.') > 0) "." + target.extension else ""
        val stem = target.name.removeSuffix(extension)
        var index = 1
        while (true) {
            val name = "$stem (${index++})$extension"
            require(validName(name))
            val candidate = File(target.parentFile, name)
            if (!exists(candidate)) return candidate
        }
    }

    suspend fun perform(
        action: Action, source: File, destination: File?, newName: String?,
        resolve: suspend (Collision) -> Conflict, report: (Progress) -> Unit,
        batchSources: Set<File> = emptySet(),
    ): Boolean {
        require(action !in setOf(Action.TRASH, Action.PACK, Action.EXTRACT) && source != root)
        if (source.parentFile == root && source.name.equals("Android", true)) throw SecurityException()
        val info = attributes(source)
        currentCoroutineContext().ensureActive()
        if (action == Action.DELETE) {
            remove(source, info, report)
            return true
        }
        val folder = if (action == Action.RENAME) source.parentFile!! else requireNotNull(destination)
        if (!attributes(folder).isDirectory) throw InvalidDestination()
        val name = if (action == Action.RENAME) requireNotNull(newName) else source.name
        require(validName(name))
        var target = File(folder, name)
        checkPath(target)
        if (folder == root && name.equals("Android", true)) throw SecurityException()
        if (info.isDirectory && (folder.path.equals(source.path, true) ||
                folder.path.startsWith(source.path + File.separator, true))) throw InvalidDestination()
        var replaced: BasicFileAttributes? = null
        if (exists(target)) {
            val original = attributes(target)
            val canReplace = !info.isDirectory && !original.isDirectory &&
                !Files.isSameFile(source.toPath(), target.toPath()) &&
                batchSources.none { it.path.equals(target.path, ignoreCase = true) }
            when (resolve(Collision(name, canReplace))) {
                Conflict.SKIP -> return false
                Conflict.KEEP_BOTH -> target = alternative(target)
                Conflict.REPLACE -> {
                    require(canReplace)
                    replaced = original
                }
                Conflict.ASK -> error("Unresolved conflict")
            }
        }
        currentCoroutineContext().ensureActive()
        same(source, info)
        if (action != Action.COPY) {
            publish(source, target, replaced)
            return true
        }
        val temp = File(folder, ".purefiles-${UUID.randomUUID()}.part")
        checkPath(temp)
        val owned = mutableListOf<Pair<File, Any?>>()
        try {
            copyTree(source, temp, owned, report)
            same(source, info)
            currentCoroutineContext().ensureActive()
            publish(temp, target, replaced)
            owned.clear()
            return true
        } finally {
            // Only paths created by this operation, never recursively delete an unknown child.
            for ((file, key) in owned.asReversed()) {
                try {
                    if (file.canonicalFile == file && Files.readAttributes(file.toPath(),
                            BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS).fileKey() == key) {
                        Files.deleteIfExists(file.toPath())
                    }
                } catch (_: IOException) {
                    // A concurrent change can leave an inaccessible partial file.
                } catch (_: SecurityException) {
                    // Never bypass revoked access to clean up temporary files.
                }
            }
        }
    }

    private fun publish(source: File, target: File, replaced: BasicFileAttributes?) {
        checkPath(source)
        checkPath(target)
        if (replaced != null) {
            same(target, replaced)
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING)
        } else {
            Files.move(source.toPath(), target.toPath())
        }
    }

    // Android may mount app-specific storage separately. Publish only verified data.
    internal suspend fun verifiedMove(source: File, target: File, destination: LocalOperations, report: (Progress) -> Unit) {
        val temp = File(target.parentFile, ".purefiles-${UUID.randomUUID()}.part")
        val copied = mutableListOf<Pair<File, BasicFileAttributes>>()
        val owned = mutableListOf<Pair<File, Any?>>()
        try {
            copyTree(source, temp, owned, report, destination, copied)
            for ((file, before) in copied) {
                currentCoroutineContext().ensureActive()
                same(file, before)
            }
            currentCoroutineContext().ensureActive()
            val verified = owned.associate { (file, key) ->
                val info = destination.attributes(file)
                if (info.fileKey() != key) throw ChangedSource()
                file.relativeTo(temp) to info
            }
            destination.publish(temp, target, null)
            owned.clear()
            // Never enumerate the source again for removal. New children must survive.
            for ((file, before) in copied) {
                currentCoroutineContext().ensureActive()
                val relative = file.relativeTo(source)
                destination.same(target.resolve(relative), verified.getValue(relative))
                same(file, before, content = !before.isDirectory)
                Files.delete(file.toPath())
            }
        } finally {
            for ((file, key) in owned.asReversed()) {
                try {
                    if (destination.attributes(file).fileKey() == key) Files.delete(file.toPath())
                } catch (_: IOException) {
                    // Unknown or changed files must not be removed.
                } catch (_: SecurityException) {
                    // Access revoked.
                }
            }
        }
    }

    private suspend fun copyTree(
        source: File, target: File, owned: MutableList<Pair<File, Any?>>, report: (Progress) -> Unit,
        destination: LocalOperations = this, copied: MutableList<Pair<File, BasicFileAttributes>>? = null,
    ) {
        currentCoroutineContext().ensureActive()
        val info = attributes(source)
        destination.checkPath(target)
        if (!info.isDirectory && destination.space(target.parentFile!!) < info.size()) throw NoSpace()
        val path = target.toPath()
        if (info.isDirectory) Files.createDirectory(path) else Files.createFile(path)
        owned.add(target to Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS).fileKey())
        if (info.isDirectory) {
            for (child in source.listFiles() ?: throw IOException()) {
                copyTree(child, File(target, child.name), owned, report, destination, copied)
            }
        } else {
            val digest = stream(source, target, source.name, info.size(), report)
            if (!digest.contentEquals(stream(target, null, source.name, info.size(), report))) throw IOException()
        }
        same(source, info)
        copied?.add(source to info)
    }

    private suspend fun stream(
        input: File, output: File?, name: String, size: Long, report: (Progress) -> Unit,
    ): ByteArray {
        val hash = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(minOf(size.coerceAtLeast(1), 256L * 1024).toInt())
        var bytes = 0L
        var last = 0L
        Files.newInputStream(input.toPath(), LinkOption.NOFOLLOW_LINKS).use { from ->
            output?.let { Files.newOutputStream(it.toPath(), StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS) }.use { to ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = from.read(buffer)
                    if (count < 0) break
                    bytes += count
                    if (bytes > size) throw ChangedSource()
                    to?.write(buffer, 0, count)
                    hash.update(buffer, 0, count)
                    val now = System.nanoTime()
                    if (bytes == size || now - last >= 100_000_000L) {
                        report(Progress(name, bytes, size, output == null))
                        last = now
                    }
                }
            }
        }
        if (bytes != size) throw ChangedSource()
        return hash.digest()
    }

    private suspend fun remove(source: File, info: BasicFileAttributes, report: (Progress) -> Unit) {
        currentCoroutineContext().ensureActive()
        if (info.isDirectory) {
            for (child in source.listFiles() ?: throw IOException()) remove(child, attributes(child), report)
        }
        currentCoroutineContext().ensureActive()
        same(source, info, content = !info.isDirectory)
        Files.delete(source.toPath())
        report(Progress(source.name, 0, 0))
    }
}
package com.purefiles.explorer.core.operations

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.*
import java.nio.file.*
import java.util.UUID

data class Trashed(val id: UUID, val original: File, val time: Long, val bytes: Long?)

class Trash(private val root: File, private val directory: File, private val allowed: () -> Boolean) {
    private val local = LocalOperations(root, allowed)
    private val bin = LocalOperations(directory, allowed)

    private fun slot(id: UUID): File {
        if (!allowed() || directory.canonicalFile != directory) throw SecurityException()
        val path = directory.resolve(id.toString())
        if (!bin.attributes(path).isDirectory) throw IOException()
        return path
    }

    private fun read(id: UUID): Trashed {
        val folder = slot(id)
        val meta = folder.resolve("origin")
        require(bin.attributes(meta).isRegularFile)
        return DataInputStream(Files.newInputStream(meta.toPath(), LinkOption.NOFOLLOW_LINKS)).use {
            Trashed(id, File(it.readUTF()), it.readLong(), it.readLong().takeIf { n -> n >= 0 })
        }
    }

    suspend fun list(): List<Trashed> {
        if (!allowed() || directory.canonicalFile != directory) throw SecurityException()
        if (Files.notExists(directory.toPath())) return emptyList()
        return (directory.listFiles() ?: throw IOException()).mapNotNull {
            currentCoroutineContext().ensureActive()
            val id = try { UUID.fromString(it.name) } catch (_: IllegalArgumentException) { return@mapNotNull null }
            if (Files.notExists(slot(id).resolve("item").toPath(), LinkOption.NOFOLLOW_LINKS)) null else read(id)
        }.sortedByDescending { it.time }
    }

    suspend fun put(source: File, report: (Progress) -> Unit = {}) {
        require(source != root && !(source.parentFile == root && source.name.equals("Android", true)))
        require(validName(source.name))
        val info = local.attributes(source)
        require(directory.canonicalFile == directory && !directory.toPath().startsWith(source.toPath()))
        Files.createDirectories(directory.toPath())
        val folder = directory.resolve(UUID.randomUUID().toString())
        Files.createDirectory(folder.toPath())
        val meta = folder.resolve("origin")
        val item = folder.resolve("item")
        try {
            // Persist recovery information before the only operation that changes the source.
            FileOutputStream(meta).use { stream ->
                val out = DataOutputStream(stream)
                out.writeUTF(source.path)
                out.writeLong(System.currentTimeMillis())
                out.writeLong(if (info.isDirectory) -1 else info.size())
                out.flush()
                stream.fd.sync()
            }
            currentCoroutineContext().ensureActive()
            if (local.attributes(source).fileKey() != info.fileKey()) throw ChangedSource()
            try {
                Files.move(source.toPath(), item.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                local.verifiedMove(source, item, bin, report)
            }
        } finally {
            if (Files.notExists(item.toPath(), LinkOption.NOFOLLOW_LINKS)) cleanup(folder)
        }
    }

    suspend fun finish(entry: Trashed, purge: Boolean) {
        require(read(entry.id) == entry)
        val folder = slot(entry.id)
        val item = folder.resolve("item")
        bin.attributes(item)
        currentCoroutineContext().ensureActive()
        if (purge) {
            bin.perform(Action.DELETE, item, null, null, { error("Unexpected conflict") }, {})
        } else {
            val original = entry.original
            require(original != root && !(original.parentFile == root && original.name.equals("Android", true)))
            require(local.attributes(requireNotNull(original.parentFile)).isDirectory)
            require(validName(original.name))
            val target = if (Files.exists(original.toPath(), LinkOption.NOFOLLOW_LINKS))
                local.alternative(original) else original
            require(target.canonicalFile == target && allowed())
            bin.verifiedMove(item, target, local) {}
        }
        cleanup(folder)
    }

    private fun cleanup(folder: File) {
        folder.resolve("origin").delete()
        folder.delete()
    }
}

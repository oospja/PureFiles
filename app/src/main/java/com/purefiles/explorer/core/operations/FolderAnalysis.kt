package com.purefiles.explorer.core.operations

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest

data class FolderReport(
    val bytes: Long, val files: Int, val folders: Int, val skipped: Int,
    val duplicates: List<List<File>>
)

class FolderAnalysis(private val local: LocalOperations) {
    suspend fun scan(root: File, hashes: Boolean, hidden: Boolean, report: (Int) -> Unit): FolderReport {
        require(local.attributes(root).isDirectory)
        val candidates = mutableMapOf<Long, MutableList<File>>()
        var bytes = 0L
        var files = 0
        var folders = 0
        var skipped = 0
        val context = currentCoroutineContext()
        suspend fun visit(folder: File, depth: Int) {
            context.ensureActive()
            if (depth > 64) { skipped++; return }
            require(local.attributes(folder).isDirectory)
            Files.newDirectoryStream(folder.toPath()).use { entries ->
                for (path in entries) {
                    context.ensureActive()
                    val child = path.toFile()
                    if (!hidden && child.name.startsWith('.')) continue
                    try {
                        val info = local.attributes(child)
                        if (info.isDirectory) {
                            folders++
                            visit(child, depth + 1)
                        } else {
                            files++
                            bytes = Math.addExact(bytes, info.size())
                            if (hashes && info.size() > 0) {
                                if (files <= 50000) candidates.getOrPut(info.size()) { mutableListOf() }.add(child)
                                else skipped++
                            }
                        }
                    } catch (_: IOException) { skipped++ }
                    catch (_: SecurityException) { skipped++ }
                    if ((files + folders) % 128 == 0) report(files)
                }
            }
        }
        visit(root, 0)
        val groups = mutableListOf<List<File>>()
        val buffer = ByteArray(65536)
        for ((size, paths) in candidates) {
            if (paths.size < 2) continue
            val matches = mutableMapOf<java.nio.ByteBuffer, MutableList<File>>()
            for (file in paths) {
                context.ensureActive()
                try {
                    val before = local.attributes(file)
                    if (!before.isRegularFile || before.size() != size) { skipped++; continue }
                    val digest = MessageDigest.getInstance("SHA-256")
                    var read = 0L
                    Files.newInputStream(file.toPath(), LinkOption.NOFOLLOW_LINKS).use { input ->
                        while (true) {
                            context.ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            read += n
                            if (read > size) throw IOException()
                            digest.update(buffer, 0, n)
                        }
                    }
                    val after = local.attributes(file)
                    if (read != size || after.size() != size || before.fileKey() != after.fileKey() ||
                        before.lastModifiedTime() != after.lastModifiedTime()) { skipped++; continue }
                    matches.getOrPut(java.nio.ByteBuffer.wrap(digest.digest())) { mutableListOf() }.add(file)
                } catch (_: IOException) { skipped++ }
                catch (_: SecurityException) { skipped++ }
            }
            groups.addAll(matches.values.filter { it.size > 1 })
        }
        context.ensureActive()
        local.attributes(root)
        return FolderReport(bytes, files, folders, skipped, groups)
    }
}

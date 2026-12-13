package com.purefiles.explorer.core.operations

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.*
import java.nio.file.*
import java.util.UUID
import java.util.zip.*

private const val MAX_ENTRIES = 10000
internal const val MAX_BYTES = 5L * 1024 * 1024 * 1024
private const val RESERVE = 8L * 1024 * 1024

fun canExtract(name: String) = when (name.substringAfterLast('.', "").lowercase()) {
    "zip", "jar", "gz", "gzip" -> true
    else -> false
}

private fun checkedName(name: String): String {
    val path = name.removeSuffix("/")
    require(path.length <= 1024)
    val parts = path.split('/')
    require(parts.size <= 32 && parts.all(::validName))
    return path
}

private suspend fun ZipFile.checkedEntries(): List<ZipEntry> {
    val names = HashSet<String>()
    val result = ArrayList<ZipEntry>()
    var total = 0L
    require(size() <= MAX_ENTRIES)
    val entries = entries()
    while (entries.hasMoreElements()) {
        currentCoroutineContext().ensureActive()
        val entry = entries.nextElement()
        require(result.size < MAX_ENTRIES && names.add(checkedName(entry.name).lowercase()))
        require(entry.size in 0..(MAX_BYTES - total) && (!entry.isDirectory || entry.size == 0L))
        total += entry.size
        result.add(entry)
    }
    return result
}

suspend fun zipContents(file: File) = ZipFile(file).use { zip -> zip.checkedEntries().map { it.name } }

class Archives(private val local: LocalOperations, private val space: (File) -> Long = ::availableBytes) {
    suspend fun run(sources: List<File>, folder: File, extract: Boolean,
                    selected: Set<String>? = null, report: (Progress) -> Unit): File {
        require(selected == null || extract && selected.isNotEmpty() &&
            sources.single().extension.lowercase() in setOf("zip", "jar"))
        require(local.attributes(folder).isDirectory)
        val stem = sources.first().nameWithoutExtension.ifBlank { "Archive" }
        val name = if (extract) stem else "$stem.zip"
        require(validName(name))
        val requested = folder.resolve(name)
        val target = if (Files.exists(requested.toPath(), LinkOption.NOFOLLOW_LINKS)) local.alternative(requested) else requested
        require(!target.name.equals("Android", true))
        val temp = folder.resolve(".purefiles-${UUID.randomUUID()}.part")
        val created = LinkedHashMap<File, Any?>()
        fun create(file: File, directory: Boolean) {
            require(file.toPath().startsWith(temp.toPath()) && file.canonicalFile == file)
            local.attributes(file.parentFile!!)
            if (directory) Files.createDirectory(file.toPath()) else Files.createFile(file.toPath())
            created[file] = local.attributes(file).fileKey()
        }
        val buffer = ByteArray(65536)
        suspend fun transfer(input: InputStream, output: OutputStream, label: String, size: Long?, crc: Long? = null) {
            val checksum = crc?.let { CRC32() }
            var count = 0L
            var last = 0L
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                count += n
                require(count <= (size ?: MAX_BYTES))
                if (size == null && space(folder) < RESERVE + n) throw NoSpace()
                if (count - last >= 1048576 || last == 0L || count == size) {
                    if (space(folder) < RESERVE + n) throw NoSpace()
                    report(Progress(label, count, size ?: 0L))
                    last = count
                }
                checksum?.update(buffer, 0, n)
                output.write(buffer, 0, n)
            }
            if (size != null && count != size || crc != null && checksum?.value != crc) throw IOException()
        }
        try {
            if (space(folder) < RESERVE) throw NoSpace()
            if (extract) {
                val source = sources.single()
                require(local.attributes(source).isRegularFile)
                if (source.extension.equals("gz", true) || source.extension.equals("gzip", true)) {
                    // Ignore embedded filenames. Only publish after the stream CRC has been checked.
                    Files.newInputStream(source.toPath(), LinkOption.NOFOLLOW_LINKS).use { raw ->
                        GZIPInputStream(raw, buffer.size).use { input ->
                            create(temp, false)
                            Files.newOutputStream(temp.toPath(), StandardOpenOption.WRITE,
                                LinkOption.NOFOLLOW_LINKS).use { transfer(input, it, source.name, null) }
                        }
                    }
                } else ZipFile(source).use { zip ->
                    val checked = zip.checkedEntries()
                    val entries = if (selected == null) checked else checked.filter { it.name in selected }
                    if (selected != null && entries.size != selected.size) throw ChangedSource()
                    if (space(folder) < RESERVE + entries.sumOf { it.size }) throw NoSpace()
                    create(temp, true)
                    for (entry in entries) {
                        currentCoroutineContext().ensureActive()
                        val parts = checkedName(entry.name).split('/')
                        var parent = temp
                        for (part in parts.dropLast(if (entry.isDirectory) 0 else 1)) {
                            parent = parent.resolve(part)
                            if (parent !in created) {
                                require(created.size <= MAX_ENTRIES)
                                create(parent, true)
                            }
                            require(local.attributes(parent).isDirectory)
                        }
                        if (entry.isDirectory) continue
                        val file = parent.resolve(parts.last())
                        require(created.size <= MAX_ENTRIES)
                        create(file, false)
                        zip.getInputStream(entry).use { input ->
                            Files.newOutputStream(file.toPath(), StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS).use {
                                transfer(input, it, entry.name, entry.size, entry.crc)
                            }
                        }
                    }
                }
            } else {
                val names = HashSet<String>()
                var total = 0L
                create(temp, false)
                ZipOutputStream(Files.newOutputStream(temp.toPath(), StandardOpenOption.WRITE,
                    LinkOption.NOFOLLOW_LINKS).buffered(256 * 1024)).use { zip ->
                    zip.setLevel(Deflater.BEST_SPEED)
                    suspend fun add(file: File, path: String) {
                        currentCoroutineContext().ensureActive()
                        require(names.size < MAX_ENTRIES && names.add(checkedName(path).lowercase()))
                        val info = local.attributes(file)
                        zip.putNextEntry(ZipEntry(if (info.isDirectory) "$path/" else path))
                        if (info.isDirectory) {
                            if (folder.path.equals(file.path, true) ||
                                folder.path.startsWith(file.path + File.separator, true)) throw InvalidDestination()
                            for (child in file.listFiles() ?: throw IOException()) add(child, "$path/${child.name}")
                        } else {
                            require(info.size() <= MAX_BYTES - total)
                            total += info.size()
                            Files.newInputStream(file.toPath(), LinkOption.NOFOLLOW_LINKS).use {
                                transfer(it, zip, path, info.size())
                            }
                        }
                        zip.closeEntry()
                        val after = local.attributes(file)
                        if (info.fileKey() != after.fileKey() || info.lastModifiedTime() != after.lastModifiedTime())
                            throw ChangedSource()
                    }
                    for (file in sources) add(file, file.name)
                }
            }
            currentCoroutineContext().ensureActive()
            require(local.attributes(temp).fileKey() == created[temp] && target.canonicalFile == target)
            Files.move(temp.toPath(), target.toPath())
            created.clear()
            return target
        } finally {
            for ((file, key) in created.entries.toList().asReversed()) {
                try {
                    if (local.attributes(file).fileKey() == key) Files.delete(file.toPath())
                } catch (_: IOException) {
                    // Another writer may have removed or changed a temporary entry.
                } catch (_: SecurityException) {
                    // Do not bypass revoked access.
                }
            }
        }
    }
}

package com.purefiles.explorer

import com.purefiles.explorer.core.operations.*
import com.purefiles.explorer.feature.browser.archiveChildren
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.io.*
import java.util.zip.*

class ArchiveTest {
    @get:Rule val temp = TemporaryFolder(File("build").apply { mkdirs() })
    private val root get() = temp.root.canonicalFile
    private val local get() = LocalOperations(root, { true })
    private val archives get() = Archives(local)
    @Test fun rejectsOversizedFileBeforeReading() {
        Assume.assumeTrue(System.getenv("PF_LARGE_ZIP") == "1")
        val file = root.resolve("huge.bin")
        RandomAccessFile(file, "rw").use { it.setLength(5L * 1024 * 1024 * 1024 + 1) }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { archives.run(listOf(file), root, false) { fail("unexpected transfer") } }
        }
        assertEquals(listOf(file), root.listFiles()!!.toList())
    }

    @Test fun zip64RoundTrip() = runBlocking {
        Assume.assumeTrue(System.getenv("PF_LARGE_ZIP") == "1")
        val size = 5L * 1024 * 1024 * 1024
        val file = root.resolve("large.bin")
        RandomAccessFile(file, "rw").use {
            it.seek(size - 1)
            it.write(42)
        }
        val zip = archives.run(listOf(file), root, false) {}
        val restored = archives.run(listOf(zip), root, true) {}.resolve(file.name)
        assertEquals(size, restored.length())
        fun digest(source: File): ByteArray {
            val hash = java.security.MessageDigest.getInstance("SHA-256")
            source.inputStream().use { input ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    hash.update(buffer, 0, n)
                }
            }
            return hash.digest()
        }
        assertArrayEquals(digest(file), digest(restored))
    }

    private fun zip(vararg names: String): File {
        val file = root.resolve("input.zip")
        ZipOutputStream(file.outputStream()).use { out ->
            names.forEach { out.putNextEntry(ZipEntry(it)); out.write(42); out.closeEntry() }
        }
        return file
    }

    @Test fun archiveFoldersKeepExactDescendantsAndEmptyDirectories() {
        val names = listOf("root.txt", "a/x", "a/sub/y", "ab/x", "empty/", "a/")
        val rootRows = archiveChildren(names, "")
        assertEquals(listOf("a/", "ab/", "empty/", "root.txt"), rootRows.keys.toList())
        assertEquals(listOf("a/x", "a/sub/y", "a/"), rootRows["a/"])
        assertEquals(listOf("a/sub/", "a/x"), archiveChildren(names, "a/").keys.toList())
        assertTrue(archiveChildren(names, "empty/").isEmpty())
    }

    @Test fun selectedPathsKeepParentsAndExcludeSiblings() = runBlocking {
        val file = zip("a/x", "b/x", "a/y")
        val dest = root.resolve("dest").apply { mkdir() }
        val out = archives.run(listOf(file), dest, true, setOf("a/x", "a/y")) {}
        assertEquals(dest, out.parentFile)
        assertEquals(42, out.resolve("a/x").readBytes().single().toInt())
        assertTrue(out.resolve("a/y").isFile)
        assertFalse(out.resolve("b").exists())
    }

    @Test fun rejectsEmptyMissingAndUnsafeSelections() {
        val file = zip("ok")
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { archives.run(listOf(file), root, true, emptySet()) {} }
        }
        assertThrows(ChangedSource::class.java) {
            runBlocking { archives.run(listOf(file), root, true, setOf("missing")) {} }
        }
        zip("ok", "../outside")
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { archives.run(listOf(file), root, true, setOf("ok")) {} }
        }
        assertEquals(listOf(file), root.listFiles()!!.toList())
    }

    @Test fun roundTripWithConflict() = runBlocking {
        val dir = root.resolve("tree").apply { mkdir() }
        dir.resolve("empty").mkdir()
        dir.resolve("фото").writeText("one")
        val archive = archives.run(listOf(dir), root, false) {}
        assertTrue("tree/фото" in zipContents(archive))
        val output = archives.run(listOf(archive), root, true) {}
        assertNotEquals(dir, output)
        assertTrue(output.resolve("tree/empty").isDirectory)
        assertEquals("one", output.resolve("tree/фото").readText())
    }

    @Test fun gzipPublishesOnlyVerifiedFiles() {
        val src = root.resolve("notes.txt.GZ")
        GZIPOutputStream(src.outputStream()).use { it.write("example".toByteArray()) }
        val original = root.resolve("notes.txt").apply { writeText("keep") }
        val out = runBlocking { archives.run(listOf(src), root, true) {} }
        assertEquals("example", out.readText())
        assertEquals("keep", original.readText())
        val before = root.list()!!.toSet()
        assertThrows(CancellationException::class.java) {
            runBlocking { archives.run(listOf(src), root, true) { throw CancellationException() } }
        }
        val broken = src.readBytes()
        broken[broken.size - 8] = (broken[broken.size - 8].toInt() xor 1).toByte()
        src.writeBytes(broken)
        assertThrows(IOException::class.java) {
            runBlocking { archives.run(listOf(src), root, true) {} }
        }
        assertEquals(before, root.list()!!.toSet())
    }

    @Test fun jarUsesZipSafetyChecks() {
        val file = root.resolve("sample.jar")
        assertTrue(zip("assets/item").renameTo(file))
        val out = runBlocking { archives.run(listOf(file), root, true) {} }
        assertEquals(42, out.resolve("assets/item").readBytes().single().toInt())
        assertTrue(canExtract(file.name))
        assertTrue(canExtract("fixture.GZIP"))
        assertFalse(canExtract("sample.jar.exe"))
    }

    @Test fun traversalAndAliases() {
        for (name in listOf("../escape", "/test", "dir/../../escape", "C:/bad", "a//b", "a\\b", "GOOD")) {
            val archive = zip("good", name)
            assertThrows(IllegalArgumentException::class.java) {
                runBlocking { archives.run(listOf(archive), root, true) {} }
            }
            assertEquals(listOf("input.zip"), root.list()!!.toList())
        }
    }

    @Test fun noSpaceCancellationAndCorruption() {
        val archive = zip("a/file")
        assertThrows(NoSpace::class.java) {
            runBlocking { Archives(local) { 0 }.run(listOf(archive), root, true) {} }
        }
        assertThrows(CancellationException::class.java) {
            runBlocking { archives.run(listOf(archive), root, true) { throw CancellationException() } }
        }
        assertEquals(listOf("input.zip"), root.list()!!.toList())
        archive.writeText("not a zip")
        assertThrows(IOException::class.java) { runBlocking { zipContents(archive) } }
    }

    @Test fun inflatedSizeRejected() {
        val file = zip("tiny", "other")
        val bytes = file.readBytes()
        val central = (0..bytes.size - 4).first { bytes[it] == 80.toByte() && bytes[it+1] == 75.toByte()
            && bytes[it+2] == 1.toByte() && bytes[it+3] == 2.toByte() }
        bytes[central+27] = 127
        bytes[central+26] = 127
        bytes[central+25] = 127
        bytes[central+24] = 127
        file.writeBytes(bytes)
        assertThrows(NoSpace::class.java) {
            runBlocking { Archives(local) { 10000000 }.run(listOf(file), root, true) {} }
        }
        // Two entries of at least 3 GiB exceed the aggregate 5 GiB limit.
        val second = central + 46 + "tiny".length
        bytes[central+27] = 192.toByte()
        bytes[second+27] = 192.toByte()
        file.writeBytes(bytes)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { zipContents(file) } }
    }

    @Test fun trashRejectsRevocationAndMissingParent() = runBlocking {
        var access = true
        val bin = Trash(root, root.resolve("bin")) { access }
        val parent = root.resolve("original").apply { mkdir() }
        val file = parent.resolve("file").apply { writeText("keep") }
        access = false
        assertThrows(SecurityException::class.java) { runBlocking { bin.put(file) } }
        assertEquals("keep", file.readText())
        access = true
        bin.put(file)
        val entry = bin.list().single()
        assertTrue(parent.delete())
        assertThrows(IOException::class.java) { runBlocking { bin.finish(entry, false) } }
        assertEquals(entry, bin.list().single())
        parent.mkdir()
        bin.finish(entry, false)
        assertEquals("keep", file.readText())
    }
}

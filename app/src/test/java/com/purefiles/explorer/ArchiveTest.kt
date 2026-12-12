package com.purefiles.explorer

import com.purefiles.explorer.core.operations.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.io.*
import java.util.zip.*

class ArchiveTest {
    @get:Rule val temp = TemporaryFolder()
    private val root get() = temp.root.canonicalFile
    private val local get() = LocalOperations(root, { true })
    private val archives get() = Archives(local)
    private fun zip(vararg names: String): File {
        val file = root.resolve("input.zip")
        ZipOutputStream(file.outputStream()).use { out ->
            names.forEach { out.putNextEntry(ZipEntry(it)); out.write(42); out.closeEntry() }
        }
        return file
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
        val file = zip("tiny")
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
        bytes[central+27] = 129.toByte()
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

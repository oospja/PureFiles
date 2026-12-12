package com.purefiles.explorer

import com.purefiles.explorer.core.operations.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class FolderAnalysisTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun reportsOnlySameContentAndHonorsHiddenSetting() = runBlocking {
        val root = temp.root.canonicalFile
        val scan = FolderAnalysis(LocalOperations(root, { true }))
        val folder = root.resolve("sub").apply { mkdir() }
        val a = root.resolve("a").apply { writeText("hello") }
        val b = folder.resolve("b").apply { writeText("hello") }
        folder.resolve("c").writeText("other")
        root.resolve(".hidden").writeText("hello")
        root.resolve("empty").createNewFile()
        val sizes = scan.scan(root, false, false) {}
        assertEquals(15L, sizes.bytes)
        assertEquals(4, sizes.files)
        assertEquals(1, sizes.folders)
        assertTrue(sizes.duplicates.isEmpty())
        assertEquals(setOf(a, b), scan.scan(root, true, false) {}.duplicates.single().toSet())
        assertEquals(3, scan.scan(root, true, true) {}.duplicates.single().size)
        assertTrue(a.exists() && b.exists())
    }

    @Test fun accessRevocationAndCancellationStopScan() {
        val root = temp.root.canonicalFile
        val denied = FolderAnalysis(LocalOperations(root, { false }))
        assertThrows(SecurityException::class.java) { runBlocking { denied.scan(root, true, true) {} } }
        val local = FolderAnalysis(LocalOperations(root, { true }))
        assertThrows(SecurityException::class.java) {
            runBlocking { local.scan(root.parentFile!!, false, true) {} }
        }
        repeat(130) { root.resolve("entry-$it").createNewFile() }
        assertThrows(CancellationException::class.java) {
            runBlocking { local.scan(root, true, false) { throw CancellationException() } }
        }
        assertEquals(130, root.list()!!.size)
    }
}

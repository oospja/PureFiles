package com.purefiles.explorer

import androidx.test.platform.app.InstrumentationRegistry
import com.purefiles.explorer.core.operations.Archives
import com.purefiles.explorer.core.operations.LocalOperations
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.RandomAccessFile
import java.nio.file.Files

class ArchiveDeviceTest {
    @Test fun zip64Boundary() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("largeZip") == "1")
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val size = 5L * 1024 * 1024 * 1024
        assumeTrue(cache.usableSpace > 3 * size)
        val root = Files.createTempDirectory(cache.toPath(), "zip64").toFile().canonicalFile
        try {
            val src = root.resolve("boundary.bin")
            RandomAccessFile(src, "rw").use {
                it.seek(size - 1)
                it.write(42)
            }
            val archives = Archives(LocalOperations(root, { true }))
            runBlocking {
                val zip = archives.run(listOf(src), root, false) {}
                val copy = archives.run(listOf(zip), root, true) {}.resolve(src.name)
                assertEquals(size, copy.length())
                RandomAccessFile(copy, "r").use {
                    it.seek(size - 1)
                    assertEquals(42, it.read())
                }
            }
        } finally {
            root.deleteRecursively()
        }
    }
}

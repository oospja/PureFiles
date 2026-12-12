package com.purefiles.explorer

import android.os.Bundle
import android.os.Environment
import android.provider.DocumentsContract.Document as Doc
import android.system.Os
import androidx.test.platform.app.InstrumentationRegistry
import com.purefiles.explorer.core.model.FileRef
import com.purefiles.explorer.core.operations.*
import com.purefiles.explorer.core.storage.FolderStore
import com.purefiles.explorer.feature.browser.Order
import com.purefiles.explorer.feature.browser.ordered
import com.purefiles.explorer.integration.DownloadsProvider
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files
import kotlin.system.measureTimeMillis

class DocumentsDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)

    @Test fun providerBoundaries() {
        val client = context.contentResolver.acquireContentProviderClient(context.packageName + ".documents")!!
        client.use {
            val provider = it.localContentProvider as DownloadsProvider
            val full = Environment.isExternalStorageManager()
            provider.queryRoots(null).use { roots -> assertEquals(if (full) 1 else 0, roots.count) }
            for (id in listOf("0:../private", "0:/data", "0:Android/data", "0:.secret", "downloads/..")) {
                assertThrows(FileNotFoundException::class.java) { provider.queryDocument(id, null) }
            }
            if (!full) {
                assertThrows(FileNotFoundException::class.java) { provider.queryDocument("downloads", null) }
                return
            }
            val dir = Files.createTempDirectory(base.toPath(), "pf7-boundary").toFile()
            try {
                val file = dir.resolve("sample.txt").apply { writeText("test") }
                dir.resolve(".hidden").writeText("hidden")
                dir.resolve("Android").mkdir()
                fun id(f: File) = "${Os.lstat(f.path).st_ino}:${f.relativeTo(base).path}"
                val parent = id(dir)
                val child = id(file)
                assertTrue(provider.isChildDocument(parent, child))
                assertFalse(provider.isChildDocument(parent, parent))
                assertFalse(provider.isChildDocument(child, parent))
                provider.queryChildDocuments(parent, arrayOf(Doc.COLUMN_FLAGS, Doc.COLUMN_DOCUMENT_ID),
                    null as String?).use { cursor ->
                    assertEquals(1, cursor.count)
                    assertTrue(cursor.moveToFirst())
                    assertEquals(0, cursor.getInt(0))
                    assertEquals(child, cursor.getString(1))
                }
                for (mode in listOf("w", "rw", "rwt", "wa")) {
                    assertThrows(FileNotFoundException::class.java) { provider.openDocument(child, mode, null) }
                }
                assertEquals("test", file.readText())
                assertTrue(file.renameTo(dir.resolve("old.txt")))
                file.writeText("replacement")
                assertThrows(FileNotFoundException::class.java) { provider.openDocument(child, "r", null) }
            } finally { dir.deleteRecursively() }
        }
    }

    private fun report(value: String) {
        instrumentation.sendStatus(0, Bundle().apply { putString("stream", value) })
    }

    // Opt in explicitly on a device with full access. No personal directories are enumerated.
    @Test fun syntheticLoad() = runBlocking {
        val mode = InstrumentationRegistry.getArguments().getString("pfLoad")
        if (mode == null) {
            val journal = com.purefiles.explorer.data.TransferJournal(context)
            val state = journal.interrupted
            assertFalse(state.first())
            journal.track { assertFalse(state.first()) }
            assertFalse(state.first())
            return@runBlocking
        }
        check(Environment.isExternalStorageManager())
        val dir = Files.createTempDirectory(base.toPath(), "pf7-load").toFile()
        try {
            if (mode == "list") {
                val count = 10000
                repeat(count) { check(dir.resolve("entry-$it.txt").createNewFile()) }
                val store = FolderStore(context)
                val ref = FileRef.Local(dir.path)
                val listing = measureTimeMillis {
                    assertEquals(count, store.list(ref).ordered(Order.NAME).size)
                }
                val search = measureTimeMillis {
                    assertEquals(111, store.list(ref).filter { it.name.contains("entry-98", true) }.ordered(Order.NAME).size)
                }
                report("PF7 count=$count listMs=$listing searchMs=$search")
            } else {
                val src = dir.resolve("fixture.bin")
                val dest = dir.resolve("dest").apply { mkdir() }
                val block = ByteArray(1024 * 1024) { 37 }
                src.outputStream().use { out -> repeat(64) { out.write(block) } }
                val engine = LocalOperations(dir, { Environment.isExternalStorageManager() })
                var paused = false
                val result = com.purefiles.explorer.data.TransferJournal(context).track {
                    engine.perform(Action.COPY, src, dest, null, { error("collision") }, {
                    if (!paused) {
                        paused = true
                        report("PF7 copying")
                        Thread.sleep(8000)
                    }
                })
                }
                assertTrue(result)
                assertEquals(src.length(), dest.resolve(src.name).length())
                assertEquals(67108864L, src.length())
                report("PF7 verified")
            }
        } finally { dir.deleteRecursively() }
    }
}

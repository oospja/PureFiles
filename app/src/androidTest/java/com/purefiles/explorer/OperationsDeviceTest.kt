package com.purefiles.explorer

import com.purefiles.explorer.integration.*
import androidx.test.platform.app.InstrumentationRegistry
import com.purefiles.explorer.core.model.Conflict
import com.purefiles.explorer.core.operations.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class OperationsDeviceTest {
    @Test fun previewFormats() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val base = ctx.cacheDir.resolve("open").apply { mkdirs() }
        val dir = Files.createTempDirectory(base.toPath(), "preview").toFile().canonicalFile
        val store = IncomingStore(ctx)
        fun input(name: String, type: String) = Incoming(androidx.core.content.FileProvider.getUriForFile(
            ctx, ctx.packageName + ".open", dir.resolve(name)), type, name, null)
        try {
            val pdf = dir.resolve("sample.pdf")
            val document = android.graphics.pdf.PdfDocument()
            try {
                for (i in 1..120) {
                    val page = document.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(100, 150, i).create())
                    page.canvas.drawColor(if (i == 120) android.graphics.Color.GREEN else android.graphics.Color.RED)
                    document.finishPage(page)
                }
                pdf.outputStream().use { document.writeTo(it) }
            } finally { document.close() }
            val file = input(pdf.name, "application/pdf")
            assertEquals(120, store.preview(file).pages)
            assertEquals(android.graphics.Color.GREEN, store.preview(file, 119).bitmap!!.getPixel(10, 10))
            pdf.writeText("broken")
            assertThrows(Exception::class.java) { runBlocking { store.preview(file) } }
            val photo = dir.resolve("large.png")
            val bitmap = android.graphics.Bitmap.createBitmap(5000, 1000, android.graphics.Bitmap.Config.ARGB_8888)
            photo.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            assertTrue(store.preview(input(photo.name, "image/png")).bitmap!!.width <= 2048)
            val text = dir.resolve("sample.txt").apply { writeText("x".repeat(1048577)) }
            assertThrows(TextLimit::class.java) { runBlocking { store.preview(input(text.name, "text/plain")) } }
            val archives = Archives(LocalOperations(dir, { true }))
            val zip = archives.run(listOf(text), dir, false) {}
            assertEquals(listOf(text.name), store.preview(input(zip.name, "application/zip")).entries)
            val out = archives.run(listOf(zip), dir, true) {}
            assertEquals(text.readText(), out.resolve(text.name).readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun trashRoundTrip() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val full = android.os.Environment.isExternalStorageManager()
        val base = if (full) android.os.Environment.getExternalStoragePublicDirectory(
            android.os.Environment.DIRECTORY_DOWNLOADS) else context.cacheDir
        val root = Files.createTempDirectory(base.toPath(), "pf-check").toFile().canonicalFile
        val dir = Files.createTempDirectory((if (full) context.getExternalFilesDir(null)!! else context.cacheDir)
            .toPath(), "pf-trash").toFile().canonicalFile
        try {
            val bin = Trash(root, dir) { true }
            val file = root.resolve("test.txt").apply { writeText("one") }
            bin.put(file)
            assertFalse(file.exists())
            file.writeText("two")
            bin.finish(bin.list().single(), false)
            assertEquals("two", file.readText())
            assertEquals("one", root.resolve("test (1).txt").readText())
            val tree = root.resolve("tree").apply { mkdir() }
            tree.resolve(".hidden").writeText("three")
            bin.put(tree)
            bin.finish(bin.list().single(), false)
            assertEquals("three", tree.resolve(".hidden").readText())
            bin.put(tree)
            bin.finish(bin.list().single(), true)
            assertTrue(bin.list().isEmpty())
        } finally {
            root.deleteRecursively()
            dir.deleteRecursively()
        }
    }

    @Test fun androidFileSystemSafety() {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val root = Files.createTempDirectory(cache.toPath(), "ops-").toFile().canonicalFile
        try {
            val source = root.resolve("file.txt").apply { writeBytes(ByteArray(512 * 1024) { 42 }) }
            val dest = root.resolve("dest").apply { mkdir() }
            val engine = LocalOperations(root, { true })
            fun copy(policy: Conflict, report: (Progress) -> Unit = {}) = runBlocking {
                engine.perform(Action.COPY, source, dest, null, { policy }, report)
            }
            assertThrows(CancellationException::class.java) {
                copy(Conflict.ASK) { throw CancellationException() }
            }
            assertTrue(dest.listFiles()!!.isEmpty())
            assertTrue(copy(Conflict.ASK))
            assertFalse(copy(Conflict.SKIP))
            assertArrayEquals(source.readBytes(), dest.resolve(source.name).readBytes())
            assertThrows(SecurityException::class.java) {
                runBlocking {
                    LocalOperations(root, { false }).perform(Action.MOVE, source, dest, null,
                        { Conflict.REPLACE }, {})
                }
            }
            assertTrue(source.exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
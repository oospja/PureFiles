package com.purefiles.explorer

import android.os.Bundle
import android.os.Debug
import android.os.Environment
import androidx.test.platform.app.InstrumentationRegistry
import com.purefiles.explorer.core.model.FileEntry
import com.purefiles.explorer.core.model.FileRef
import com.purefiles.explorer.core.storage.FolderStore
import com.purefiles.explorer.feature.browser.Order
import com.purefiles.explorer.feature.browser.ordered
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.system.measureNanoTime

private object RustSort {
    init { System.loadLibrary("pfsort") }
    private external fun sort(buffer: ByteBuffer, count: Int): Boolean

    fun sorted(items: List<FileEntry>): List<FileEntry> {
        if (items.isEmpty()) return items
        val names = items.map { it.name.lowercase() }
        val header = (3 * items.size + 1) * 4
        val bytes = header + names.sumOf { it.length.toLong() } * 2
        require(bytes <= 16_777_216)
        val buffer = ByteBuffer.allocateDirect((bytes.toInt() + 3) and -4).order(ByteOrder.nativeOrder())
        val words = buffer.asIntBuffer()
        words.position(items.size)
        buffer.position(header)
        val chars = buffer.asCharBuffer()
        for ((i, name) in names.withIndex()) {
            words.put(chars.position()).put(if (items[i].directory) 0 else 1)
            chars.put(name)
        }
        words.put(chars.position())
        buffer.clear()
        check(sort(buffer, items.size))
        return List(items.size) { items[words.get(it)] }
    }
}

class SortBenchmark {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private fun report(msg: String) = runner.sendStatus(0, Bundle().apply { putString("stream", msg + "\n") })

    @Test fun localSearchTracksChanges() = runBlocking {
        assumeTrue(Environment.isExternalStorageManager())
        val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val dir = Files.createTempDirectory(base.toPath(), "pf-search").toFile()
        val ref = FileRef.Local(dir.path)
        val store = FolderStore(runner.targetContext)
        val first = dir.resolve("Файл.txt")
        val second = dir.resolve("Другой.txt")
        try {
            check(first.createNewFile())
            assertEquals(listOf(first.name), store.matching(ref, "фАЙ").map { it.name })
            check(first.renameTo(second))
            assertTrue(store.matching(ref, "фАЙ").isEmpty())
            assertEquals(listOf(second.name), store.matching(ref, "дру").map { it.name })
            check(second.delete())
            assertTrue(store.matching(ref, "дру").isEmpty())
            assertTrue(runCatching { store.matching(FileRef.Local("/"), "txt") }
                .exceptionOrNull() is SecurityException)
        } finally {
            first.delete()
            second.delete()
            check(dir.delete())
        }
    }

    @Test fun localSearch() = runBlocking {
        val name = InstrumentationRegistry.getArguments().getString("pfFixture")
        assumeTrue(name != null)
        require(name!!.matches(Regex("pfbench[A-Za-z0-9]{8}")))
        val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val ref = FileRef.Local(base.resolve(name).path)
        val store = FolderStore(runner.targetContext)
        val query = "ENTRY-98"
        val rows = store.list(ref)
        assertEquals(10000, rows.size)
        val expected = rows.filter { it.name.contains(query, true) }.ordered(Order.NAME)
        assertEquals(111, expected.size)
        val times = List(3) { mutableListOf<Long>() }
        val cpu = List(3) { mutableListOf<Long>() }
        val allocated = List(3) { mutableListOf<Long>() }
        fun bytes() = Debug.getRuntimeStat("art.gc.bytes-allocated")?.toLongOrNull()
        repeat(11) { round ->
            repeat(3) { step ->
                val method = (step + round) % 3
                lateinit var result: List<FileEntry>
                val before = bytes()
                val startCpu = Debug.threadCpuTimeNanos()
                val ns = measureNanoTime {
                    result = when (method) {
                        0 -> store.list(ref).filter { it.name.contains(query, true) }
                        1 -> store.matching(ref, query)
                        else -> rows.filter { it.name.contains(query, true) }
                    }.ordered(Order.NAME)
                }
                val elapsedCpu = Debug.threadCpuTimeNanos() - startCpu
                val after = bytes()
                assertEquals(expected, result)
                if (round >= 2) {
                    times[method].add(ns / 1000)
                    cpu[method].add(elapsedCpu / 1000)
                    if (before != null && after != null) allocated[method].add(after - before)
                }
            }
        }
        report("cpuUs=" + cpu.map { it.sorted()[4] } + " allocatedBytes=" +
            allocated.map { it.sorted().getOrNull(4) })
        report("search medianUs=" + times.map { it.sorted()[4] } + " samples=$times")
    }

    @Test fun compare() = runBlocking {
        val mode = InstrumentationRegistry.getArguments().getString("pfSort")
        assumeTrue(mode == "true" || mode == "large")
        val store = FolderStore(runner.targetContext)
        val methods = mutableListOf<(List<FileEntry>) -> List<FileEntry>>(
            { entries -> entries.sortedWith(compareByDescending<FileEntry> { it.directory }
                .then(compareBy<FileEntry> { it.name.lowercase() }).thenBy { it.name.lowercase() }) },
            { it.ordered(Order.NAME) }
        )
        if (mode == "true") methods.add(RustSort::sorted)
        suspend fun bench(label: String, load: suspend () -> List<FileEntry>) {
            val expected = methods.first()(load())
            val times = List(methods.size) { mutableListOf<Long>() }
            repeat(12) { round ->
                for (j in methods.indices) {
                    val k = (round + j) % methods.size
                    lateinit var result: List<FileEntry>
                    val ns = measureNanoTime { result = methods[k](load()) }
                    assertEquals(expected, result)
                    if (round >= 3) times[k].add(ns / 1000)
                }
            }
            report("$label medianUs=" + times.map { it.sorted()[4] } + " samplesUs=$times")
        }
        val mixed = List(10000) { i ->
            val name = listOf("Файл", "FILE", "file", "İ", "😀", "е́", "Я")[i % 7] + (i / 7) + ".TXT"
            FileEntry(FileRef.Local("/fixture-$i"), name, i % 11 == 0, null, null, null, emptySet())
        }.shuffled(kotlin.random.Random(75))
        bench("mixed10000") { mixed }
        check(Environment.isExternalStorageManager())
        val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val dir = Files.createTempDirectory(base.toPath(), "pf75").toFile()
        val count = if (mode == "large") 10000 else 1000
        val files = ArrayList<File>(count)
        try {
            repeat(count) { i ->
                val file = dir.resolve("entry-$i.txt")
                check(file.createNewFile())
                files.add(file)
                if (files.size % 2000 == 0) report("created=" + files.size)
            }
            val ref = FileRef.Local(dir.path)
            suspend fun read() = store.list(ref).also { assertEquals(count, it.size) }
            val snapshot = read()
            bench("sort$count") { snapshot }
            val reads = List(11) { measureNanoTime { read() } / 1000 }.drop(2)
            report("read$count medianUs=" + reads.sorted()[4] + " samplesUs=$reads")
            bench("disk$count") { read() }
            bench("search$count") {
                read().filter { it.name.contains("entry-98", true) }
                    .also { assertEquals(if (count == 10000) 111 else 11, it.size) }
            }
        } finally {
            files.forEachIndexed { index, file ->
                file.delete()
                if ((index + 1) % 2000 == 0) report("cleanup=" + (index + 1))
            }
            check(dir.delete())
        }
    }
}

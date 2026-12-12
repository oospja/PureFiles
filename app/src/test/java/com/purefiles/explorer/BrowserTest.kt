package com.purefiles.explorer

import com.purefiles.explorer.core.model.*
import com.purefiles.explorer.core.operations.*
import com.purefiles.explorer.feature.browser.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.nio.file.FileAlreadyExistsException

class BrowserTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun playbackTimeAndFormats() {
        assertEquals("0:00", playbackTime(0))
        assertEquals("61:02", playbackTime(3662999))
        assertTrue("video/mp4" in playableTypes)
        assertTrue("audio/mpeg" in playableTypes)
        assertFalse("application/vnd.apple.mpegurl" in playableTypes)
    }

    @Test fun invalidNames() {
        for (name in listOf("", " ", ".", "..", "a/b", "a\\b", "a\u0000", "я".repeat(128))) {
            assertFalse(validName(name))
        }
    }

    @Test fun conflictsPreserveOriginal() {
        val file = temp.newFile("Фото.jpg")
        file.writeText("original")
        for (dir in listOf(true, false)) {
            assertThrows(FileAlreadyExistsException::class.java) { createNew(temp.root, file.name, dir) }
        }
        assertEquals("original", file.readText())
    }

    @Test fun directoriesStayFirst() {
        fun entry(name: String, dir: Boolean) = FileEntry(FileRef.Local("/$name"), name, dir,
            null, null, null, emptySet())
        val rows = listOf(entry("a", false), entry("z", true), entry("b", false))
        assertEquals(listOf("z", "b", "a"), rows.ordered(Order.NAME, true).map { it.name })
        assertEquals(listOf("z", "a", "b"), rows.ordered(Order.NAME).map { it.name })
    }

    @Test fun nameKeysRetainStableOrderAndOriginalEntries() {
        val rows = listOf("Я", "я", "Ё", "ё", "A", "a", "İ", "i̇", "😀", "a", "Я", "A")
            .mapIndexed { i, name ->
                FileEntry(FileRef.Local("/item-$i"), name, i >= 9, null, null, null, emptySet())
            }
        val original = rows.toList()
        for (descending in listOf(false, true)) {
            val actual = rows.ordered(Order.NAME, descending)
            val expected = listOf(true, false).flatMap { directory ->
                val group = rows.filter { it.directory == directory }
                if (descending) group.sortedByDescending { it.name.lowercase() }
                else group.sortedBy { it.name.lowercase() }
            }
            assertEquals(expected, actual)
            actual.forEachIndexed { index, entry -> assertSame(expected[index], entry) }
            assertEquals(original, rows)
        }
        assertTrue(emptyList<FileEntry>().ordered(Order.NAME).isEmpty())
        assertEquals(rows.take(1), rows.take(1).ordered(Order.NAME))
    }
}

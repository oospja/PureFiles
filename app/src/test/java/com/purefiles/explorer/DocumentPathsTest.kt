package com.purefiles.explorer

import com.purefiles.explorer.core.storage.DocumentPaths
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.io.FileNotFoundException

class DocumentPathsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun onlyVisibleDescendants() {
        val root = temp.newFolder("Download").canonicalFile
        val paths = DocumentPaths(root)
        val folder = root.resolve("folder").apply { mkdir() }
        val visible = folder.resolve("test.txt").apply { writeText("ok") }
        root.resolve(".secret").writeText("hidden")
        root.resolve("Android/data").mkdirs()
        temp.newFile("outside")
        assertEquals(root, paths.resolve(""))
        assertEquals(visible, paths.resolve("folder/test.txt"))
        for (path in listOf("../outside", "/outside", "folder/../../outside", ".secret",
            "Android/data", "folder//test.txt", "./folder", "folder\\test.txt", "folder/.", "missing")) {
            assertThrows(FileNotFoundException::class.java) { paths.resolve(path) }
        }
    }
}

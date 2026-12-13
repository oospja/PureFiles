package com.purefiles.explorer

import com.purefiles.explorer.core.operations.*
import org.junit.Assert.*
import org.junit.Test

class BatchNamesTest {
    @Test fun preservesExtensionOnlyForFiles() {
        assertEquals("Фото (1).JPG", numberedName("Фото", 0, "a.JPG", false))
        assertEquals("Фото (2)", numberedName("Фото", 1, "folder.dir", true))
        assertEquals("Фото (3)", numberedName("Фото", 2, ".hidden", false))
        assertEquals("Фото (4)", numberedName("Фото", 3, "README", false))
    }

    @Test fun rejectsOverflowAndInvalidPath() {
        assertFalse(validName(numberedName("a".repeat(250), 10, "a.txt", false)))
        assertFalse(validName(numberedName("../x", 0, "a.txt", false)))
    }
}

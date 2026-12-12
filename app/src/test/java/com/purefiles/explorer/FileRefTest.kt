package com.purefiles.explorer

import com.purefiles.explorer.core.model.FileRef
import org.junit.Assert.*
import org.junit.Test

class FileRefTest {
    @Test fun rejectsTraversalRelativeAndUriPaths() {
        for (path in listOf("../private", "/root/../private", "content://provider/id", "/a\u0000b")) {
            assertThrows(IllegalArgumentException::class.java) { FileRef.Local(path) }
        }
    }

    @Test fun preservesUnicodeAndDotsInNames() {
        val path = "/root/Фото/снимок..jpg"
        assertEquals(path, FileRef.Local(path).path)
    }
}
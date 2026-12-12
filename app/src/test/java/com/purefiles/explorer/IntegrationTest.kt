package com.purefiles.explorer

import com.purefiles.explorer.integration.*
import org.junit.Assert.*
import org.junit.Test

class IntegrationTest {
    @Test fun mimeIntersection() {
        val filter = PickFilter("image/*", listOf("image/jpeg", "text/plain"), true)
        assertTrue(filter.matches("image/jpeg"))
        assertFalse(filter.matches("image/png"))
        assertFalse(filter.matches("text/plain"))
        assertEquals("text/plain", mimeType("Text/Plain; charset=UTF-8"))
        for (invalid in listOf(null, "plain", "*/plain", "text/", "x/y/z")) {
            assertThrows(IllegalArgumentException::class.java) { mimeType(invalid) }
        }
    }

    @Test fun namesStayInsideDestination() {
        for (name in listOf("../a.txt", "a/b", ".hidden", "a\\b", "a\u0000", null, "а".repeat(150))) {
            assertEquals("safe.txt", importName(name, "safe.txt"))
        }
        assertEquals("фото.jpg", importName("фото.jpg", "safe.jpg"))
    }
}
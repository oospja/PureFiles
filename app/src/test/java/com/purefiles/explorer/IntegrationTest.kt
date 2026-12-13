package com.purefiles.explorer

import com.purefiles.explorer.integration.*
import org.junit.Assert.*
import org.junit.Test

class IntegrationTest {
    @Test fun mediaAndDocumentRouting() {
        assertEquals("audio/mpeg", resolvedType("song.MP3", null))
        assertEquals("audio/mpeg", resolvedType("track", "Audio/MP3"))
        assertEquals("video/mp4", resolvedType("a.MP4", "application/octet-stream"))
        assertEquals("application/pdf", resolvedType("a.PDF", null))
        assertEquals(DOCX, resolvedType("report.docx", "application/zip"))
        assertEquals("image/png", resolvedType("fake.mp4", "image/png"))
        assertEquals("text/csv", resolvedType("a.csv", "text/comma-separated-values"))
        assertEquals("application/xml", resolvedType("a.xml", "text/xml"))
        assertEquals(ODT, resolvedType("report.ODT", "application/zip"))
        for (ext in listOf("md", "markdown", "csv", "xml", "json", "odt")) {
            assertTrue(resolvedType("file.$ext", "application/octet-stream") in previewTypes)
        }
        assertEquals("image/png", resolvedType("fake.odt", "image/png"))
        assertNull(resolvedType("file.doc", null))
        assertFalse("*/*" in mediaViewTypes)
    }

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
package com.purefiles.explorer

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.purefiles.explorer.core.designsystem.*
import com.purefiles.explorer.core.model.*
import com.purefiles.explorer.data.*
import com.purefiles.explorer.feature.settings.parseHex
import org.junit.Assert.*
import org.junit.Test

class LibraryTest {
    @Test fun customAccentValidationAndContrast() {
        assertEquals(0x00ff01, parseHex("#00fF01"))
        for (invalid in listOf("FFF", "#ffggff", "#00112233", "1234567", "")) {
            assertNull(parseHex(invalid))
        }
        for (rgb in accents + listOf(0, 0xFFFFFF, 0xFFFF00)) {
            for (background in listOf(Color.Black, Color.White, color(0x151515), color(0xF6F7FB))) {
                val a = readable(color(rgb), background).luminance()
                val b = background.luminance()
                assertTrue((maxOf(a,b) + .05f) / (minOf(a,b) + .05f) >= 4.5f)
            }
        }
    }

    @Test fun categoryMatching() {
        val item = FileEntry(FileRef.Local("/Download/example.ZIP"), "example.ZIP", false,
            "application/zip", null, null, emptySet())
        assertTrue(Category.ARCHIVE.matches(item))
        assertTrue(Category.DOWNLOAD.matches(item))
        assertFalse(Category.APK.matches(item))
        assertFalse(Category.ARCHIVE.matches(item.copy(directory = true)))
        assertTrue(Category.DOCUMENT.matches(item.copy(name = "Example.PDF")))
        assertTrue(Category.VIDEO.matches(item.copy(mime = "video/mp4")))
        assertTrue(Category.MUSIC.matches(item.copy(mime = "audio/aac")))
        assertTrue(Category.PHOTO.matches(item.copy(mime = "image/png")))
    }
}
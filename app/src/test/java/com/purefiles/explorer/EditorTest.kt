package com.purefiles.explorer

import com.purefiles.explorer.integration.*
import org.junit.Assert.assertArrayEquals
import org.junit.Test

class EditorTest {
    @Test fun preservesEncoding() {
        assertArrayEquals("\uFEFFПривет\r\n".toByteArray(), editorBytes("Привет\r\n", true))
        assertArrayEquals(byteArrayOf(), editorBytes("", false))
    }

    @Test(expected = TextLimit::class) fun countsBytesIncludingBom() {
        editorBytes("я".repeat(524288), true)
    }

    @Test(expected = IllegalArgumentException::class) fun rejectsNullCharacter() {
        editorBytes("a\u0000b", false)
    }
}

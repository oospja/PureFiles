package com.purefiles.explorer

import android.content.Intent
import android.net.Uri
import com.purefiles.explorer.integration.*
import org.junit.Assert.*
import org.junit.Test

class IntegrationDeviceTest {
    @Test fun rejectUntrustedUris() {
        for (raw in listOf("file:///data/example", "content://own.open/file",
            "content://10@own.open/file", "content://demo/%2E%2E/file", "https://demo/example")) {
            assertThrows(IllegalArgumentException::class.java) { externalSource(Uri.parse(raw), "own.open") }
        }
    }

    @Test fun grantsAreReadOnlyAndLimitedToSelection() {
        val files = listOf("a", "b").map { Attachment(Uri.parse("content://demo/$it"), "text/plain") }
        val single = files.take(1).readIntent()
        assertEquals(files.first().uri, single.data)
        val multiple = files.readIntent(Intent.ACTION_SEND_MULTIPLE)
        assertNull(multiple.data)
        assertEquals(2, multiple.clipData!!.itemCount)
        assertEquals(files.map { it.uri }, multiple.attachments())
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, multiple.flags)
        assertThrows(IllegalArgumentException::class.java) {
            listOf(Attachment(Uri.parse("file:///demo"), "text/plain")).readIntent()
        }
    }

    @Test fun invalidRequestRejected() {
        assertThrows(IllegalArgumentException::class.java) { PickFilter.parse(Intent(Intent.ACTION_VIEW)) }
        assertThrows(IllegalArgumentException::class.java) { Intent(Intent.ACTION_SEND).attachments() }
    }
}
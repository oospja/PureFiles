package com.purefiles.explorer

import com.purefiles.explorer.data.*
import org.junit.Assert.*
import org.junit.Test

class PortableSettingsTest {
    private val sample = PortableSettings(Appearance(2, 0xabcdef, large = true), "SIZE", true, true, false)
    @Test fun roundTrip() {
        assertEquals(sample, PortableSettings.read(sample.encode().byteInputStream()))
    }
    @Test fun rejectsBadData() {
        val valid = sample.encode()
        for (bad in listOf("", valid + "extra", valid.replace("SIZE", "PATH"), valid.replace("true", "1"),
                valid.replace("PureFiles/1", "PureFiles/2"), "x".repeat(513),
                sample.copy(style = Appearance(rgb = -1)).encode())) {
            assertThrows(IllegalArgumentException::class.java) { PortableSettings.read(bad.byteInputStream()) }
        }
    }
}

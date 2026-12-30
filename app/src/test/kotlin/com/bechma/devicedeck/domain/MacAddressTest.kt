package com.bechma.devicedeck.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MacAddressTest {

    @Test
    fun parsesColonDashDotAndRawFormats() {
        assertEquals("AA:BB:CC:DD:EE:FF", MacAddress.parse("aa:bb:cc:dd:ee:ff").normalized)
        assertEquals("AA:BB:CC:DD:EE:FF", MacAddress.parse("AA-BB-CC-DD-EE-FF").normalized)
        assertEquals("AA:BB:CC:DD:EE:FF", MacAddress.parse("aabb.ccdd.eeff").normalized)
        assertEquals("AA:BB:CC:DD:EE:FF", MacAddress.parse("aabbccddeeff").normalized)
    }

    @Test
    fun convertsToExactSixBytes() {
        val bytes = MacAddress.parse("01:23:45:67:89:AB").toBytes()
        assertArrayEquals(
            byteArrayOf(
                0x01.toByte(),
                0x23.toByte(),
                0x45.toByte(),
                0x67.toByte(),
                0x89.toByte(),
                0xAB.toByte(),
            ),
            bytes,
        )
    }

    @Test
    fun rejectsMalformedAddresses() {
        assertNull(MacAddress.parseOrNull(""))
        assertNull(MacAddress.parseOrNull("AA:BB:CC:DD:EE"))
        assertNull(MacAddress.parseOrNull("GG:BB:CC:DD:EE:FF"))
        assertNull(MacAddress.parseOrNull("AA:BB:CC:DD:EE:FF:00"))
    }
}

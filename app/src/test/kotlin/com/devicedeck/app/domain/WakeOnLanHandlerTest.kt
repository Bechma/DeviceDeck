package com.devicedeck.app.domain

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeOnLanHandlerTest {

    @Test
    fun buildsValid102ByteMagicPacket() {
        val mac = MacAddress.parse("DE:AD:BE:EF:12:34")
        val packet = WakeOnLanHandler.buildMagicPacket(mac)

        assertEquals(102, packet.size)
        for (i in 0 until 6) {
            assertEquals(0xFF.toByte(), packet[i])
        }
        val expectedMac = mac.toBytes()
        for (rep in 0 until 16) {
            val slice = packet.copyOfRange(6 + rep * 6, 6 + (rep + 1) * 6)
            assertArrayEquals(expectedMac, slice)
        }
    }

    @Test
    fun sendsPacketWithExpectedHostAndPort() = runTest {
        var capturedHost: String? = null
        var capturedPort: Int? = null
        var capturedPayload: ByteArray? = null

        val handler = WakeOnLanHandler { payload, host, port ->
            capturedPayload = payload
            capturedHost = host
            capturedPort = port
        }

        val device = Device(
            id = "dev-1",
            name = "Home NAS",
            requests = listOf(
                WakeOnLanRequest(
                    id = "req-1",
                    macAddress = "00:11:22:33:44:55",
                    broadcastAddress = "192.0.2.255",
                    port = 7,
                ),
            ),
        )

        val result = handler.execute(device, device.primaryWakeOnLan!!)

        assertTrue(result is RequestExecutionResult.Success)
        assertEquals("192.0.2.255", capturedHost)
        assertEquals(7, capturedPort)
        assertEquals(102, capturedPayload?.size)
    }

    @Test
    fun rejectsInvalidPort() = runTest {
        val handler = WakeOnLanHandler { _, _, _ -> error("Should not send") }
        val result = handler.sendPacket(
            macAddress = "00:11:22:33:44:55",
            broadcastAddress = "255.255.255.255",
            port = 70_000,
        )
        assertTrue(result is RequestExecutionResult.Failure)
    }
}

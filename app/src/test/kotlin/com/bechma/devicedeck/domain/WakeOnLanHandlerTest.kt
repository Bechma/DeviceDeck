package com.bechma.devicedeck.domain

import java.net.Inet4Address
import java.net.InetAddress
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

    @Test
    fun derivesBroadcastFromIpv4AndPrefixLength() {
        val subnet = LocalIpv4Subnet.fromAddressAndPrefix(
            address = InetAddress.getByName("192.0.2.10") as Inet4Address,
            prefixLength = 24,
        )
        assertEquals("192.0.2.255", subnet?.broadcast?.hostAddress)
    }

    @Test
    fun expandsSameSubnetUnicastTargetToSubnetBroadcast() {
        val lanSubnet = LocalIpv4Subnet(
            address = InetAddress.getByName("192.0.2.10") as Inet4Address,
            prefixLength = 24,
            broadcast = InetAddress.getByName("192.0.2.255") as Inet4Address,
        )

        val destinations = DefaultUdpPacketSender.resolveWakeDestinations(
            target = InetAddress.getByName("192.0.2.20"),
            localSubnets = listOf(lanSubnet),
        ).map { it.hostAddress }

        assertEquals(
            listOf("192.0.2.255", "255.255.255.255", "192.0.2.20"),
            destinations,
        )
    }

    @Test
    fun expandsLimitedBroadcastToIncludeLocalSubnetBroadcast() {
        val lanSubnet = LocalIpv4Subnet(
            address = InetAddress.getByName("192.0.2.10") as Inet4Address,
            prefixLength = 24,
            broadcast = InetAddress.getByName("192.0.2.255") as Inet4Address,
        )

        val destinations = DefaultUdpPacketSender.resolveWakeDestinations(
            target = InetAddress.getByName("255.255.255.255"),
            localSubnets = listOf(lanSubnet),
        ).map { it.hostAddress }

        assertEquals(
            listOf("192.0.2.255", "255.255.255.255"),
            destinations,
        )
    }

    @Test
    fun preservesRemoteOrOtherSubnetTargetWithoutLocalBroadcast() {
        val lanSubnet = LocalIpv4Subnet(
            address = InetAddress.getByName("192.0.2.10") as Inet4Address,
            prefixLength = 24,
            broadcast = InetAddress.getByName("192.0.2.255") as Inet4Address,
        )

        val destinations = DefaultUdpPacketSender.resolveWakeDestinations(
            target = InetAddress.getByName("198.51.100.20"),
            localSubnets = listOf(lanSubnet),
        ).map { it.hostAddress }

        assertEquals(listOf("198.51.100.20"), destinations)
    }
}

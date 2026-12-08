package com.devicedeck.app.domain

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.coroutines.cancellation.CancellationException
import kotlin.reflect.KClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun interface UdpPacketSender {
    suspend fun send(payload: ByteArray, host: String, port: Int)
}

object DefaultUdpPacketSender : UdpPacketSender {
    override suspend fun send(payload: ByteArray, host: String, port: Int) {
        withContext(Dispatchers.IO) {
            val address = InetAddress.getByName(host)
            DatagramSocket().use { socket ->
                socket.broadcast = true
                val packet = DatagramPacket(payload, payload.size, address, port)
                socket.send(packet)
            }
        }
    }
}

class WakeOnLanHandler(
    private val udpPacketSender: UdpPacketSender = DefaultUdpPacketSender,
) : DeviceRequestHandler<WakeOnLanRequest> {

    override val requestType: KClass<WakeOnLanRequest> = WakeOnLanRequest::class

    override suspend fun execute(
        device: Device,
        request: WakeOnLanRequest,
    ): RequestExecutionResult = sendPacket(
        macAddress = request.macAddress,
        broadcastAddress = request.broadcastAddress,
        port = request.port,
        targetName = device.name,
    )

    suspend fun sendPacket(
        macAddress: String,
        broadcastAddress: String = WakeOnLanRequest.DEFAULT_BROADCAST_ADDRESS,
        port: Int = WakeOnLanRequest.DEFAULT_PORT,
        targetName: String? = null,
    ): RequestExecutionResult {
        val parsedMac = MacAddress.parseOrNull(macAddress)
            ?: return RequestExecutionResult.Failure("Invalid MAC address: $macAddress")

        val host = broadcastAddress.trim().ifEmpty { WakeOnLanRequest.DEFAULT_BROADCAST_ADDRESS }
        if (port !in 1..65535) {
            return RequestExecutionResult.Failure("Port must be between 1 and 65535 (got $port).")
        }

        return try {
            val magicPacket = buildMagicPacket(parsedMac)
            udpPacketSender.send(payload = magicPacket, host = host, port = port)
            val label = targetName?.let { "$it ($parsedMac)" } ?: parsedMac.normalized
            RequestExecutionResult.Success("Sent Wake-on-LAN packet to $label via $host:$port")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RequestExecutionResult.Failure(
                message = "Failed to send Wake-on-LAN packet: ${e.message ?: e::class.simpleName}",
                cause = e,
            )
        }
    }

    companion object {
        const val MAGIC_PACKET_SIZE = 102

        fun buildMagicPacket(mac: MacAddress): ByteArray {
            val macBytes = mac.toBytes()
            val packet = ByteArray(MAGIC_PACKET_SIZE)
            packet.fill(0xFF.toByte(), fromIndex = 0, toIndex = 6)
            for (i in 0 until 16) {
                macBytes.copyInto(destination = packet, destinationOffset = 6 + i * 6)
            }
            return packet
        }
    }
}

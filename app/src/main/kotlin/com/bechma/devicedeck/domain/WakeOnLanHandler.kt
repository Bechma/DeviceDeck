package com.bechma.devicedeck.domain

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import kotlin.coroutines.cancellation.CancellationException
import kotlin.reflect.KClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

fun interface UdpPacketSender {
    suspend fun send(payload: ByteArray, host: String, port: Int)
}

data class LocalIpv4Subnet(
    val address: Inet4Address,
    val prefixLength: Int,
    val broadcast: Inet4Address,
) {
    fun contains(candidate: Inet4Address): Boolean {
        if (prefixLength <= 0) return true
        if (prefixLength >= 32) return address == candidate
        val mask = (-1 shl (32 - prefixLength))
        return (address.toInt32() and mask) == (candidate.toInt32() and mask)
    }

    companion object {
        fun fromAddressAndPrefix(address: Inet4Address, prefixLength: Int): LocalIpv4Subnet? {
            if (prefixLength !in 1..30) return null
            val mask = (-1 shl (32 - prefixLength))
            val broadcastInt = address.toInt32() or mask.inv()
            val broadcastBytes = byteArrayOf(
                ((broadcastInt ushr 24) and 0xFF).toByte(),
                ((broadcastInt ushr 16) and 0xFF).toByte(),
                ((broadcastInt ushr 8) and 0xFF).toByte(),
                (broadcastInt and 0xFF).toByte(),
            )
            val broadcast = InetAddress.getByAddress(broadcastBytes) as? Inet4Address ?: return null
            return LocalIpv4Subnet(
                address = address,
                prefixLength = prefixLength,
                broadcast = broadcast,
            )
        }
    }
}

private fun Inet4Address.toInt32(): Int {
    val b = address
    return ((b[0].toInt() and 0xFF) shl 24) or
        ((b[1].toInt() and 0xFF) shl 16) or
        ((b[2].toInt() and 0xFF) shl 8) or
        (b[3].toInt() and 0xFF)
}

class DefaultUdpPacketSender(
    private val bindLocalSocket: ((DatagramSocket) -> Unit)? = null,
    private val localSubnetsProvider: () -> List<LocalIpv4Subnet> = ::discoverLocalIpv4Subnets,
    private val logger: ((String) -> Unit)? = null,
    private val repeatCount: Int = 3,
    private val repeatDelayMs: Long = 35L,
) : UdpPacketSender {

    override suspend fun send(payload: ByteArray, host: String, port: Int) {
        withContext(Dispatchers.IO) {
            val target = InetAddress.getByName(host)
            val localSubnets = runCatching { localSubnetsProvider() }
                .onFailure { logger?.invoke("localSubnetsProvider failed: ${it.message}") }
                .getOrDefault(emptyList())
                .ifEmpty {
                    runCatching { discoverLocalIpv4Subnets() }.getOrDefault(emptyList())
                }
            val destinations = resolveWakeDestinations(target = target, localSubnets = localSubnets)
            val isLocalOrBroadcast = target.hostAddress == WakeOnLanRequest.DEFAULT_BROADCAST_ADDRESS ||
                target.isSiteLocalAddress ||
                (target is Inet4Address && localSubnets.any { it.contains(target) || it.broadcast == target })

            logger?.invoke(
                "Sending WoL (${payload.size}B) host=$host port=$port localSubnets=${
                    localSubnets.map { "${it.address.hostAddress}/${it.prefixLength}->${it.broadcast.hostAddress}" }
                } destinations=${destinations.map { it.hostAddress }}",
            )

            var sentAny = false
            var firstError: Exception? = null

            DatagramSocket().use { socket ->
                socket.broadcast = true
                if (isLocalOrBroadcast) {
                    val bindResult = runCatching { bindLocalSocket?.invoke(socket) }
                    bindResult.exceptionOrNull()?.let {
                        logger?.invoke("bindLocalSocket warning: ${it.message}")
                    }
                }
                val attempts = repeatCount.coerceAtLeast(1)
                for (attempt in 0 until attempts) {
                    for (destination in destinations) {
                        try {
                            val packet = DatagramPacket(payload, payload.size, destination, port)
                            socket.send(packet)
                            sentAny = true
                            if (attempt == 0) {
                                logger?.invoke("Sent WoL UDP packet to ${destination.hostAddress}:$port")
                            }
                        } catch (e: Exception) {
                            if (attempt == 0) {
                                logger?.invoke("Failed WoL UDP send to ${destination.hostAddress}:$port: ${e.message}")
                            }
                            if (firstError == null) firstError = e
                        }
                    }
                    if (attempt + 1 < attempts && repeatDelayMs > 0L) {
                        delay(repeatDelayMs)
                    }
                }
            }

            if (!sentAny && firstError != null) {
                throw firstError
            }
        }
    }

    companion object {
        private val LIMITED_BROADCAST: InetAddress =
            InetAddress.getByAddress(byteArrayOf(-1, -1, -1, -1))

        /**
         * Resolves the UDP destination addresses to transmit a Wake-on-LAN magic packet to.
         *
         * - When [target] is `255.255.255.255`, also includes each active local IPv4 subnet's
         *   directed broadcast (for example `192.0.2.255`), since many routers and Wi-Fi stacks
         *   require subnet-directed broadcasts for sleeping hosts.
         * - When [target] is a unicast host IP inside one of the device's active local subnets
         *   (for example `192.0.2.20` on `192.0.2.0/24`), also sends to that subnet's
         *   directed broadcast (`192.0.2.255`) and `255.255.255.255`, because a powered-off PC
         *   cannot answer ARP for unicast frames.
         * - Always includes [target] so router port-forwarding / Wake-on-WAN and static ARP setups
         *   continue to work.
         */
        fun resolveWakeDestinations(
            target: InetAddress,
            localSubnets: List<LocalIpv4Subnet>,
        ): List<InetAddress> {
            val destinations = LinkedHashSet<InetAddress>()

            if (target == LIMITED_BROADCAST) {
                localSubnets.forEach { destinations.add(it.broadcast) }
                destinations.add(target)
                return destinations.toList()
            }

            if (target is Inet4Address) {
                val matchingSubnets = localSubnets.filter { it.contains(target) }
                if (matchingSubnets.isNotEmpty()) {
                    matchingSubnets.forEach { destinations.add(it.broadcast) }
                    destinations.add(LIMITED_BROADCAST)
                }
            }

            destinations.add(target)
            return destinations.toList()
        }

        fun discoverLocalIpv4Subnets(): List<LocalIpv4Subnet> {
            val result = mutableListOf<LocalIpv4Subnet>()
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return result
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                for (ifaceAddr in iface.interfaceAddresses) {
                    val addr = ifaceAddr.address as? Inet4Address ?: continue
                    val broadcast = ifaceAddr.broadcast as? Inet4Address ?: continue
                    if (broadcast == LIMITED_BROADCAST) continue
                    result.add(
                        LocalIpv4Subnet(
                            address = addr,
                            prefixLength = ifaceAddr.networkPrefixLength.toInt(),
                            broadcast = broadcast,
                        ),
                    )
                }
            }
            return result
        }
    }
}

class WakeOnLanHandler(
    private val udpPacketSender: UdpPacketSender = DefaultUdpPacketSender(),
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

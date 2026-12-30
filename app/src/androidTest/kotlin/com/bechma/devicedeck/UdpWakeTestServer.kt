package com.bechma.devicedeck

import java.io.Closeable
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

data class CapturedMagicPacket(
    val sourceAddress: String,
    val length: Int,
    val normalizedMac: String?,
    val rawBytes: ByteArray,
)

/**
 * Real in-emulator UDP server that binds to 127.0.0.1 on an ephemeral port and validates incoming
 * 102-byte Wake-on-LAN magic packets (6 x 0xFF followed by 16 repetitions of the 6-byte MAC).
 */
class UdpWakeTestServer : Closeable {
    private val socket = DatagramSocket(0, InetAddress.getByName("127.0.0.1")).apply {
        soTimeout = 200
    }
    val port: Int = socket.localPort

    @Volatile
    private var running = true

    private val packets = CopyOnWriteArrayList<CapturedMagicPacket>()
    private val waiters = CopyOnWriteArrayList<Pair<String, CountDownLatch>>()

    private val listenerThread = thread(start = true, isDaemon = true, name = "UdpWakeTestServer-$port") {
        val buffer = ByteArray(1024)
        while (running && !socket.isClosed) {
            try {
                val datagram = DatagramPacket(buffer, buffer.size)
                socket.receive(datagram)
                val payload = datagram.data.copyOf(datagram.length)
                val parsedMac = parseMagicPacket(payload)
                val captured = CapturedMagicPacket(
                    sourceAddress = datagram.address.hostAddress.orEmpty(),
                    length = datagram.length,
                    normalizedMac = parsedMac,
                    rawBytes = payload,
                )
                packets.add(captured)
                if (parsedMac != null) {
                    waiters.forEach { (expectedMac, latch) ->
                        if (expectedMac.equals(parsedMac, ignoreCase = true)) {
                            latch.countDown()
                        }
                    }
                }
            } catch (_: SocketTimeoutException) {
                // Poll running flag.
            } catch (_: SocketException) {
                break
            }
        }
    }

    fun receivedPackets(): List<CapturedMagicPacket> = packets.toList()

    fun awaitMagicPackets(
        expectedMac: String,
        minCount: Int = 1,
        timeoutMs: Long = 5_000L,
    ): List<CapturedMagicPacket> {
        val alreadyMatched = packets.count { it.normalizedMac.equals(expectedMac, ignoreCase = true) }
        val remaining = (minCount - alreadyMatched).coerceAtLeast(0)
        if (remaining > 0) {
            val latch = CountDownLatch(remaining)
            val entry = expectedMac to latch
            waiters.add(entry)
            try {
                // Re-check in case packets arrived while registering the waiter.
                val nowMatched = packets.count { it.normalizedMac.equals(expectedMac, ignoreCase = true) }
                if (nowMatched < minCount) {
                    latch.await(timeoutMs, TimeUnit.MILLISECONDS)
                }
            } finally {
                waiters.remove(entry)
            }
        }
        return packets.filter { it.normalizedMac.equals(expectedMac, ignoreCase = true) }
    }

    override fun close() {
        running = false
        socket.close()
        listenerThread.join(1_000L)
    }

    companion object {
        const val MAGIC_PACKET_SIZE = 102

        fun parseMagicPacket(payload: ByteArray): String? {
            if (payload.size != MAGIC_PACKET_SIZE) return null
            for (i in 0 until 6) {
                if (payload[i] != 0xFF.toByte()) return null
            }
            val mac = payload.copyOfRange(6, 12)
            for (rep in 1 until 16) {
                val offset = 6 + rep * 6
                for (j in 0 until 6) {
                    if (payload[offset + j] != mac[j]) return null
                }
            }
            return mac.joinToString(":") { byte -> "%02X".format(byte.toInt() and 0xFF) }
        }
    }
}

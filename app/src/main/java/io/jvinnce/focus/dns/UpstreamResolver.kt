package io.jvinnce.focus.dns

import java.io.DataInputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/** Sends a query to public DNS servers by IP address and returns the raw answer. */
class UpstreamResolver(
    private val servers: List<InetSocketAddress> = DEFAULT,
    private val protectUdp: (DatagramSocket) -> Unit,
    private val protectTcp: (Socket) -> Unit,
) {

    fun resolve(query: ByteArray, question: DnsQuestion): ByteArray? {
        for (server in servers) {
            val answer = runCatching { overUdp(server, query, question) }.getOrNull() ?: continue
            if (!DnsPacket.isTruncated(answer)) return answer
            // The tunnel has no TCP, so an answer too big for UDP is fetched over TCP here
            return runCatching { overTcp(server, query) }.getOrNull()
                ?.takeIf { DnsPacket.isAnswerTo(query, question, it) } ?: answer
        }
        return null
    }

    private fun overUdp(server: InetSocketAddress, query: ByteArray, question: DnsQuestion): ByteArray? =
        DatagramSocket().use { socket ->
            protectUdp(socket)
            socket.connect(server)
            socket.send(DatagramPacket(query, query.size))
            val buffer = ByteArray(4096)
            val deadline = System.nanoTime() + TIMEOUT_MS * 1_000_000L
            var answer: ByteArray? = null
            while (answer == null) {
                val left = ((deadline - System.nanoTime()) / 1_000_000).toInt()
                if (left <= 0) break
                socket.soTimeout = left // throws when it runs out
                val packet = DatagramPacket(buffer, buffer.size)
                socket.receive(packet)
                answer = buffer.copyOf(packet.length).takeIf { DnsPacket.isAnswerTo(query, question, it) }
            }
            answer
        }

    private fun overTcp(server: InetSocketAddress, query: ByteArray): ByteArray = Socket().use { socket ->
        socket.bind(null) // creates the socket, which must exist before it can be protected
        protectTcp(socket)
        socket.connect(server, TIMEOUT_MS)
        socket.soTimeout = TIMEOUT_MS
        val message = byteArrayOf((query.size ushr 8).toByte(), query.size.toByte()) + query
        socket.getOutputStream().run { write(message); flush() }
        val input = DataInputStream(socket.getInputStream())
        ByteArray(input.readUnsignedShort()).also { input.readFully(it) }
    }

    companion object {
        private const val TIMEOUT_MS = 2_500

        val DEFAULT = listOf("1.1.1.1", "9.9.9.9").map { InetSocketAddress(InetAddress.getByName(it), DnsPacket.DNS_PORT) }
    }
}

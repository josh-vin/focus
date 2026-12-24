package io.jvinnce.focus.dns

/** An IPv4 UDP datagram read from the tun interface. Addresses and ports are as sent by the app. */
class UdpDatagram(
    val source: ByteArray,
    val destination: ByteArray,
    val sourcePort: Int,
    val destinationPort: Int,
    val payload: ByteArray,
)

data class DnsQuestion(val name: String, val type: Int, val end: Int)

/**
 * The small part of IPv4, UDP and DNS that a DNS-only VPN needs. Input comes from other apps,
 * so every parser returns null on anything malformed and never throws.
 */
object DnsPacket {
    const val DNS_PORT = 53
    const val RCODE_FORMAT_ERROR = 1
    const val RCODE_SERVER_FAILURE = 2
    const val RCODE_NXDOMAIN = 3
    private const val HEADER = 12
    private const val PROTOCOL_UDP = 17

    fun parseUdp(buffer: ByteArray, length: Int): UdpDatagram? {
        if (length < 28 || length > buffer.size) return null
        if (u8(buffer, 0) ushr 4 != 4) return null
        val ipHeader = (u8(buffer, 0) and 0x0f) * 4
        val total = u16(buffer, 2)
        if (ipHeader < 20 || total > length || total < ipHeader + 8) return null
        if (u8(buffer, 9) != PROTOCOL_UDP) return null
        // More-fragments flag or a fragment offset: DNS queries are never fragmented
        if (u16(buffer, 6) and 0x3fff != 0) return null
        val udpLength = u16(buffer, ipHeader + 4)
        if (udpLength < 8 || ipHeader + udpLength > total) return null
        return UdpDatagram(
            source = buffer.copyOfRange(12, 16),
            destination = buffer.copyOfRange(16, 20),
            sourcePort = u16(buffer, ipHeader),
            destinationPort = u16(buffer, ipHeader + 2),
            payload = buffer.copyOfRange(ipHeader + 8, ipHeader + udpLength),
        )
    }

    /** The question of a standard query with exactly one question, or null. */
    fun parseQuestion(dns: ByteArray): DnsQuestion? {
        if (dns.size < HEADER) return null
        if (u8(dns, 2) and 0xf8 != 0) return null // a response, or not a standard query
        if (u16(dns, 4) != 1) return null
        val name = StringBuilder()
        var pos = HEADER
        while (true) {
            if (pos >= dns.size) return null
            val label = u8(dns, pos++)
            if (label == 0) break
            // Anything over 63 is a compression pointer, which has nothing to point at in a question
            if (label > 63 || pos + label > dns.size) return null
            if (name.isNotEmpty()) name.append('.')
            for (i in pos until pos + label) name.append(lower(u8(dns, i)))
            pos += label
            if (name.length > 253) return null
        }
        if (pos + 4 > dns.size) return null
        return DnsQuestion(name.toString(), u16(dns, pos), pos + 4)
    }

    /** An empty answer to [query] with [rcode]. Repeats the question when there is one. */
    fun errorResponse(query: ByteArray, question: DnsQuestion?, rcode: Int): ByteArray? {
        if (query.size < HEADER) return null
        val out = query.copyOf(question?.end ?: HEADER)
        out[2] = (0x80 or (u8(query, 2) and 0x79)).toByte() // response, keep opcode and recursion desired
        out[3] = (0x80 or rcode).toByte() // recursion available
        put16(out, 4, if (question == null) 0 else 1)
        for (i in 6 until HEADER) out[i] = 0
        return out
    }

    fun isTruncated(response: ByteArray) = response.size >= HEADER && u8(response, 2) and 0x02 != 0

    /** Whether [response] is a reply to [query]: same id and same question. */
    fun isAnswerTo(query: ByteArray, question: DnsQuestion, response: ByteArray): Boolean {
        if (response.size < question.end || u8(response, 2) and 0x80 == 0) return false
        if (u16(query, 0) != u16(response, 0)) return false
        for (i in HEADER until question.end) {
            if (lower(u8(query, i)) != lower(u8(response, i))) return false
        }
        return true
    }

    /** Wraps [dns] in an IPv4 UDP packet going back to the sender of [request]. */
    fun reply(request: UdpDatagram, dns: ByteArray): ByteArray {
        val udpLength = 8 + dns.size
        val out = ByteArray(20 + udpLength)
        out[0] = 0x45
        put16(out, 2, out.size)
        out[8] = 64 // ttl
        out[9] = PROTOCOL_UDP.toByte()
        request.destination.copyInto(out, 12)
        request.source.copyInto(out, 16)
        put16(out, 10, checksum(out, 0, 20, 0))
        put16(out, 20, request.destinationPort)
        put16(out, 22, request.sourcePort)
        put16(out, 24, udpLength)
        dns.copyInto(out, 28)
        val pseudoHeader = sum(out, 12, 8) + PROTOCOL_UDP + udpLength
        val udpChecksum = checksum(out, 20, udpLength, pseudoHeader)
        put16(out, 26, if (udpChecksum == 0) 0xffff else udpChecksum)
        return out
    }

    internal fun checksum(data: ByteArray, offset: Int, length: Int, initial: Long): Int {
        var total = initial + sum(data, offset, length)
        while (total ushr 16 != 0L) total = (total and 0xffff) + (total ushr 16)
        return total.toInt().inv() and 0xffff
    }

    private fun sum(data: ByteArray, offset: Int, length: Int): Long {
        var total = 0L
        for (i in 0 until length) {
            val byte = u8(data, offset + i)
            total += if (i % 2 == 0) byte shl 8 else byte
        }
        return total
    }

    private fun lower(byte: Int): Char = (if (byte in 65..90) byte + 32 else byte).toChar()
    private fun u8(data: ByteArray, at: Int) = data[at].toInt() and 0xff
    private fun u16(data: ByteArray, at: Int) = (u8(data, at) shl 8) or u8(data, at + 1)
    private fun put16(data: ByteArray, at: Int, value: Int) {
        data[at] = (value ushr 8).toByte()
        data[at + 1] = value.toByte()
    }
}

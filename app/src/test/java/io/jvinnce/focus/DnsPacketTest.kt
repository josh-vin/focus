package io.jvinnce.focus

import io.jvinnce.focus.dns.DnsPacket
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class DnsPacketTest {

    private fun hex(text: String) = text.filterNot { it.isWhitespace() }.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** id 1234, recursion desired, one A question for "Example.COM", plus an EDNS record. */
    private val query = hex("1234 0100 0001 0000 0000 0001 07 4578616d706c65 03 434f4d 00 0001 0001 00 0029 1000 0000 0000 0000")

    private fun packet(payload: ByteArray, edit: (ByteArray) -> Unit = {}): ByteArray {
        val length = 28 + payload.size
        val head = hex("4500 0000 0001 0000 40 11 0000 0a6fde01 0a6fde02 9c40 0035 0000 0000")
        val out = head + payload
        out[2] = (length shr 8).toByte(); out[3] = length.toByte()
        out[24] = ((payload.size + 8) shr 8).toByte(); out[25] = (payload.size + 8).toByte()
        edit(out)
        return out
    }

    @Test
    fun readsAUdpDatagram() {
        val raw = packet(query)
        val datagram = DnsPacket.parseUdp(raw.copyOf(1500), raw.size)!!
        assertArrayEquals(byteArrayOf(10, 111, -34, 1), datagram.source)
        assertArrayEquals(byteArrayOf(10, 111, -34, 2), datagram.destination)
        assertEquals(40000, datagram.sourcePort)
        assertEquals(53, datagram.destinationPort)
        assertArrayEquals(query, datagram.payload)
    }

    @Test
    fun readsAHeaderWithIpOptions() {
        val plain = packet(query)
        val withOptions = plain.copyOf(20) + ByteArray(4) + plain.copyOfRange(20, plain.size)
        withOptions[0] = 0x46
        withOptions[3] = withOptions.size.toByte()
        assertArrayEquals(query, DnsPacket.parseUdp(withOptions, withOptions.size)!!.payload)
    }

    @Test
    fun rejectsWhatIsNotAWholeIpv4UdpDatagram() {
        val good = packet(query)
        assertNull(DnsPacket.parseUdp(good, 27))
        assertNull(DnsPacket.parseUdp(good, good.size - 1))
        assertNull("IPv6", DnsPacket.parseUdp(packet(query) { it[0] = 0x65 }, good.size))
        assertNull("TCP", DnsPacket.parseUdp(packet(query) { it[9] = 6 }, good.size))
        assertNull("fragment", DnsPacket.parseUdp(packet(query) { it[6] = 0x20 }, good.size))
        assertNull("UDP length", DnsPacket.parseUdp(packet(query) { it[24] = 0x7f }, good.size))
        assertNull("header length", DnsPacket.parseUdp(packet(query) { it[0] = 0x41 }, good.size))
    }

    @Test
    fun readsTheQuestionInLowerCase() {
        val question = DnsPacket.parseQuestion(query)!!
        assertEquals("example.com", question.name)
        assertEquals(1, question.type)
        assertEquals(29, question.end)
    }

    @Test
    fun rejectsOddQuestions() {
        fun changed(edit: (ByteArray) -> Unit) = DnsPacket.parseQuestion(query.copyOf().also(edit))
        assertNull("two questions", changed { it[5] = 2 })
        assertNull("no question", changed { it[5] = 0 })
        assertNull("response", changed { it[2] = 0x81.toByte() })
        assertNull("compression pointer", changed { it[12] = 0xc0.toByte() })
        assertNull("label past the end", changed { it[12] = 60 })
        assertNull("cut off", DnsPacket.parseQuestion(query.copyOf(27)))
        assertNull("empty", DnsPacket.parseQuestion(ByteArray(0)))
    }

    @Test
    fun nxdomainKeepsIdAndQuestionOnly() {
        val question = DnsPacket.parseQuestion(query)!!
        val answer = DnsPacket.errorResponse(query, question, DnsPacket.RCODE_NXDOMAIN)!!
        assertArrayEquals(
            hex("1234 8183 0001 0000 0000 0000 07 4578616d706c65 03 434f4d 00 0001 0001"), answer
        )
        assertTrue(DnsPacket.isAnswerTo(query, question, answer))
    }

    @Test
    fun formatErrorWithoutAQuestion() {
        val answer = DnsPacket.errorResponse(query, null, DnsPacket.RCODE_FORMAT_ERROR)!!
        assertArrayEquals(hex("1234 8181 0000 0000 0000 0000"), answer)
        assertNull(DnsPacket.errorResponse(ByteArray(5), null, 1))
    }

    @Test
    fun replySwapsAddressesAndHasValidChecksums() {
        val raw = packet(query)
        val request = DnsPacket.parseUdp(raw, raw.size)!!
        for (dns in listOf(query, query + 7)) { // even and odd length
            val reply = DnsPacket.reply(request, dns)
            val parsed = DnsPacket.parseUdp(reply, reply.size)!!
            assertArrayEquals(request.destination, parsed.source)
            assertArrayEquals(request.source, parsed.destination)
            assertEquals(53, parsed.sourcePort)
            assertEquals(40000, parsed.destinationPort)
            assertArrayEquals(dns, parsed.payload)
            // Summing data that includes its own checksum gives zero
            assertEquals(0, DnsPacket.checksum(reply, 0, 20, 0))
            val pseudo = reply.copyOfRange(12, 20) + hex("0011") + byteArrayOf((dns.size + 8 shr 8).toByte(), (dns.size + 8).toByte())
            val whole = pseudo + reply.copyOfRange(20, reply.size)
            assertEquals(0, DnsPacket.checksum(whole, 0, whole.size, 0))
        }
    }

    @Test
    fun onlyAcceptsAnswersToTheSameQuery() {
        val question = DnsPacket.parseQuestion(query)!!
        val answer = DnsPacket.errorResponse(query, question, 0)!!
        assertFalse(DnsPacket.isAnswerTo(query, question, query))
        assertFalse(DnsPacket.isAnswerTo(query, question, answer.copyOf().also { it[0] = 0 }))
        assertFalse(DnsPacket.isAnswerTo(query, question, answer.copyOf().also { it[14] = 'z'.code.toByte() }))
        assertFalse(DnsPacket.isAnswerTo(query, question, answer.copyOf(20)))
        assertFalse(DnsPacket.isTruncated(answer))
        assertTrue(DnsPacket.isTruncated(answer.copyOf().also { it[2] = 0x83.toByte() }))
    }

    /** The parsers read data from other apps, so nothing may throw. */
    @Test
    fun survivesRandomInput() {
        val random = Random(1)
        val good = packet(query)
        repeat(200_000) {
            val data = good.copyOf(random.nextInt(good.size + 1))
            repeat(random.nextInt(6)) { if (data.isNotEmpty()) data[random.nextInt(data.size)] = random.nextInt().toByte() }
            val payload = DnsPacket.parseUdp(data, data.size)?.payload ?: data
            val question = DnsPacket.parseQuestion(payload)
            if (question != null) assertNotNull(DnsPacket.errorResponse(payload, question, 3))
        }
    }
}

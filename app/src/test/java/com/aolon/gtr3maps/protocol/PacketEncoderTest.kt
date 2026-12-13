package com.aolon.gtr3maps.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PacketEncoderTest {

    @Test
    fun `encode short text fits in packet 0 and commit packet`() {
        val text = "→ 50m Belok"
        val encoded = PacketEncoder.encode(text, Gtr3Protocol.APP_ID_OTHERS_VIBRATE)

        // 11 chars -> 22 bytes UTF-16BE -> Packet 0 (16 bytes) + Packet 1 (6 bytes) + Commit
        assertEquals(22, encoded.totalLen)
        assertEquals(3, encoded.packets.size)

        val pkt0 = encoded.packets[0]
        assertEquals(20, pkt0.size)
        assertEquals(0xC5.toByte(), pkt0[0])
        assertEquals(0x00.toByte(), pkt0[1])
        assertEquals(0x04.toByte(), pkt0[2])
        assertEquals(22.toByte(), pkt0[3])
        assertEquals(0x21.toByte(), pkt0[4]) // '→' high byte
        assertEquals(0x92.toByte(), pkt0[5]) // '→' low byte

        val pkt1 = encoded.packets[1]
        assertEquals(8, pkt1.size) // 2 header + 6 payload
        assertEquals(0xC5.toByte(), pkt1[0])
        assertEquals(0x01.toByte(), pkt1[1])

        val commit = encoded.packets[2]
        assertArrayEquals(byteArrayOf(0xC5.toByte(), 0xFD.toByte()), commit)
    }

    @Test
    fun `encode truncates to 80 chars and keeps even byte boundaries across all chunks`() {
        val arrows = "↑→←↺✓"
        val input = arrows.repeat(20) // 100 chars > 80 limit
        val encoded = PacketEncoder.encode(input, Gtr3Protocol.APP_ID_GOOGLE_MAPS_SILENT)

        assertEquals(80, encoded.text.length)
        assertEquals(160, encoded.totalLen)

        // 160 bytes = 16 (pkt0) + 8 * 18 (seq 1..8) -> 9 data packets + 1 commit packet = 10 total
        assertEquals(10, encoded.packets.size)
        assertEquals(0xA6.toByte(), encoded.packets[0][2])
        assertEquals(160.toByte(), encoded.packets[0][3])

        val reconstructed = mutableListOf<Byte>()
        for (i in 0 until encoded.packets.size - 1) {
            val pkt = encoded.packets[i]
            val payload = if (i == 0) {
                assertEquals(0x00.toByte(), pkt[1])
                pkt.copyOfRange(4, pkt.size)
            } else {
                assertEquals(i.toByte(), pkt[1])
                pkt.copyOfRange(2, pkt.size)
            }
            assertEquals("Chunk $i payload must be even for UTF-16BE alignment", 0, payload.size % 2)
            payload.forEach { reconstructed.add(it) }
        }

        assertArrayEquals(
            byteArrayOf(0xC5.toByte(), 0xFD.toByte()),
            encoded.packets.last()
        )
        val decoded = String(reconstructed.toByteArray(), Charsets.UTF_16BE)
        assertEquals(input.take(80), decoded)
    }

    @Test
    fun `encode places unicode arrows cleanly across packet 0 and packet 1 boundary`() {
        // Indices 7 and 8 sit right on the 16-byte boundary of packet 0 / packet 1
        val text = "1234567→←12345678↺✓"
        val encoded = PacketEncoder.encode(text, Gtr3Protocol.APP_ID_OTHERS_VIBRATE)

        val payloadBytes = mutableListOf<Byte>()
        encoded.packets.dropLast(1).forEachIndexed { index, pkt ->
            val chunk = if (index == 0) pkt.copyOfRange(4, pkt.size) else pkt.copyOfRange(2, pkt.size)
            assertEquals(0, chunk.size % 2)
            chunk.forEach { payloadBytes.add(it) }
        }

        assertEquals(text, String(payloadBytes.toByteArray(), Charsets.UTF_16BE))
    }

    @Test
    fun `encode strips surrogate pair emoji so UTF-16BE alignment never breaks`() {
        val text = "→ 50m 🚗 Jl. Sudirman"
        val encoded = PacketEncoder.encode(text, Gtr3Protocol.APP_ID_OTHERS_VIBRATE)

        assertFalse(encoded.text.any { it.isSurrogate() })
        assertEquals(0, encoded.totalLen % 2)
    }

    @Test
    fun `ack parser decodes c5fd and chunk ack frames`() {
        val commitAck = AckParser.parse(byteArrayOf(0xC5.toByte(), 0xFD.toByte(), 0x04, 0x24))
        assertTrue(commitAck.isCommitAck)
        assertEquals("c5fd0424", commitAck.hex)
        assertEquals(0x04, commitAck.appId)
        assertEquals(0x24, commitAck.totalLen)

        val chunkAck = AckParser.parse(byteArrayOf(0xC5.toByte(), 0x00))
        assertFalse(chunkAck.isCommitAck)
        assertEquals("c500", chunkAck.hex)
    }
}

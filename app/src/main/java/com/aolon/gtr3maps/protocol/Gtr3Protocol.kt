package com.aolon.gtr3maps.protocol

import java.util.UUID

object Gtr3Protocol {
    val SERVICE_UUID: UUID = UUID.fromString("000055ff-0000-1000-8000-00805f9b34fb")
    val WRITE_CHAR_UUID: UUID = UUID.fromString("000033f1-0000-1000-8000-00805f9b34fb")
    val NOTIFY_CHAR_UUID: UUID = UUID.fromString("000033f2-0000-1000-8000-00805f9b34fb")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    const val CMD_PUSH_NOTIFY: Byte = 0xC5.toByte()
    const val SEQ_COMMIT: Byte = 0xFD.toByte()

    const val APP_ID_OTHERS_VIBRATE: Int = 0x04
    const val APP_ID_GOOGLE_MAPS_SILENT: Int = 0xA6

    const val MAX_CHARS: Int = 80
    const val FIRST_CHUNK_BYTES: Int = 16
    const val CONTINUATION_CHUNK_BYTES: Int = 18

    const val ARROW_STRAIGHT: Char = '↑'
    const val ARROW_RIGHT: Char = '→'
    const val ARROW_LEFT: Char = '←'
    const val ARROW_UTURN: Char = '↺'
    const val ARROW_ARRIVED: Char = '✓'
}

data class EncodedNotification(
    val text: String,
    val appId: Int,
    val totalLen: Int,
    val packets: List<ByteArray>
)

data class AckFrame(
    val hex: String,
    val isCommitAck: Boolean,
    val appId: Int?,
    val totalLen: Int?
)

object PacketEncoder {
    /**
     * Frames UTF-16BE notification payloads into 0xC5 BLE packets.
     * Chunk sizes (16 and 18 bytes) stay even so 2-byte BMP characters never split across packets.
     */
    fun encode(text: String, appId: Int): EncodedNotification {
        val bmpOnly = text.filter { !it.isSurrogate() }
        val truncated = bmpOnly.take(Gtr3Protocol.MAX_CHARS)
        val encodedBytes = truncated.toByteArray(Charsets.UTF_16BE)
        val totalLen = encodedBytes.size

        val packets = mutableListOf<ByteArray>()
        val firstLen = minOf(Gtr3Protocol.FIRST_CHUNK_BYTES, totalLen)
        val packet0 = ByteArray(4 + firstLen)
        packet0[0] = Gtr3Protocol.CMD_PUSH_NOTIFY
        packet0[1] = 0x00
        packet0[2] = appId.toByte()
        packet0[3] = totalLen.toByte()
        encodedBytes.copyInto(packet0, destinationOffset = 4, startIndex = 0, endIndex = firstLen)
        packets.add(packet0)

        var offset = firstLen
        var seq = 1
        while (offset < totalLen) {
            val chunkLen = minOf(Gtr3Protocol.CONTINUATION_CHUNK_BYTES, totalLen - offset)
            val contPacket = ByteArray(2 + chunkLen)
            contPacket[0] = Gtr3Protocol.CMD_PUSH_NOTIFY
            contPacket[1] = seq.toByte()
            encodedBytes.copyInto(
                destination = contPacket,
                destinationOffset = 2,
                startIndex = offset,
                endIndex = offset + chunkLen
            )
            packets.add(contPacket)
            offset += chunkLen
            seq++
        }

        packets.add(byteArrayOf(Gtr3Protocol.CMD_PUSH_NOTIFY, Gtr3Protocol.SEQ_COMMIT))
        return EncodedNotification(
            text = truncated,
            appId = appId,
            totalLen = totalLen,
            packets = packets
        )
    }
}

object AckParser {
    fun parse(bytes: ByteArray): AckFrame {
        val hex = bytes.joinToString("") { "%02x".format(it) }
        val isCommit = bytes.size >= 2 &&
            bytes[0] == Gtr3Protocol.CMD_PUSH_NOTIFY &&
            bytes[1] == Gtr3Protocol.SEQ_COMMIT
        val appId = if (isCommit && bytes.size >= 3) bytes[2].toInt() and 0xFF else null
        val totalLen = if (isCommit && bytes.size >= 4) bytes[3].toInt() and 0xFF else null
        return AckFrame(
            hex = hex,
            isCommitAck = isCommit,
            appId = appId,
            totalLen = totalLen
        )
    }
}

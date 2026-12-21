package com.yongho.posephotobooth

import com.yongho.posephotobooth.ble.BoothCommand
import com.yongho.posephotobooth.ble.Crc32
import com.yongho.posephotobooth.ble.PhotoFrame
import com.yongho.posephotobooth.ble.PhotoReceiver
import com.yongho.posephotobooth.ble.PhotoResultCode
import com.yongho.posephotobooth.ble.Protocol
import com.yongho.posephotobooth.ble.ResultPacket
import com.yongho.posephotobooth.model.BoothConfig
import com.yongho.posephotobooth.model.BoothState
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProtocolTest {

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test
    fun resultIsEightBytesInOrder() {
        val p = ResultPacket(seq = 200, missionId = 2, match = true, score = 75, gesture = 3, smile = 81, guide = 4, people = 2)
        val b = Protocol.encodeResult(p)
        assertContentEquals(bytes(200, 2, 1, 75, 3, 81, 4, 2), b)
        assertEquals(p, Protocol.decodeResult(b))
    }

    @Test
    fun resultClampsRanges() {
        val b = Protocol.encodeResult(ResultPacket(256, 0, false, 150, 0, -5, 5, 300))
        assertContentEquals(bytes(0, 0, 0, 100, 0, 0, 5, 255), b)
    }

    @Test
    fun decodeCommands() {
        assertEquals(BoothCommand.State(BoothState.REVIEW), Protocol.decodeCommand(bytes(0x01, 5)))
        assertEquals(BoothCommand.Mission(3), Protocol.decodeCommand(bytes(0x02, 3)))
        assertEquals(BoothCommand.Countdown(2), Protocol.decodeCommand(bytes(0x03, 2)))
        assertEquals(BoothCommand.Capture, Protocol.decodeCommand(bytes(0x04)))
        assertEquals(BoothCommand.SendPhoto(7), Protocol.decodeCommand(bytes(0x05, 7)))
        assertEquals(BoothCommand.PhotoResult(7, PhotoResultCode.CRC_ERROR), Protocol.decodeCommand(bytes(0x06, 7, 1)))
        assertEquals(BoothCommand.PrintDone(7), Protocol.decodeCommand(bytes(0x07, 7)))
        assertEquals(BoothCommand.Distance(300), Protocol.decodeCommand(bytes(0x08, 0x2C, 0x01)))
        assertEquals(BoothCommand.Reset, Protocol.decodeCommand(bytes(0x09)))
        assertEquals(
            BoothCommand.ConfigAck(BoothConfig(holdRule = false, guideOn = true, ledOn = false, missionMode = 2, windowN = 12, needK = 9)),
            Protocol.decodeCommand(bytes(0x0A, 0, 1, 0, 2, 12, 9)),
        )
        assertEquals(BoothCommand.PrintProgress(7, 45), Protocol.decodeCommand(bytes(0x0B, 7, 45)))
        // 100을 넘는 값은 100으로 본다.
        assertEquals(BoothCommand.PrintProgress(7, 100), Protocol.decodeCommand(bytes(0x0B, 7, 200)))
        // 리모컨 키: 확인, 숫자 4.
        assertEquals(BoothCommand.Key(Protocol.KEY_OK), Protocol.decodeCommand(bytes(0x0D, 3)))
        assertEquals(BoothCommand.Key(Protocol.KEY_DIGIT_0 + 4), Protocol.decodeCommand(bytes(0x0D, 0x14)))
    }

    @Test
    fun malformedCommandsAreUnknown() {
        assertIs<BoothCommand.Unknown>(Protocol.decodeCommand(bytes()))
        assertIs<BoothCommand.Unknown>(Protocol.decodeCommand(bytes(0x01)))
        assertIs<BoothCommand.Unknown>(Protocol.decodeCommand(bytes(0x01, 99)))
        assertIs<BoothCommand.Unknown>(Protocol.decodeCommand(bytes(0x0A, 1, 1)))
        assertIs<BoothCommand.Unknown>(Protocol.decodeCommand(bytes(0x0B, 7)))
        assertIs<BoothCommand.Unknown>(Protocol.decodeCommand(bytes(0x0D)))
        assertIs<BoothCommand.Unknown>(Protocol.decodeCommand(bytes(0x7F)))
    }

    @Test
    fun commandRoundTrip() {
        val all = listOf(
            BoothCommand.State(BoothState.DONE), BoothCommand.Mission(1), BoothCommand.Countdown(3), BoothCommand.Capture,
            BoothCommand.SendPhoto(9), BoothCommand.PhotoResult(9, PhotoResultCode.TIMEOUT), BoothCommand.PrintDone(9),
            BoothCommand.Distance(1234), BoothCommand.Reset, BoothCommand.ConfigAck(BoothConfig()),
            BoothCommand.PrintProgress(9, 60), BoothCommand.Key(Protocol.KEY_BACK),
        )
        all.forEach { assertEquals(it, Protocol.decodeCommand(Protocol.encodeCommand(it))) }
    }

    @Test
    fun configIsSixBytes() {
        val c = BoothConfig(holdRule = true, guideOn = false, ledOn = true, missionMode = 0, windowN = 10, needK = 8)
        val b = Protocol.encodeConfig(c)
        assertContentEquals(bytes(1, 0, 1, 0, 10, 8), b)
        assertEquals(c, Protocol.decodeConfig(b))
        assertNull(Protocol.decodeConfig(bytes(1, 2, 3)))
    }

    @Test
    fun crc32MatchesZlib() {
        // zlib.crc32(b"123456789") == 0xCBF43926
        assertEquals(0xCBF43926L, Crc32.of("123456789".encodeToByteArray()))
        assertEquals(0L, Crc32.of(ByteArray(0)))
    }

    @Test
    fun photoStartLayoutIsLittleEndian() {
        val b = Protocol.photoStart(jobId = 5, width = 384, height = 480, totalBytes = 23040, crc32 = 0xAABBCCDDL)
        assertEquals(14, b.size)
        assertContentEquals(
            bytes(0x01, 5, 0x80, 0x01, 0xE0, 0x01, 0x00, 0x5A, 0x00, 0x00, 0xDD, 0xCC, 0xBB, 0xAA),
            b,
        )
        val f = Protocol.decodePhotoFrame(b)
        assertEquals(PhotoFrame.Start(5, 384, 480, 23040, 0xAABBCCDDL), f)
    }

    @Test
    fun photoFramesSplitIntoChunks() {
        val data = ByteArray(23040) { (it * 31).toByte() }
        val frames = Protocol.photoFrames(jobId = 1, width = 384, height = 480, data = data, payloadSize = 240)
        // START + 96 DATA + END
        assertEquals(98, frames.size)
        assertEquals(Protocol.PHOTO_START, frames.first()[0].toInt())
        assertContentEquals(bytes(0x03, 1), frames.last())
        val second = frames[2]
        assertEquals(244, second.size)
        assertContentEquals(bytes(0x02, 1, 1, 0), second.copyOfRange(0, 4))

        // 마지막 조각이 덜 찬 경우
        val odd = Protocol.photoFrames(1, 384, 1, ByteArray(48), payloadSize = 20)
        assertEquals(listOf(14, 24, 24, 12, 2), odd.map { it.size })
    }

    @Test
    fun receiverAcceptsValidTransfer() {
        val data = ByteArray(23040) { (it xor 0x5A).toByte() }
        val r = PhotoReceiver()
        val results = Protocol.photoFrames(3, 384, 480, data, 160).map { r.feed(it) }
        assertEquals(PhotoResultCode.OK, results.last())
        assertTrue(results.dropLast(1).all { it == null })
        assertContentEquals(data, r.data())
        assertEquals(384, r.width)
        assertEquals(480, r.height)
    }

    @Test
    fun receiverDetectsCrcAndLengthErrors() {
        val data = ByteArray(1000) { it.toByte() }
        val frames = Protocol.photoFrames(1, 384, 2, data, 100).toMutableList()

        val corrupted = frames.map { it.copyOf() }.toMutableList()
        corrupted[3][10] = (corrupted[3][10] + 1).toByte()
        val r1 = PhotoReceiver()
        assertEquals(PhotoResultCode.CRC_ERROR, corrupted.map { r1.feed(it) }.last())

        val missing = frames.toMutableList().apply { removeAt(4) }
        val r2 = PhotoReceiver()
        assertEquals(PhotoResultCode.LENGTH_ERROR, missing.map { r2.feed(it) }.last())
    }
}

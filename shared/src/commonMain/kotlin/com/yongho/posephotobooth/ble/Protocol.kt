package com.yongho.posephotobooth.ble

import com.yongho.posephotobooth.model.BoothConfig
import com.yongho.posephotobooth.model.BoothState

/**
 * BLE 통신 규약 v0.3. 여러 바이트 숫자는 리틀 엔디언.
 * v0.2: PRINT_PROGRESS. v0.3: 인원별 미션(id 5~23), RESULT people = 참여자 수, CONFIG missionMode 0~255.
 * v0.4: CUT(8컷 촬영). CUT을 안 보내는 펌웨어면 패드는 예전처럼 한 장 모드로 동작한다.
 * v0.5: KEY(리모컨 키). 프레임·사진·필터 고르기와 완료를 리모컨으로도 한다.
 */
object Protocol {
    const val VERSION = "0.5"
    const val DEVICE_NAME = "POSEBOOTH-9"

    const val SERVICE_UUID = "7dcf431a-8d39-4953-81bd-9b8bf1b34a6e"
    const val RESULT_UUID = "1827062a-d803-4d55-8c01-555d4d99b20e"
    const val COMMAND_UUID = "56d3cdc8-21ea-48d0-8b16-47a857351308"
    const val PHOTO_UUID = "fcce1807-016a-4a7b-86e8-20953f0f6025"
    const val CONFIG_UUID = "ccfe66cd-b13e-4fd6-a00c-9a9464833159"

    const val RESULT_SIZE = 8
    const val CONFIG_SIZE = 6
    const val PHOTO_START_SIZE = 14
    const val PHOTO_DATA_HEADER = 4
    const val PHOTO_MAX_PAYLOAD = 240

    const val CMD_STATE = 0x01
    const val CMD_MISSION = 0x02
    const val CMD_COUNTDOWN = 0x03
    const val CMD_CAPTURE = 0x04
    const val CMD_SEND_PHOTO = 0x05
    const val CMD_PHOTO_RESULT = 0x06
    const val CMD_PRINT_DONE = 0x07
    const val CMD_DISTANCE = 0x08
    const val CMD_RESET = 0x09
    const val CMD_CONFIG_ACK = 0x0A

    /** v0.2. ESP32가 프린터로 넘긴 줄 수 비율(0~100). 이 명령을 모르는 v0.1 앱은 Unknown으로 무시한다. */
    const val CMD_PRINT_PROGRESS = 0x0B

    /** v0.4. 컷마다 MISSION보다 먼저 보낸다: [0x0C, 지금 컷(1부터), 전체 컷 수]. */
    const val CMD_CUT = 0x0C

    /** v0.5. 리모컨 키를 눌렀다: [0x0D, 키]. 화면마다 뜻이 다르고(BoothViewModel.onRemoteKey), 이 명령을 모르는 앱은 무시한다. */
    const val CMD_KEY = 0x0D

    const val KEY_PREV = 1
    const val KEY_NEXT = 2
    const val KEY_OK = 3
    const val KEY_BACK = 4

    /** 숫자 키 0~9는 KEY_DIGIT_0 + 숫자. */
    const val KEY_DIGIT_0 = 0x10

    const val PHOTO_START = 0x01
    const val PHOTO_DATA = 0x02
    const val PHOTO_END = 0x03

    // ---- RESULT ----

    fun encodeResult(p: ResultPacket): ByteArray = byteArrayOf(
        p.seq.toByte(),
        p.missionId.toByte(),
        (if (p.match) 1 else 0).toByte(),
        p.score.coerceIn(0, 100).toByte(),
        p.gesture.toByte(),
        p.smile.coerceIn(0, 100).toByte(),
        p.guide.toByte(),
        p.people.coerceIn(0, 255).toByte(),
    )

    fun decodeResult(bytes: ByteArray): ResultPacket? {
        if (bytes.size != RESULT_SIZE) return null
        return ResultPacket(
            seq = bytes.u8(0),
            missionId = bytes.u8(1),
            match = bytes.u8(2) != 0,
            score = bytes.u8(3),
            gesture = bytes.u8(4),
            smile = bytes.u8(5),
            guide = bytes.u8(6),
            people = bytes.u8(7),
        )
    }

    // ---- COMMAND ----

    fun decodeCommand(bytes: ByteArray): BoothCommand {
        if (bytes.isEmpty()) return BoothCommand.Unknown(bytes)
        val arg = { i: Int -> if (bytes.size > i) bytes.u8(i) else null }
        return when (bytes.u8(0)) {
            CMD_STATE -> arg(1)?.let { id -> BoothState.fromId(id)?.let { BoothCommand.State(it) } }
            CMD_MISSION -> arg(1)?.let { BoothCommand.Mission(it) }
            CMD_COUNTDOWN -> arg(1)?.let { BoothCommand.Countdown(it) }
            CMD_CAPTURE -> BoothCommand.Capture
            CMD_SEND_PHOTO -> arg(1)?.let { BoothCommand.SendPhoto(it) }
            CMD_PHOTO_RESULT -> if (bytes.size >= 3) {
                BoothCommand.PhotoResult(bytes.u8(1), PhotoResultCode.fromCode(bytes.u8(2)))
            } else {
                null
            }
            CMD_PRINT_DONE -> arg(1)?.let { BoothCommand.PrintDone(it) }
            CMD_DISTANCE -> if (bytes.size >= 3) BoothCommand.Distance(bytes.u16(1)) else null
            CMD_RESET -> BoothCommand.Reset
            CMD_CONFIG_ACK -> if (bytes.size >= 1 + CONFIG_SIZE) {
                decodeConfig(bytes.copyOfRange(1, 1 + CONFIG_SIZE))?.let { BoothCommand.ConfigAck(it) }
            } else {
                null
            }
            CMD_PRINT_PROGRESS -> if (bytes.size >= 3) {
                BoothCommand.PrintProgress(bytes.u8(1), bytes.u8(2).coerceAtMost(100))
            } else {
                null
            }
            CMD_CUT -> if (bytes.size >= 3 && bytes.u8(1) >= 1 && bytes.u8(2) >= bytes.u8(1)) {
                BoothCommand.Cut(bytes.u8(1), bytes.u8(2))
            } else {
                null
            }
            CMD_KEY -> arg(1)?.let { BoothCommand.Key(it) }
            else -> null
        } ?: BoothCommand.Unknown(bytes)
    }

    /** ESP32 쪽 동작을 흉내 내는 MockBoothLink와 테스트에서 쓴다. */
    fun encodeCommand(c: BoothCommand): ByteArray = when (c) {
        is BoothCommand.State -> byteArrayOf(CMD_STATE.toByte(), c.state.id.toByte())
        is BoothCommand.Mission -> byteArrayOf(CMD_MISSION.toByte(), c.missionId.toByte())
        is BoothCommand.Countdown -> byteArrayOf(CMD_COUNTDOWN.toByte(), c.n.toByte())
        BoothCommand.Capture -> byteArrayOf(CMD_CAPTURE.toByte())
        is BoothCommand.SendPhoto -> byteArrayOf(CMD_SEND_PHOTO.toByte(), c.jobId.toByte())
        is BoothCommand.PhotoResult -> byteArrayOf(CMD_PHOTO_RESULT.toByte(), c.jobId.toByte(), c.code.code.toByte())
        is BoothCommand.PrintDone -> byteArrayOf(CMD_PRINT_DONE.toByte(), c.jobId.toByte())
        is BoothCommand.Distance -> ByteArray(3).also {
            it[0] = CMD_DISTANCE.toByte()
            it.putU16(1, c.cm)
        }
        BoothCommand.Reset -> byteArrayOf(CMD_RESET.toByte())
        is BoothCommand.ConfigAck -> byteArrayOf(CMD_CONFIG_ACK.toByte()) + encodeConfig(c.config)
        is BoothCommand.PrintProgress ->
            byteArrayOf(CMD_PRINT_PROGRESS.toByte(), c.jobId.toByte(), c.percent.coerceIn(0, 100).toByte())
        is BoothCommand.Cut -> byteArrayOf(CMD_CUT.toByte(), c.index.toByte(), c.total.toByte())
        is BoothCommand.Key -> byteArrayOf(CMD_KEY.toByte(), c.code.toByte())
        is BoothCommand.Unknown -> c.bytes
    }

    // ---- CONFIG ----

    fun encodeConfig(c: BoothConfig): ByteArray = byteArrayOf(
        (if (c.holdRule) 1 else 0).toByte(),
        (if (c.guideOn) 1 else 0).toByte(),
        (if (c.ledOn) 1 else 0).toByte(),
        c.missionMode.coerceIn(0, 255).toByte(),
        c.windowN.coerceIn(1, 255).toByte(),
        c.needK.coerceIn(1, 255).toByte(),
    )

    fun decodeConfig(bytes: ByteArray): BoothConfig? {
        if (bytes.size != CONFIG_SIZE) return null
        return BoothConfig(
            holdRule = bytes.u8(0) != 0,
            guideOn = bytes.u8(1) != 0,
            ledOn = bytes.u8(2) != 0,
            missionMode = bytes.u8(3),
            windowN = bytes.u8(4),
            needK = bytes.u8(5),
        )
    }

    // ---- PHOTO ----

    fun photoStart(jobId: Int, width: Int, height: Int, totalBytes: Int, crc32: Long): ByteArray =
        ByteArray(PHOTO_START_SIZE).also {
            it[0] = PHOTO_START.toByte()
            it[1] = jobId.toByte()
            it.putU16(2, width)
            it.putU16(4, height)
            it.putU32(6, totalBytes.toLong())
            it.putU32(10, crc32)
        }

    fun photoData(jobId: Int, index: Int, payload: ByteArray): ByteArray =
        ByteArray(PHOTO_DATA_HEADER + payload.size).also {
            it[0] = PHOTO_DATA.toByte()
            it[1] = jobId.toByte()
            it.putU16(2, index)
            payload.copyInto(it, PHOTO_DATA_HEADER)
        }

    fun photoEnd(jobId: Int): ByteArray = byteArrayOf(PHOTO_END.toByte(), jobId.toByte())

    /**
     * 출력 이미지를 START, DATA…, END 프레임으로 나눈다.
     * @param payloadSize DATA 한 조각에 담을 이미지 바이트 수(헤더 4바이트 제외, 최대 240).
     */
    fun photoFrames(jobId: Int, width: Int, height: Int, data: ByteArray, payloadSize: Int): List<ByteArray> {
        require(payloadSize in 1..PHOTO_MAX_PAYLOAD) { "payloadSize=$payloadSize" }
        val frames = ArrayList<ByteArray>(data.size / payloadSize + 3)
        frames += photoStart(jobId, width, height, data.size, Crc32.of(data))
        var index = 0
        var offset = 0
        while (offset < data.size) {
            val end = minOf(offset + payloadSize, data.size)
            frames += photoData(jobId, index, data.copyOfRange(offset, end))
            index++
            offset = end
        }
        frames += photoEnd(jobId)
        return frames
    }

    fun decodePhotoFrame(bytes: ByteArray): PhotoFrame? {
        if (bytes.size < 2) return null
        val jobId = bytes.u8(1)
        return when (bytes.u8(0)) {
            PHOTO_START -> if (bytes.size == PHOTO_START_SIZE) {
                PhotoFrame.Start(jobId, bytes.u16(2), bytes.u16(4), bytes.u32(6).toInt(), bytes.u32(10))
            } else {
                null
            }
            PHOTO_DATA -> if (bytes.size >= PHOTO_DATA_HEADER) {
                PhotoFrame.Data(jobId, bytes.u16(2), bytes.copyOfRange(PHOTO_DATA_HEADER, bytes.size))
            } else {
                null
            }
            PHOTO_END -> PhotoFrame.End(jobId)
            else -> null
        }
    }
}

/** RESULT 8바이트. */
data class ResultPacket(
    val seq: Int,
    val missionId: Int,
    val match: Boolean,
    val score: Int,
    val gesture: Int,
    val smile: Int,
    val guide: Int,
    val people: Int,
)

enum class PhotoResultCode(val code: Int) {
    OK(0),
    CRC_ERROR(1),
    LENGTH_ERROR(2),
    TIMEOUT(3),
    UNKNOWN(255),
    ;

    companion object {
        fun fromCode(code: Int): PhotoResultCode = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

/** ESP32 → 패드 COMMAND 알림. */
sealed class BoothCommand {
    data class State(val state: BoothState) : BoothCommand()
    data class Mission(val missionId: Int) : BoothCommand()
    data class Countdown(val n: Int) : BoothCommand()
    data object Capture : BoothCommand()
    data class SendPhoto(val jobId: Int) : BoothCommand()
    data class PhotoResult(val jobId: Int, val code: PhotoResultCode) : BoothCommand()
    data class PrintDone(val jobId: Int) : BoothCommand()
    data class Distance(val cm: Int) : BoothCommand()
    data object Reset : BoothCommand()
    data class ConfigAck(val config: BoothConfig) : BoothCommand()
    data class PrintProgress(val jobId: Int, val percent: Int) : BoothCommand()

    /** 몇 번째 컷인지(1부터)와 한 판의 전체 컷 수. */
    data class Cut(val index: Int, val total: Int) : BoothCommand()

    /** 리모컨 키(Protocol.KEY_*). */
    data class Key(val code: Int) : BoothCommand()
    class Unknown(val bytes: ByteArray) : BoothCommand() {
        override fun toString(): String = "Unknown(${bytes.toHex()})"
    }
}

/** PHOTO 특성으로 오가는 프레임(ESP32 쪽 해석용, Mock과 테스트에서 쓴다). */
sealed class PhotoFrame {
    abstract val jobId: Int

    data class Start(override val jobId: Int, val width: Int, val height: Int, val totalBytes: Int, val crc32: Long) :
        PhotoFrame()

    class Data(override val jobId: Int, val index: Int, val payload: ByteArray) : PhotoFrame()
    data class End(override val jobId: Int) : PhotoFrame()
}

/** CRC-32 (IEEE 802.3, zlib과 같은 방식). */
object Crc32 {
    private val table = IntArray(256) { n ->
        var c = n
        repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }
        c
    }

    fun of(data: ByteArray): Long {
        var crc = -1
        for (b in data) crc = table[(crc xor b.toInt()) and 0xFF] xor (crc ushr 8)
        return (crc.inv().toLong()) and 0xFFFFFFFFL
    }
}

internal fun ByteArray.u8(i: Int): Int = this[i].toInt() and 0xFF
internal fun ByteArray.u16(i: Int): Int = u8(i) or (u8(i + 1) shl 8)
internal fun ByteArray.u32(i: Int): Long =
    (u8(i).toLong()) or (u8(i + 1).toLong() shl 8) or (u8(i + 2).toLong() shl 16) or (u8(i + 3).toLong() shl 24)

internal fun ByteArray.putU16(i: Int, v: Int) {
    this[i] = (v and 0xFF).toByte()
    this[i + 1] = ((v ushr 8) and 0xFF).toByte()
}

internal fun ByteArray.putU32(i: Int, v: Long) {
    for (k in 0 until 4) this[i + k] = ((v ushr (8 * k)) and 0xFF).toByte()
}

internal fun ByteArray.toHex(): String = joinToString(" ") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

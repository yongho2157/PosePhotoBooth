package com.yongho.posephotobooth.photo

import com.yongho.posephotobooth.ble.putU16
import com.yongho.posephotobooth.ble.putU32

/**
 * ARGB 배열을 32비트 BMP 파일 바이트로 만든다.
 * 공통 코드에서 픽셀 배열을 Compose ImageBitmap으로 바꿀 방법이 마땅치 않아,
 * BMP로 만든 뒤 decodeToImageBitmap()으로 푼다(Android, iOS 모두 BMP를 읽을 수 있다).
 */
object Bmp {
    private const val HEADER = 14 + 40

    fun encode(argb: IntArray, width: Int, height: Int): ByteArray {
        val imageSize = width * height * 4
        val out = ByteArray(HEADER + imageSize)
        out[0] = 'B'.code.toByte()
        out[1] = 'M'.code.toByte()
        out.putU32(2, (HEADER + imageSize).toLong())
        out.putU32(10, HEADER.toLong())
        out.putU32(14, 40)
        out.putU32(18, width.toLong())
        out.putU32(22, (-height).toLong() and 0xFFFFFFFFL) // 음수 높이 = 위에서 아래로
        out.putU16(26, 1)
        out.putU16(28, 32)
        out.putU32(34, imageSize.toLong())
        var o = HEADER
        for (p in argb) {
            out[o] = p.toByte()
            out[o + 1] = (p shr 8).toByte()
            out[o + 2] = (p shr 16).toByte()
            out[o + 3] = (p shr 24).toByte()
            o += 4
        }
        return out
    }
}

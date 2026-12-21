package com.yongho.posephotobooth

import com.yongho.posephotobooth.qr.QrCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class QrCodeTest {

    /** 행렬을 행 순서로 '1'/'0' 문자열로 이어 FNV-1a 64비트로 줄인다. 기댓값도 같은 방식으로 만들었다. */
    private fun QrCode.hash(): String {
        var h = 0xcbf29ce484222325uL
        for (y in 0 until size) {
            for (x in 0 until size) {
                h = h xor (if (this[x, y]) '1' else '0').code.toULong()
                h *= 0x100000001b3uL
            }
        }
        return h.toString(16).padStart(16, '0')
    }

    private data class Case(val text: String, val ecc: QrCode.Ecc, val mask: Int, val version: Int, val hash: String)

    // 기댓값은 segno 1.6.6으로 만들었다: segno.make(text, error=…, mask=…, micro=False, boost_error=False, mode='byte')
    // 단, segno는 끝 표시 뒤 비트 수가 이미 8의 배수여도 0을 8개 더 넣는다. 표준(ISO/IEC 18004 7.4.10)대로
    // 그때는 넣지 않게 segno.encoder.write_padding_bits만 바꿔서 만들었다. 둘 다 읽히는 같은 내용의 QR이다.
    private val cases = listOf(
        Case("https://example.com", QrCode.Ecc.LOW, 0, 2, "134308ed978c7f63"),
        Case("https://example.com", QrCode.Ecc.MEDIUM, 3, 2, "4b4688814fe77aa7"),
        Case(
            "https://yongho2157.github.io/PosePhotoBooth/d/?id=0123456789abcdef0123456789abcdef",
            QrCode.Ecc.MEDIUM, 5, 5, "164f6783cb0d4888",
        ),
        // 버전 정보 칸이 생기는 7
        Case("x".repeat(120), QrCode.Ecc.MEDIUM, 1, 7, "1c1abee30545ece0"),
        // 글자 수 칸이 16비트가 되는 10, 짧은 블록과 긴 블록이 섞임
        Case("posebooth-".repeat(20), QrCode.Ecc.MEDIUM, 6, 10, "2d2074a434c2d603"),
        // 용량을 꽉 채워 끝 표시가 없는 경우
        Case("Q".repeat(60), QrCode.Ecc.QUARTILE, 2, 5, "f313e7def2a5a44d"),
        Case("H".repeat(40), QrCode.Ecc.HIGH, 7, 5, "4d32685511ab9c09"),
    )

    @Test
    fun matchesReferenceEncoder() {
        for (c in cases) {
            val qr = QrCode.encode(c.text, c.ecc, c.mask)
            assertEquals(c.version, qr.version, "version for ${c.text.take(20)}")
            assertEquals(c.version * 4 + 17, qr.size)
            assertEquals(c.hash, qr.hash(), "modules for ${c.text.take(20)} ${c.ecc} mask ${c.mask}")
        }
    }

    @Test
    fun autoMaskPicksAValidMask() {
        val qr = QrCode.encode("https://example.com/d/?id=abc")
        assertTrue(qr.mask in 0..7)
        // 고른 마스크로 다시 만들면 같은 행렬이어야 한다.
        assertEquals(QrCode.encode("https://example.com/d/?id=abc", mask = qr.mask).hash(), qr.hash())
    }

    @Test
    fun outsideIsQuietZone() {
        val qr = QrCode.encode("hi")
        assertEquals(false, qr[-1, 0])
        assertEquals(false, qr[qr.size, qr.size])
        assertEquals(true, qr[0, 0]) // 찾기 패턴 모서리
    }

    @Test
    fun rejectsTooLongText() {
        assertFailsWith<IllegalArgumentException> { QrCode.encode("a".repeat(3000)) }
    }
}

package com.yongho.posephotobooth

import com.yongho.posephotobooth.model.DitherMode
import com.yongho.posephotobooth.model.EncodeOptions
import com.yongho.posephotobooth.model.RgbaImage
import com.yongho.posephotobooth.photo.Bmp
import com.yongho.posephotobooth.photo.PrintImageEncoder
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PrintImageEncoderTest {

    private val plain = EncodeOptions(brightness = 0f, contrast = 1f, gamma = 1f, mirror = false)
    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()

    private fun solid(w: Int, h: Int, argb: Int) = IntArray(w * h) { argb }

    private fun gray(level: Int) = (0xFF shl 24) or (level shl 16) or (level shl 8) or level

    @Test
    fun outputIsExactly23040Bytes() {
        for ((w, h) in listOf(384 to 480, 1280 to 960, 640 to 480, 480 to 640, 1000 to 1000, 200 to 100)) {
            DitherMode.entries.forEach { d ->
                val img = PrintImageEncoder.encode(solid(w, h, gray(128)), w, h, plain.copy(dither = d))
                assertEquals(384, img.width)
                assertEquals(480, img.height)
                assertEquals(48, img.bytesPerRow)
                assertEquals(23040, img.data.size, "input ${w}x$h $d")
            }
        }
    }

    @Test
    fun whiteIsAllZeroAndBlackIsAllOnes() {
        DitherMode.entries.forEach { d ->
            val w = PrintImageEncoder.encode(solid(640, 480, white), 640, 480, plain.copy(dither = d))
            assertTrue(w.data.all { it == 0.toByte() }, "white $d")
            val b = PrintImageEncoder.encode(solid(640, 480, black), 640, 480, plain.copy(dither = d))
            assertTrue(b.data.all { it == 0xFF.toByte() }, "black $d")
        }
    }

    @Test
    fun leftmostDotIsMostSignificantBit() {
        // 384×480 입력에서 첫 점만 검정
        val px = solid(384, 480, white).also { it[0] = black }
        val img = PrintImageEncoder.encode(px, 384, 480, plain.copy(dither = DitherMode.BAYER_8X8))
        assertEquals(0x80.toByte(), img.data[0])
        assertTrue(img.isBlack(0, 0))
        assertFalse(img.isBlack(1, 0))
    }

    @Test
    fun mirrorFlipsHorizontally() {
        val px = IntArray(384 * 480) { if (it % 384 < 192) black else white }
        val normal = PrintImageEncoder.encode(px, 384, 480, plain.copy(dither = DitherMode.BAYER_8X8))
        val mirrored = PrintImageEncoder.encode(px, 384, 480, plain.copy(dither = DitherMode.BAYER_8X8, mirror = true))
        assertEquals(0xFF.toByte(), normal.data[0])
        assertEquals(0x00.toByte(), normal.data[47])
        assertEquals(0x00.toByte(), mirrored.data[0])
        assertEquals(0xFF.toByte(), mirrored.data[47])
    }

    @Test
    fun midGrayIsAboutHalfBlack() {
        DitherMode.entries.forEach { d ->
            val img = PrintImageEncoder.encode(solid(640, 480, gray(128)), 640, 480, plain.copy(dither = d))
            val blackDots = img.data.sumOf { it.toInt().and(0xFF).countOneBits() }
            val ratio = blackDots / (384.0 * 480)
            assertTrue(ratio in 0.45..0.55, "$d ratio=$ratio")
        }
    }

    @Test
    fun brightnessReducesBlackDots() {
        val px = solid(640, 480, gray(100))
        fun count(o: EncodeOptions) =
            PrintImageEncoder.encode(px, 640, 480, o).data.sumOf { it.toInt().and(0xFF).countOneBits() }
        assertTrue(count(plain.copy(brightness = 0.2f)) < count(plain))
        assertTrue(count(plain.copy(gamma = 1.5f)) < count(plain))
    }

    @Test
    fun framingCropKeeps4by5() {
        // 가로로 긴 영상은 좌우를 자른다: 640×480 → 384×480
        val c1 = PrintImageEncoder.framingCrop(640, 480, 384, 480)
        assertEquals(128, c1.x)
        assertEquals(384, c1.w)
        assertEquals(480, c1.h)
        // 세로로 긴 영상은 위아래를 자르되 위쪽을 더 남긴다(위 1 : 아래 2): 480×800 → 480×600, 위 66 · 아래 134
        val c2 = PrintImageEncoder.framingCrop(480, 800, 384, 480)
        assertEquals(0, c2.x)
        assertEquals(66, c2.y)
        assertEquals(600, c2.h)
    }

    @Test
    fun cropDropsSidesOfWideImage() {
        // 640×480에서 가운데 384폭만 검정 → 잘라 낸 결과는 전부 검정
        val px = IntArray(640 * 480) { if (it % 640 in 128 until 512) black else white }
        val img = PrintImageEncoder.encode(px, 640, 480, plain)
        assertTrue(img.data.all { it == 0xFF.toByte() })
    }

    @Test
    fun lumaWeights() {
        assertEquals(0.299 * 255, PrintImageEncoder.luma(0xFFFF0000.toInt()), 1e-9)
        assertEquals(0.587 * 255, PrintImageEncoder.luma(0xFF00FF00.toInt()), 1e-9)
        assertEquals(0.114 * 255, PrintImageEncoder.luma(0xFF0000FF.toInt()), 1e-9)
    }

    @Test
    fun previewMatchesBits() {
        val img = PrintImageEncoder.encode(solid(384, 480, black), 384, 480, plain)
        val argb = img.toArgb()
        assertEquals(384 * 480, argb.size)
        assertTrue(argb.all { it == black })
    }

    @Test
    fun scaledDownKeepsAspect() {
        val img = RgbaImage(1280, 960, IntArray(1280 * 960) { it })
        val small = img.scaledDown(640)
        assertEquals(640, small.width)
        assertEquals(480, small.height)
        assertEquals(img.pixels[0], small.pixels[0])
        // 작은 영상의 (1, 1)은 원본의 (2, 2)
        assertEquals(img.pixels[2 * 1280 + 2], small.pixels[1 * 640 + 1])
        assertTrue(img.scaledDown(2000) === img)
    }

    @Test
    fun bmpHeader() {
        val bmp = Bmp.encode(intArrayOf(0xFF112233.toInt(), white), 2, 1)
        assertEquals(54 + 8, bmp.size)
        assertContentEquals(byteArrayOf('B'.code.toByte(), 'M'.code.toByte()), bmp.copyOfRange(0, 2))
        // 첫 점 BGRA
        assertContentEquals(byteArrayOf(0x33, 0x22, 0x11, 0xFF.toByte()), bmp.copyOfRange(54, 58))
    }
}

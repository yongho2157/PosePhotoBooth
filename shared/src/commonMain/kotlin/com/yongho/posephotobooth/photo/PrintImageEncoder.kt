package com.yongho.posephotobooth.photo

import com.yongho.posephotobooth.model.DitherMode
import com.yongho.posephotobooth.model.EncodeOptions
import com.yongho.posephotobooth.model.RgbaImage
import kotlin.math.pow

/**
 * 감열 프린터용 1비트 이미지.
 * 한 줄 width/8 바이트, 왼쪽 점이 최상위 비트, 1 = 검은 점(인쇄). ESC/POS `GS v 0` 래스터와 같은 순서다.
 */
class PrintImage(val width: Int, val height: Int, val data: ByteArray) {
    val bytesPerRow: Int get() = width / 8

    fun isBlack(x: Int, y: Int): Boolean {
        val b = data[y * bytesPerRow + x / 8].toInt()
        return (b shr (7 - x % 8)) and 1 == 1
    }

    /** 화면 미리보기용 ARGB 배열(검정/흰색). */
    fun toArgb(): IntArray = IntArray(width * height) { i ->
        if (isBlack(i % width, i / width)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    }
}

object PrintImageEncoder {
    const val PRINT_WIDTH = 384
    const val PRINT_HEIGHT = 480

    /**
     * 1. 4:5 비율로 가운데 자르기 → 2. 384×480으로 줄이기 → 3. 흑백(Y = 0.299R + 0.587G + 0.114B)
     * → 4. 밝기·대비·감마 → 5. 디더링 → 6. 패킹.
     * 좌우 반전(options.mirror)은 자르기 전에 적용한다.
     */
    fun encode(
        rgba: IntArray,
        width: Int,
        height: Int,
        options: EncodeOptions = EncodeOptions(),
        outWidth: Int = PRINT_WIDTH,
        outHeight: Int = PRINT_HEIGHT,
    ): PrintImage {
        require(rgba.size == width * height) { "rgba.size=${rgba.size}, expected ${width * height}" }
        require(outWidth % 8 == 0) { "outWidth must be a multiple of 8" }
        val crop = centerCrop(width, height, outWidth, outHeight)
        val gray = resizeToGray(rgba, width, crop, outWidth, outHeight, options.mirror)
        adjust(gray, options)
        val bits = when (options.dither) {
            DitherMode.FLOYD_STEINBERG -> floydSteinberg(gray, outWidth, outHeight)
            DitherMode.BAYER_8X8 -> bayer8(gray, outWidth, outHeight)
        }
        return PrintImage(outWidth, outHeight, pack(bits, outWidth, outHeight))
    }

    fun encode(image: RgbaImage, options: EncodeOptions = EncodeOptions()): PrintImage =
        encode(image.pixels, image.width, image.height, options)

    /** 자를 영역(원본 좌표). */
    internal data class Crop(val x: Int, val y: Int, val w: Int, val h: Int)

    internal fun centerCrop(width: Int, height: Int, outWidth: Int, outHeight: Int): Crop {
        // width/height 가 outWidth/outHeight 보다 넓으면 좌우를, 아니면 위아래를 자른다.
        return if (width.toLong() * outHeight > height.toLong() * outWidth) {
            val w = (height.toLong() * outWidth / outHeight).toInt()
            Crop((width - w) / 2, 0, w, height)
        } else {
            val h = (width.toLong() * outHeight / outWidth).toInt()
            Crop(0, (height - h) / 2, width, h)
        }
    }

    /** 영역 평균으로 줄이면서 밝기(0~255 실수)로 바꾼다. 확대가 필요하면 가장 가까운 점을 쓴다. */
    private fun resizeToGray(
        rgba: IntArray,
        srcWidth: Int,
        crop: Crop,
        outWidth: Int,
        outHeight: Int,
        mirror: Boolean,
    ): FloatArray {
        val out = FloatArray(outWidth * outHeight)
        val sx = crop.w.toDouble() / outWidth
        val sy = crop.h.toDouble() / outHeight
        for (oy in 0 until outHeight) {
            val y0 = crop.y + (oy * sy).toInt()
            val y1 = maxOf(y0 + 1, crop.y + ((oy + 1) * sy).toInt())
            for (ox in 0 until outWidth) {
                val tx = if (mirror) outWidth - 1 - ox else ox
                val x0 = crop.x + (tx * sx).toInt()
                val x1 = maxOf(x0 + 1, crop.x + ((tx + 1) * sx).toInt())
                var sum = 0.0
                var n = 0
                for (y in y0 until y1) {
                    val row = y * srcWidth
                    for (x in x0 until x1) {
                        sum += luma(rgba[row + x])
                        n++
                    }
                }
                out[oy * outWidth + ox] = (sum / n).toFloat()
            }
        }
        return out
    }

    internal fun luma(argb: Int): Double {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return 0.299 * r + 0.587 * g + 0.114 * b
    }

    /** 대비(0.5 중심) → 밝기 → 감마 순서로 보정하고 0~255로 자른다. */
    private fun adjust(gray: FloatArray, o: EncodeOptions) {
        if (o.brightness == 0f && o.contrast == 1f && o.gamma == 1f) return
        val invGamma = 1.0 / o.gamma.coerceAtLeast(0.05f)
        for (i in gray.indices) {
            var v = gray[i] / 255.0
            v = (v - 0.5) * o.contrast + 0.5 + o.brightness
            v = v.coerceIn(0.0, 1.0).pow(invGamma)
            gray[i] = (v * 255.0).toFloat()
        }
    }

    /** Floyd–Steinberg 오차 확산. 결과는 true = 검은 점. */
    internal fun floydSteinberg(gray: FloatArray, w: Int, h: Int): BooleanArray {
        val buf = gray.copyOf()
        val out = BooleanArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val i = y * w + x
                val old = buf[i]
                val black = old < 128f
                out[i] = black
                val err = old - if (black) 0f else 255f
                if (x + 1 < w) buf[i + 1] += err * 7f / 16f
                if (y + 1 < h) {
                    if (x > 0) buf[i + w - 1] += err * 3f / 16f
                    buf[i + w] += err * 5f / 16f
                    if (x + 1 < w) buf[i + w + 1] += err * 1f / 16f
                }
            }
        }
        return out
    }

    private val BAYER_8 = intArrayOf(
        0, 32, 8, 40, 2, 34, 10, 42,
        48, 16, 56, 24, 50, 18, 58, 26,
        12, 44, 4, 36, 14, 46, 6, 38,
        60, 28, 52, 20, 62, 30, 54, 22,
        3, 35, 11, 43, 1, 33, 9, 41,
        51, 19, 59, 27, 49, 17, 57, 25,
        15, 47, 7, 39, 13, 45, 5, 37,
        63, 31, 55, 23, 61, 29, 53, 21,
    )

    /** Bayer 8×8 순서 디더링. 결과는 true = 검은 점. */
    internal fun bayer8(gray: FloatArray, w: Int, h: Int): BooleanArray {
        val out = BooleanArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val threshold = (BAYER_8[(y and 7) * 8 + (x and 7)] + 0.5f) * 255f / 64f
                out[y * w + x] = gray[y * w + x] < threshold
            }
        }
        return out
    }

    /** 한 줄 w/8 바이트, 왼쪽 점이 최상위 비트, 1 = 검은 점. */
    internal fun pack(bits: BooleanArray, w: Int, h: Int): ByteArray {
        val rowBytes = w / 8
        val out = ByteArray(rowBytes * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                if (bits[y * w + x]) {
                    val idx = y * rowBytes + x / 8
                    out[idx] = (out[idx].toInt() or (0x80 ushr (x % 8))).toByte()
                }
            }
        }
        return out
    }
}

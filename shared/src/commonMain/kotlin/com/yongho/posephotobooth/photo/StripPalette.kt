package com.yongho.posephotobooth.photo

import com.yongho.posephotobooth.model.PhotoFilter
import com.yongho.posephotobooth.model.RgbaImage

/**
 * 컬러 네컷의 바탕색과 로고색(ARGB). 사진 배경색을 따라간다.
 * 바탕은 배경색을 채도는 두고 밝힌 색(세 채널에 같은 값을 더한다), 로고는 배경색을 조금 어둡게 한 색이다.
 * 배경이 밝으면(흰 벽) 바탕은 거의 흰색이 되고 로고는 어두운 회색까지 내려간다.
 */
data class StripPalette(val frame: Int, val ink: Int) {
    /** 사진에 입힌 필터를 바탕·로고색에도 입힌다. */
    fun filtered(filter: PhotoFilter): StripPalette = StripPalette(filter.apply(frame), filter.apply(ink))

    companion object {
        /** 사진이 없을 때(화면의 빈 스트립). */
        val DEFAULT = StripPalette(frame = 0xFFF6F3EC.toInt(), ink = 0xFF141414.toInt())

        /** 배경을 재는 칸: 위쪽 15%의 왼쪽·오른쪽 20%(보통 머리 위 양옆이 비어 있다). */
        private const val TOP_PART = 0.15
        private const val SIDE_PART = 0.2
        private const val STRIDE = 4

        /** 가장 밝은 채널과 255 사이를 이만큼 메운다. 짙은 보라(4E3664) → 연보라(A38BB9). */
        private const val LIFT = 0.55
        private const val INK_SHADE = 0.88

        /** 로고 밝기(Y)의 상한. 밝은 배경에서도 로고가 읽히게 한다. */
        private const val INK_MAX_LUMA = 60.0

        fun from(photos: List<RgbaImage>): StripPalette {
            var r = 0L
            var g = 0L
            var b = 0L
            var n = 0L
            for (img in photos) {
                val rows = maxOf(1, (img.height * TOP_PART).toInt())
                val side = maxOf(1, (img.width * SIDE_PART).toInt())
                for (y in 0 until rows step STRIDE) {
                    for (x in 0 until img.width step STRIDE) {
                        if (x >= side && x < img.width - side) continue
                        val p = img.pixels[y * img.width + x]
                        r += (p shr 16) and 0xFF
                        g += (p shr 8) and 0xFF
                        b += p and 0xFF
                        n++
                    }
                }
            }
            if (n == 0L) return DEFAULT
            return fromBackdrop(r.toDouble() / n, g.toDouble() / n, b.toDouble() / n)
        }

        internal fun fromBackdrop(r: Double, g: Double, b: Double): StripPalette {
            val lift = (255 - maxOf(r, g, b)) * LIFT
            val luma = 0.299 * r + 0.587 * g + 0.114 * b
            val shade = if (luma <= 0.0) INK_SHADE else minOf(INK_SHADE, INK_MAX_LUMA / luma)
            return StripPalette(frame = argb(r + lift, g + lift, b + lift), ink = argb(r * shade, g * shade, b * shade))
        }

        private fun argb(r: Double, g: Double, b: Double): Int {
            fun c(v: Double) = v.toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (c(r) shl 16) or (c(g) shl 8) or c(b)
        }
    }
}

package com.yongho.posephotobooth.model

/**
 * 컬러 네컷에 입히는 필터(사진 고른 뒤 고른다). 흑백 인쇄에는 쓰지 않는다.
 * matrix는 3행 4열: r' = m0·r + m1·g + m2·b + m3 (g', b'도 같은 꼴, 끝 값은 0~255에 더하는 값).
 * 화면(ColorFilter)과 QR 이미지(ColorStripImage)가 같은 값을 쓴다.
 */
enum class PhotoFilter(val label: String, val matrix: FloatArray) {
    ORIGINAL("원본", floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f)),
    BRIGHT("화사하게", floatArrayOf(1.06f, 0f, 0f, 14f, 0f, 1.06f, 0f, 14f, 0f, 0f, 1.06f, 14f)),
    WARM("따뜻하게", floatArrayOf(1.08f, 0f, 0f, 8f, 0f, 1.01f, 0f, 3f, 0f, 0f, 0.9f, 0f)),
    COOL("시원하게", floatArrayOf(0.92f, 0f, 0f, 0f, 0f, 1.0f, 0f, 2f, 0f, 0f, 1.08f, 8f)),
    MONO(
        "흑백",
        floatArrayOf(0.299f, 0.587f, 0.114f, 0f, 0.299f, 0.587f, 0.114f, 0f, 0.299f, 0.587f, 0.114f, 0f),
    ),
    ;

    /** ARGB 한 점에 필터를 입힌다(투명도는 그대로). */
    fun apply(argb: Int): Int {
        if (this == ORIGINAL) return argb
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        fun row(i: Int) = (matrix[i] * r + matrix[i + 1] * g + matrix[i + 2] * b + matrix[i + 3]).toInt().coerceIn(0, 255)
        return (argb and (0xFF shl 24)) or (row(0) shl 16) or (row(4) shl 8) or row(8)
    }
}

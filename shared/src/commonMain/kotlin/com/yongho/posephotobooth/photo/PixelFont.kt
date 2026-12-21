package com.yongho.posephotobooth.photo

/**
 * 스트립 위 로고·날짜를 1비트 이미지에 찍는 5×7 점 글꼴. 플랫폼 글꼴 없이 공유 코드에서 그리려고 쓴다.
 * 필요한 글자만 있다(POSE BOOTH, 숫자, 점, 줄표). 없는 글자는 빈칸으로 찍는다.
 */
internal object PixelFont {
    const val GLYPH_WIDTH = 5
    const val GLYPH_HEIGHT = 7

    private val GLYPHS: Map<Char, IntArray> = mapOf(
        'P' to rows("11110", "10001", "10001", "11110", "10000", "10000", "10000"),
        'O' to rows("01110", "10001", "10001", "10001", "10001", "10001", "01110"),
        'S' to rows("01111", "10000", "10000", "01110", "00001", "00001", "11110"),
        'E' to rows("11111", "10000", "10000", "11110", "10000", "10000", "11111"),
        'B' to rows("11110", "10001", "10001", "11110", "10001", "10001", "11110"),
        'T' to rows("11111", "00100", "00100", "00100", "00100", "00100", "00100"),
        'H' to rows("10001", "10001", "10001", "11111", "10001", "10001", "10001"),
        '0' to rows("01110", "10001", "10011", "10101", "11001", "10001", "01110"),
        '1' to rows("00100", "01100", "00100", "00100", "00100", "00100", "01110"),
        '2' to rows("01110", "10001", "00001", "00010", "00100", "01000", "11111"),
        '3' to rows("11110", "00001", "00001", "01110", "00001", "00001", "11110"),
        '4' to rows("00010", "00110", "01010", "10010", "11111", "00010", "00010"),
        '5' to rows("11111", "10000", "11110", "00001", "00001", "10001", "01110"),
        '6' to rows("00110", "01000", "10000", "11110", "10001", "10001", "01110"),
        '7' to rows("11111", "00001", "00010", "00100", "01000", "01000", "01000"),
        '8' to rows("01110", "10001", "10001", "01110", "10001", "10001", "01110"),
        '9' to rows("01110", "10001", "10001", "01111", "00001", "00010", "01100"),
        '.' to rows("00000", "00000", "00000", "00000", "00000", "01100", "01100"),
        '-' to rows("00000", "00000", "00000", "01110", "00000", "00000", "00000"),
    )

    private fun rows(vararg r: String) = IntArray(r.size) { r[it].toInt(2) }

    /** 글자 사이 한 칸(scale 배)을 포함한 너비. bold면 글자마다 한 칸 넓다. */
    fun width(text: String, scale: Int, bold: Boolean = false): Int =
        if (text.isEmpty()) 0 else text.length * (glyphWidth(bold) + 1) * scale - scale

    private fun glyphWidth(bold: Boolean) = if (bold) GLYPH_WIDTH + 1 else GLYPH_WIDTH

    /** bits(true = 검은 점, 가로 w)에 text를 가운데 맞춰 찍는다. */
    fun drawCentered(bits: BooleanArray, w: Int, text: String, centerX: Int, top: Int, scale: Int) =
        draw(bits, w, text, left = centerX - width(text, scale) / 2, top = top, scale = scale)

    /**
     * 속이 빈(외곽선) 글자를 찍는다. 글자 획의 가장자리 stroke px만 남긴다.
     * 획 굵기가 scale(bold면 세로획은 2배)이라 stroke는 scale / 3 정도가 알맞다.
     */
    fun drawOutlined(bits: BooleanArray, w: Int, text: String, left: Int, top: Int, scale: Int, stroke: Int, bold: Boolean = false) {
        val tw = width(text, scale, bold)
        val th = GLYPH_HEIGHT * scale
        if (tw <= 0) return
        val mask = BooleanArray(tw * th)
        draw(mask, tw, text, left = 0, top = 0, scale = scale, bold = bold)
        fun inside(x: Int, y: Int): Boolean {
            for (dy in -stroke..stroke) {
                for (dx in -stroke..stroke) {
                    val nx = x + dx
                    val ny = y + dy
                    if (nx !in 0 until tw || ny !in 0 until th || !mask[ny * tw + nx]) return false
                }
            }
            return true
        }
        val h = bits.size / w
        for (y in 0 until th) {
            for (x in 0 until tw) {
                if (!mask[y * tw + x] || inside(x, y)) continue
                val px = left + x
                val py = top + y
                if (px in 0 until w && py in 0 until h) bits[py * w + px] = true
            }
        }
    }

    /**
     * bits에 text를 왼쪽(left) 기준으로 찍는다.
     * bold면 글자를 한 칸 오른쪽으로 겹쳐 찍어 세로획을 두 칸으로 굵힌다(넓고 굵은 로고 글꼴처럼 보인다).
     */
    fun draw(bits: BooleanArray, w: Int, text: String, left: Int, top: Int, scale: Int, bold: Boolean = false) {
        var x = left
        val h = bits.size / w
        val gw = glyphWidth(bold)
        for (ch in text) {
            val glyph = GLYPHS[ch.uppercaseChar()]
            if (glyph != null) {
                for (gy in 0 until GLYPH_HEIGHT) {
                    val row = if (bold) (glyph[gy] shl 1) or glyph[gy] else glyph[gy]
                    for (gx in 0 until gw) {
                        if ((row ushr (gw - 1 - gx)) and 1 == 0) continue
                        for (dy in 0 until scale) {
                            for (dx in 0 until scale) {
                                val px = x + gx * scale + dx
                                val py = top + gy * scale + dy
                                if (px in 0 until w && py in 0 until h) bits[py * w + px] = true
                            }
                        }
                    }
                }
            }
            x += (gw + 1) * scale
        }
    }
}

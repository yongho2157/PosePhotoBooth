package com.yongho.posephotobooth.photo

import com.yongho.posephotobooth.model.PhotoFilter
import com.yongho.posephotobooth.model.RgbaImage
import com.yongho.posephotobooth.model.StripFrame

/**
 * QR로 받는 컬러 네컷 한 장. 프레임의 배치(FrameLayout, 보통은 인쇄 스트립과 같다)를 scale배 크기로 그린다.
 * 프레임(FrameStyle)에 따라 바탕·컷 모서리·테두리·장식이 바뀐다. "컬러드"는 바탕과 로고 색이 사진 배경색을 따라간다(StripPalette).
 * 순서: 바탕 → 바탕 그림(backdrop) → 컷 테두리 → 사진 → 장식 → 위 왼쪽 로고와 날짜(외곽선) → PNG 프레임(overlay).
 */
object ColorStripImage {
    /** 스트립은 384×1216의 3배(1152×3648). 컷 하나가 1008×822라 촬영 사진(긴 변 1280)을 거의 그대로 담는다. 와이드 판은 2880×1920. */
    const val SCALE = 3

    /**
     * @param mirror true면 화면·인쇄처럼 사진을 좌우 반전한다.
     * @param filter 사진에 입히는 필터.
     * @param overlay PNG 프레임(투명한 곳으로 사진이 보인다). 스트립 크기로 늘려 맨 위에 덮는다. frame이 OVERLAY일 때만 쓴다.
     */
    fun compose(
        photos: List<RgbaImage>,
        caption: String,
        mirror: Boolean,
        frame: StripFrame = StripFrame.COLORED,
        overlay: RgbaImage? = null,
        filter: PhotoFilter = PhotoFilter.ORIGINAL,
        scale: Int = SCALE,
    ): RgbaImage {
        require(photos.size == StripLayout.CUTS) { "need ${StripLayout.CUTS} photos, got ${photos.size}" }
        val cover = overlay.takeIf { frame == StripFrame.OVERLAY }
        val style = FrameStyle.of(frame, hasOverlay = cover != null)
        val layout = style.layout
        val w = layout.width * scale
        val h = layout.height * scale
        // 사진 배경색을 따라가는 바탕은 사진과 같은 필터를 입힌다(흑백이면 바탕도 회색).
        val palette = if (style.background == null) StripPalette.from(photos).filtered(filter) else null
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val c = palette?.frame ?: style.backgroundAt(y.toFloat() / (h - 1))
            out.fill(c, y * w, (y + 1) * w)
        }
        for (d in style.backdrop) drawDecor(out, w, d, scale.toDouble())
        val radius = style.cornerRadius * scale.toDouble()
        val border = style.border * scale.toDouble()
        photos.forEachIndexed { i, img ->
            val cw = layout.cuts[i].width * scale
            val ch = layout.cuts[i].height * scale
            val left = layout.cuts[i].left * scale
            val top = layout.cuts[i].top * scale
            if (border > 0) {
                val r = radius + border
                fill(out, w, left - border, top - border, left + cw + border, top + ch + border, style.borderColor) { x, y ->
                    inRoundRect(x, y, left - border, top - border, cw + 2 * border, ch + 2 * border, r)
                }
            }
            val cut = resize(img, PrintImageEncoder.framingCrop(img.width, img.height, cw, ch), cw, ch, mirror)
            if (filter != PhotoFilter.ORIGINAL) for (k in cut.indices) cut[k] = filter.apply(cut[k])
            for (y in 0 until ch) {
                for (x in 0 until cw) {
                    val o = (top + y) * w + left + x
                    // 둥근 모서리 칸만 덮인 정도를 재서 섞는다.
                    val cov = if (radius > 0) coverage(x.toDouble(), y.toDouble()) { px, py -> inRoundRect(px, py, 0.0, 0.0, cw.toDouble(), ch.toDouble(), radius) } else 1.0
                    out[o] = if (cov >= 1.0) cut[y * cw + x] else blend(out[o], cut[y * cw + x], cov)
                }
            }
        }
        for (d in style.decor) drawDecor(out, w, d, scale.toDouble())
        if (style.logo) {
            val text = BooleanArray(w * h)
            PrintImageEncoder.drawHeader(text, w, caption, scale, layout)
            val ink = palette?.ink ?: style.ink ?: StripPalette.DEFAULT.ink
            for (i in text.indices) if (text[i]) out[i] = ink
        }
        if (cover != null) drawOverlay(out, w, h, cover)
        return RgbaImage(w, h, out)
    }

    /** overlay를 w×h로 늘리거나 줄여(영역 평균) 투명도대로 덮는다. */
    private fun drawOverlay(out: IntArray, w: Int, h: Int, overlay: RgbaImage) {
        val sx = overlay.width.toDouble() / w
        val sy = overlay.height.toDouble() / h
        for (oy in 0 until h) {
            val y0 = minOf(overlay.height - 1, (oy * sy).toInt())
            val y1 = minOf(overlay.height, maxOf(y0 + 1, ((oy + 1) * sy).toInt()))
            for (ox in 0 until w) {
                val x0 = minOf(overlay.width - 1, (ox * sx).toInt())
                val x1 = minOf(overlay.width, maxOf(x0 + 1, ((ox + 1) * sx).toInt()))
                // 투명한 점의 색이 섞이지 않게 투명도를 곱해서 평균한다.
                var a = 0L
                var r = 0L
                var g = 0L
                var b = 0L
                for (y in y0 until y1) {
                    for (x in x0 until x1) {
                        val p = overlay.pixels[y * overlay.width + x]
                        val pa = (p ushr 24).toLong()
                        a += pa
                        r += ((p shr 16) and 0xFF) * pa
                        g += ((p shr 8) and 0xFF) * pa
                        b += (p and 0xFF) * pa
                    }
                }
                if (a == 0L) continue
                val n = (y1 - y0) * (x1 - x0)
                val color = (0xFF shl 24) or ((r / a).toInt() shl 16) or ((g / a).toInt() shl 8) or (b / a).toInt()
                val i = oy * w + ox
                out[i] = blend(out[i], color, a / (255.0 * n))
            }
        }
    }

    private fun drawDecor(out: IntArray, w: Int, d: Decor, s: Double) {
        when (d) {
            is Decor.Dot -> {
                val cx = d.cx * s
                val cy = d.cy * s
                val r = d.r * s
                fill(out, w, cx - r, cy - r, cx + r, cy + r, d.color) { x, y -> (x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r }
            }
            is Decor.Shape -> {
                val pts = d.points().map { (x, y) -> x * s to y * s }
                fill(out, w, pts.minOf { it.first }, pts.minOf { it.second }, pts.maxOf { it.first }, pts.maxOf { it.second }, d.color) { x, y ->
                    inPolygon(x, y, pts)
                }
            }
        }
    }

    /** (x0,y0)~(x1,y1) 칸에서 inside인 곳을 color로 칠한다. 가장자리는 2×2로 나눠 재서 부드럽게 섞는다. */
    private inline fun fill(
        out: IntArray,
        w: Int,
        x0: Double,
        y0: Double,
        x1: Double,
        y1: Double,
        color: Int,
        crossinline inside: (Double, Double) -> Boolean,
    ) {
        val h = out.size / w
        for (y in maxOf(0, y0.toInt() - 1)..minOf(h - 1, y1.toInt() + 1)) {
            for (x in maxOf(0, x0.toInt() - 1)..minOf(w - 1, x1.toInt() + 1)) {
                val cov = coverage(x.toDouble(), y.toDouble()) { px, py -> inside(px, py) }
                if (cov > 0) out[y * w + x] = blend(out[y * w + x], color, cov)
            }
        }
    }

    /** 점 (x,y) 한 칸 중 inside인 비율(네 곳을 잰다). */
    private inline fun coverage(x: Double, y: Double, inside: (Double, Double) -> Boolean): Double {
        var n = 0
        if (inside(x + 0.25, y + 0.25)) n++
        if (inside(x + 0.75, y + 0.25)) n++
        if (inside(x + 0.25, y + 0.75)) n++
        if (inside(x + 0.75, y + 0.75)) n++
        return n / 4.0
    }

    private fun inRoundRect(x: Double, y: Double, left: Double, top: Double, width: Double, height: Double, r: Double): Boolean {
        if (x < left || y < top || x > left + width || y > top + height) return false
        val dx = maxOf(left + r - x, x - (left + width - r), 0.0)
        val dy = maxOf(top + r - y, y - (top + height - r), 0.0)
        return dx * dx + dy * dy <= r * r
    }

    private fun inPolygon(x: Double, y: Double, pts: List<Pair<Double, Double>>): Boolean {
        var inside = false
        var j = pts.size - 1
        for (i in pts.indices) {
            val (xi, yi) = pts[i]
            val (xj, yj) = pts[j]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside
            j = i
        }
        return inside
    }

    private fun blend(under: Int, over: Int, a: Double): Int {
        fun ch(c: Int, s: Int) = (c shr s) and 0xFF
        fun mix(s: Int) = (ch(under, s) + (ch(over, s) - ch(under, s)) * a).toInt()
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    /** 영역 평균으로 줄인다. 확대가 필요하면 가장 가까운 점을 쓴다. */
    private fun resize(img: RgbaImage, crop: PrintImageEncoder.Crop, outWidth: Int, outHeight: Int, mirror: Boolean): IntArray {
        val out = IntArray(outWidth * outHeight)
        val sx = crop.w.toDouble() / outWidth
        val sy = crop.h.toDouble() / outHeight
        for (oy in 0 until outHeight) {
            val y0 = crop.y + (oy * sy).toInt()
            val y1 = maxOf(y0 + 1, crop.y + ((oy + 1) * sy).toInt())
            for (ox in 0 until outWidth) {
                val tx = if (mirror) outWidth - 1 - ox else ox
                val x0 = crop.x + (tx * sx).toInt()
                val x1 = maxOf(x0 + 1, crop.x + ((tx + 1) * sx).toInt())
                var r = 0
                var g = 0
                var b = 0
                var n = 0
                for (y in y0 until y1) {
                    val row = y * img.width
                    for (x in x0 until x1) {
                        val p = img.pixels[row + x]
                        r += (p shr 16) and 0xFF
                        g += (p shr 8) and 0xFF
                        b += p and 0xFF
                        n++
                    }
                }
                out[oy * outWidth + ox] = (0xFF shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
            }
        }
        return out
    }
}

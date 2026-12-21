package com.yongho.posephotobooth

import com.yongho.posephotobooth.booth.ShotSelection
import com.yongho.posephotobooth.ble.BoothCommand
import com.yongho.posephotobooth.ble.Protocol
import com.yongho.posephotobooth.model.AppSettings
import com.yongho.posephotobooth.model.PhotoFilter
import com.yongho.posephotobooth.model.RgbaImage
import com.yongho.posephotobooth.model.StripFrame
import com.yongho.posephotobooth.photo.Decor
import com.yongho.posephotobooth.photo.FrameStyle
import com.yongho.posephotobooth.platform.SettingsStore
import com.yongho.posephotobooth.photo.ColorStripImage
import com.yongho.posephotobooth.photo.PrintImage
import com.yongho.posephotobooth.photo.PrintImageEncoder
import com.yongho.posephotobooth.photo.StripLayout
import com.yongho.posephotobooth.photo.StripPalette
import com.yongho.posephotobooth.photo.boothDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** 8컷 중 4장 고르기, 네컷 스트립 출력 이미지, CUT 명령. */
class StripTest {

    // ---- 고르기 ----

    @Test
    fun touchFourInOrder() {
        var s = ShotSelection(8)
        listOf(7, 0, 4, 3).forEach { s = s.toggle(it) }
        // 누른 순서가 스트립 위에서 아래 순서다.
        assertEquals(listOf(7, 0, 4, 3), s.picked)
        assertTrue(s.complete)
        // 다 고른 뒤에는 새로 고르지 않는다.
        assertEquals(s, s.toggle(5))
    }

    @Test
    fun touchAgainRemovesAndClearResets() {
        var s = ShotSelection(8).toggle(1).toggle(2).toggle(3).toggle(4)
        s = s.toggle(2)
        assertEquals(listOf(1, 3, 4), s.picked)
        assertFalse(s.complete)
        s = s.toggle(6)
        assertEquals(listOf(1, 3, 4, 6), s.picked)
        assertEquals(emptyList(), s.clear().picked)
    }

    @Test
    fun outOfRangeAndFewShots() {
        val s = ShotSelection(3)
        assertEquals(s, s.toggle(-1))
        assertEquals(s, s.toggle(3))
        // 사진이 4장보다 적으면 있는 만큼만 고른다.
        assertEquals(3, s.need)
        assertTrue(s.toggle(0).toggle(1).toggle(2).complete)
    }

    // ---- 스트립 ----

    private fun solid(gray: Int, w: Int = 640, h: Int = 480) =
        RgbaImage(w, h, IntArray(w * h) { (0xFF shl 24) or (gray shl 16) or (gray shl 8) or gray })

    private fun PrintImage.blackIn(x0: Int, y0: Int, x1: Int, y1: Int): Int {
        var n = 0
        for (y in y0 until y1) for (x in x0 until x1) if (isBlack(x, y)) n++
        return n
    }

    @Test
    fun stripLayout() {
        val strip = PrintImageEncoder.encodeStrip(List(4) { solid(0) }, "2026.11.30")
        assertEquals(StripLayout.WIDTH, strip.width)
        assertEquals(StripLayout.HEIGHT, strip.height)
        assertEquals(384 / 8 * 1216, strip.data.size)

        // 검은 사진 네 장은 컷 칸이 모두 검정이다.
        for (i in 0 until 4) {
            val top = StripLayout.cutTop(i)
            val area = StripLayout.CUT_WIDTH * StripLayout.CUT_HEIGHT
            val left = StripLayout.MARGIN_X
            assertEquals(area, strip.blackIn(left, top, left + StripLayout.CUT_WIDTH, top + StripLayout.CUT_HEIGHT), "cut $i")
        }
        // 컷 사이 틈, 양옆과 아래 여백은 흰색이다(테두리 없음).
        val gapTop = StripLayout.cutTop(0) + StripLayout.CUT_HEIGHT
        assertEquals(0, strip.blackIn(0, gapTop, 384, gapTop + StripLayout.GAP))
        assertEquals(0, strip.blackIn(0, StripLayout.TOP, StripLayout.MARGIN_X, StripLayout.HEIGHT))
        assertEquals(0, strip.blackIn(384 - StripLayout.MARGIN_X, 0, 384, StripLayout.HEIGHT))
        assertEquals(0, strip.blackIn(0, StripLayout.cutTop(4) - StripLayout.GAP, 384, StripLayout.HEIGHT))
        // 위 왼쪽에 로고(속이 찬 글자)와 날짜(외곽선)가 찍힌다.
        val logo = strip.blackIn(0, StripLayout.LOGO_TOP, 384, StripLayout.CAPTION_TOP)
        val date = strip.blackIn(0, StripLayout.CAPTION_TOP, 384, StripLayout.TOP)
        assertTrue(logo > 300, "logo $logo")
        assertTrue(date > 100, "date $date")
        // 로고는 왼쪽 정렬이라 오른쪽 절반은 비어 있다.
        assertEquals(0, strip.blackIn(240, 0, 384, StripLayout.TOP))
        // 스트립이 위아래로 꽉 찬다: 마지막 컷 아래 여백이 양옆 여백과 비슷하다.
        assertTrue(StripLayout.HEIGHT - (StripLayout.cutTop(3) + StripLayout.CUT_HEIGHT) in 20..32)
    }

    @Test
    fun outlinedCaptionIsHollow() {
        // 외곽선 글자는 같은 글자를 속이 차게 찍은 것보다 점이 적다.
        val strip = PrintImageEncoder.encodeStrip(List(4) { solid(255) }, "8888.88.88")
        val date = strip.blackIn(0, StripLayout.CAPTION_TOP, 384, StripLayout.TOP)
        val filled = strip.blackIn(0, StripLayout.LOGO_TOP, 384, StripLayout.CAPTION_TOP)
        assertTrue(date in 1 until filled, "date $date, logo $filled")
    }

    @Test
    fun whitePhotosStayCleanAroundTheirEdges() {
        // 흰 사진이면 컷 칸에도 점이 없다(사진마다 따로 디더링하므로 여백으로 번지지 않는다).
        val strip = PrintImageEncoder.encodeStrip(List(4) { solid(255) }, "")
        assertEquals(0, strip.blackIn(0, StripLayout.TOP, 384, StripLayout.HEIGHT))
    }

    @Test
    fun colorStripIsOneImageWithFourCuts() {
        val colors = listOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt(), 0xFF808080.toInt())
        val photos = colors.map { c -> RgbaImage(640, 480, IntArray(640 * 480) { c }) }
        val s = ColorStripImage.SCALE
        val strip = ColorStripImage.compose(photos, "2026.11.30", mirror = true)
        assertEquals(StripLayout.WIDTH * s, strip.width)
        assertEquals(StripLayout.HEIGHT * s, strip.height)
        fun at(x: Int, y: Int) = strip.pixels[y * strip.width + x]
        // 컷마다 고른 순서대로 색이 들어간다.
        colors.forEachIndexed { i, c ->
            val cx = (StripLayout.MARGIN_X + StripLayout.CUT_WIDTH / 2) * s
            val cy = (StripLayout.cutTop(i) + StripLayout.CUT_HEIGHT / 2) * s
            assertEquals(c, at(cx, cy), "cut $i")
        }
        // 여백은 사진 배경색을 따라간 바탕색, 위 칸에는 로고색으로 로고와 날짜가 찍힌다.
        val palette = StripPalette.from(photos)
        assertEquals(palette.frame, at(4, 600 * s))
        assertEquals(palette.frame, at(strip.width / 2, strip.height - 4))
        val header = (0 until StripLayout.TOP * s).sumOf { y -> (0 until strip.width).count { x -> at(x, y) == palette.ink } }
        assertTrue(header > 300 * s * s, "header ink $header")
    }

    @Test
    fun meadowFrameKeepsHillBehindPhotos() {
        val red = 0xFFFF0000.toInt()
        val photos = List(4) { RgbaImage(640, 480, IntArray(640 * 480) { red }) }
        val s = ColorStripImage.SCALE
        val strip = ColorStripImage.compose(photos, "2026.12.19", mirror = false, frame = StripFrame.MEADOW)
        fun at(x: Int, y: Int) = strip.pixels[y * strip.width + x]
        val style = FrameStyle.of(StripFrame.MEADOW)
        val grass = style.backdrop.first().color
        // 위쪽 여백은 흰 바탕, 아래쪽 여백은 언덕이다.
        assertEquals(FrameStyle.WHITE, at(4 * s, 200 * s))
        assertEquals(grass, at(4 * s, 700 * s))
        assertEquals(grass, at(strip.width - 2 * s, 1000 * s))
        // 언덕은 컷 아래에 깔려 사진을 가리지 않는다.
        for (i in 0 until StripLayout.CUTS) {
            assertEquals(red, at(strip.width / 2, (StripLayout.cutTop(i) + StripLayout.CUT_HEIGHT / 2) * s))
        }
        // 컷 테두리는 짙은 색이다.
        assertEquals(style.borderColor, at(strip.width / 2, (StripLayout.cutTop(2) - 1) * s))
    }

    @Test
    fun christmasFrameHasSnowBandAndLights() {
        val red = 0xFFFF0000.toInt()
        val photos = List(4) { RgbaImage(640, 480, IntArray(640 * 480) { red }) }
        val s = ColorStripImage.SCALE
        val strip = ColorStripImage.compose(photos, "2026.12.19", mirror = false, frame = StripFrame.CHRISTMAS)
        fun at(x: Int, y: Int) = strip.pixels[y * strip.width + x]
        val style = FrameStyle.of(StripFrame.CHRISTMAS)
        for (i in 0 until StripLayout.CUTS) {
            assertEquals(red, at(strip.width / 2, (StripLayout.cutTop(i) + StripLayout.CUT_HEIGHT / 2) * s))
        }
        // 옆 여백은 초록 그러데이션, 맨 아래는 빈틈없는 눈 더미, 맨 위 첫 전구는 금색이다.
        val y = 700 * s
        assertEquals(style.backgroundAt(y.toFloat() / (strip.height - 1)), at(3 * s, y))
        for (x in 0 until StripLayout.WIDTH) assertEquals(FrameStyle.WHITE, at(x * s, 1214 * s), "snow at $x")
        assertEquals(style.decor.filterIsInstance<Decor.Dot>().first().color, at(12 * s, 9 * s))
    }

    @Test
    fun wideFramesUseTheirOwnSheetAndCuts() {
        val colors = listOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt(), 0xFFFFFF00.toInt())
        val photos = colors.map { c -> RgbaImage(640, 480, IntArray(640 * 480) { c }) }
        val s = ColorStripImage.SCALE
        for (frame in listOf(StripFrame.WIDE_BIG, StripFrame.WIDE_GRID)) {
            val style = FrameStyle.of(frame)
            val layout = style.layout
            val strip = ColorStripImage.compose(photos, "2026.12.19", mirror = false, frame = frame)
            assertEquals(960 * s, strip.width)
            assertEquals(640 * s, strip.height)
            fun at(x: Int, y: Int) = strip.pixels[y * strip.width + x]
            // 사진은 고른 순서대로 제 칸에 들어가고, 칸끼리 겹치거나 판 밖으로 나가지 않는다.
            layout.cuts.forEachIndexed { i, c ->
                assertEquals(colors[i], at((c.left + c.width / 2) * s, (c.top + c.height / 2) * s), "$frame cut $i")
                assertTrue(c.left >= 0 && c.top >= 0 && c.left + c.width <= layout.width && c.top + c.height <= layout.height)
                layout.cuts.drop(i + 1).forEach { o ->
                    assertTrue(c.left + c.width <= o.left || o.left + o.width <= c.left || c.top + c.height <= o.top || o.top + o.height <= c.top)
                }
            }
            assertEquals(style.background, at(2 * s, 2 * s))
            // 로고는 판 안, 사진 밖에 찍힌다.
            val ink = style.ink!!
            val logo = (layout.logoTop * s until (layout.logoTop + 21) * s).sumOf { y ->
                (layout.logoLeft * s until (layout.logoLeft + 207) * s).count { x -> at(x, y) == ink }
            }
            assertTrue(logo > 300 * s * s, "$frame logo ink $logo")
        }
    }

    @Test
    fun cloudFrameHasRoundedBorderedCutsAndDecor() {
        val red = 0xFFFF0000.toInt()
        val photos = List(4) { RgbaImage(640, 480, IntArray(640 * 480) { red }) }
        val s = ColorStripImage.SCALE
        val strip = ColorStripImage.compose(photos, "2026.12.19", mirror = false, frame = StripFrame.CLOUD)
        fun at(x: Int, y: Int) = strip.pixels[y * strip.width + x]
        val style = FrameStyle.of(StripFrame.CLOUD)
        val left = StripLayout.MARGIN_X * s
        val top = StripLayout.cutTop(1) * s
        // 컷 가운데는 사진, 모서리 끝은 둥글게 잘려 흰 테두리가 보이고, 테두리 바깥은 바탕(분홍 그러데이션)이다.
        assertEquals(red, at(left + StripLayout.CUT_WIDTH * s / 2, top + StripLayout.CUT_HEIGHT * s / 2))
        assertEquals(FrameStyle.WHITE, at(left, top))
        assertEquals(FrameStyle.WHITE, at(left + 10 * s, top - 2 * s))
        val y = 600 * s
        assertEquals(style.backgroundAt(y.toFloat() / (strip.height - 1)), at(2 * s, y))
        // 맨 아래 구름 띠는 흰색이고 마지막 컷 아래쪽을 조금 덮는다.
        assertEquals(FrameStyle.WHITE, at(84 * s, 1212 * s))
        assertEquals(FrameStyle.WHITE, at(84 * s, (StripLayout.cutTop(3) + StripLayout.CUT_HEIGHT - 3) * s))
        // 로고는 프레임 로고색으로 찍힌다.
        val ink = style.ink!!
        val header = (0 until StripLayout.TOP * s).sumOf { yy -> (0 until 240 * s).count { x -> at(x, yy) == ink } }
        assertTrue(header > 300 * s * s, "header ink $header")
    }

    @Test
    fun pngFrameCoversPhotosWhereOpaque() {
        val red = 0xFFFF0000.toInt()
        val blue = 0xFF0000FF.toInt()
        val photos = List(4) { RgbaImage(640, 480, IntArray(640 * 480) { red }) }
        // 스트립과 같은 비율의 작은 프레임: 컷 자리는 투명, 나머지는 파랑.
        val ow = StripLayout.WIDTH
        val oh = StripLayout.HEIGHT
        val overlay = RgbaImage(ow, oh, IntArray(ow * oh) { i ->
            val x = i % ow
            val y = i / ow
            val hole = x in StripLayout.MARGIN_X until StripLayout.MARGIN_X + StripLayout.CUT_WIDTH &&
                (0 until 4).any { y in StripLayout.cutTop(it) until StripLayout.cutTop(it) + StripLayout.CUT_HEIGHT }
            if (hole) 0x00FFFFFF else blue
        })
        val s = ColorStripImage.SCALE
        val strip = ColorStripImage.compose(photos, "2026.12.19", mirror = false, frame = StripFrame.OVERLAY, overlay = overlay)
        fun at(x: Int, y: Int) = strip.pixels[y * strip.width + x]
        // 투명한 컷 자리로는 사진이, 나머지는 프레임 그림이 보이고 로고는 찍지 않는다.
        assertEquals(red, at(strip.width / 2, (StripLayout.cutTop(2) + 100) * s))
        assertEquals(blue, at(4, 600 * s))
        assertEquals(strip.width * StripLayout.TOP * s, (0 until StripLayout.TOP * s).sumOf { y -> (0 until strip.width).count { x -> at(x, y) == blue } })
        // 파일이 없으면 컬러드로 그린다. 다른 프레임에서는 overlay를 쓰지 않는다.
        val colored = ColorStripImage.compose(photos, "2026.12.19", mirror = false)
        assertTrue(colored.pixels.contentEquals(ColorStripImage.compose(photos, "2026.12.19", mirror = false, frame = StripFrame.OVERLAY).pixels))
        assertTrue(colored.pixels.contentEquals(ColorStripImage.compose(photos, "2026.12.19", mirror = false, overlay = overlay).pixels))
    }

    @Test
    fun filterIsAppliedToPhotosAndFollowingFrame() {
        assertEquals(0xFF123456.toInt(), PhotoFilter.ORIGINAL.apply(0xFF123456.toInt()))
        // 흑백: 세 채널이 같은 밝기가 되고 투명도는 그대로.
        assertEquals(0x804C4C4C.toInt(), PhotoFilter.MONO.apply(0x80FF0000.toInt()))
        assertEquals(0xFFFFFFFF.toInt(), PhotoFilter.BRIGHT.apply(0xFFFAFAFA.toInt()))
        val red = 0xFFFF0000.toInt()
        val photos = List(4) { RgbaImage(640, 480, IntArray(640 * 480) { red }) }
        val s = ColorStripImage.SCALE
        val strip = ColorStripImage.compose(photos, "2026.12.19", mirror = false, filter = PhotoFilter.MONO)
        fun at(x: Int, y: Int) = strip.pixels[y * strip.width + x]
        fun gray(c: Int) = ((c shr 16) and 0xFF) == ((c shr 8) and 0xFF) && ((c shr 8) and 0xFF) == (c and 0xFF)
        assertEquals(PhotoFilter.MONO.apply(red), at(strip.width / 2, (StripLayout.cutTop(0) + 100) * s))
        // 사진 배경색을 따라가는 바탕(컬러드)도 흑백이 된다.
        assertTrue(gray(at(4, 600 * s)))
    }

    @Test
    fun frameSettingIsSaved() {
        val saved = SettingsStore.toProperties(AppSettings(frame = StripFrame.CLOUD)).toMap()
        assertEquals(StripFrame.CLOUD, SettingsStore.fromProperties(saved).frame)
        assertEquals(StripFrame.COLORED, SettingsStore.fromProperties(mapOf("frame" to "NOPE")).frame)
    }

    @Test
    fun paletteFollowsBackdrop() {
        // 짙은 보라 배경 → 연보라 바탕과 배경보다 조금 어두운 보라 로고.
        val purple = StripPalette.from(List(4) { RgbaImage(64, 48, IntArray(64 * 48) { 0xFF4E3664.toInt() }) })
        assertEquals(0xFFA38BB9.toInt(), purple.frame)
        assertEquals(0xFF442F58.toInt(), purple.ink)
        // 흰 벽 → 거의 흰 바탕과 읽히는 어두운 로고.
        val white = StripPalette.from(listOf(solid(250)))
        fun luma(c: Int) = 0.299 * ((c shr 16) and 0xFF) + 0.587 * ((c shr 8) and 0xFF) + 0.114 * (c and 0xFF)
        assertTrue(luma(white.frame) > 250)
        assertTrue(luma(white.ink) <= 60)
        // 배경은 위쪽 양옆만 본다: 가운데(사람)나 아래쪽 색은 바탕색에 들지 않는다.
        val person = RgbaImage(100, 100, IntArray(100 * 100) { i ->
            val x = i % 100
            val y = i / 100
            if (y < 15 && (x < 20 || x >= 80)) 0xFF4E3664.toInt() else 0xFFFF0000.toInt()
        })
        assertEquals(purple, StripPalette.from(listOf(person)))
        assertEquals(StripPalette.DEFAULT, StripPalette.from(emptyList()))
    }

    @Test
    fun boothDateIsKoreaTime() {
        assertEquals("2026.11.30", boothDate(1795964400000))
        assertEquals("2026.11.29", boothDate(1795964399000))
        assertEquals("2024.02.29", boothDate(1709132400000))
        assertEquals("1970.01.01", boothDate(-32400000))
    }

    // ---- 통신 ----

    @Test
    fun cutCommand() {
        assertEquals(BoothCommand.Cut(3, 8), Protocol.decodeCommand(byteArrayOf(0x0C, 3, 8)))
        assertEquals(BoothCommand.Cut(3, 8), Protocol.decodeCommand(Protocol.encodeCommand(BoothCommand.Cut(3, 8))))
        assertIs<BoothCommand.Unknown>(Protocol.decodeCommand(byteArrayOf(0x0C, 3)))
        assertIs<BoothCommand.Unknown>(Protocol.decodeCommand(byteArrayOf(0x0C, 0, 8)), "cut starts at 1")
        assertIs<BoothCommand.Unknown>(Protocol.decodeCommand(byteArrayOf(0x0C, 9, 8)), "cut cannot exceed total")
    }
}

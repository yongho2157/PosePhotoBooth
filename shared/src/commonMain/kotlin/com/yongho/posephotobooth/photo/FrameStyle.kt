package com.yongho.posephotobooth.photo

import com.yongho.posephotobooth.model.StripFrame
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** 프레임 위에 얹는 장식 하나. 좌표·크기는 스트립 기준(StripLayout, 384×1216)이고 색은 ARGB다. */
sealed interface Decor {
    val color: Int

    /** 원(구름 덩이, 반짝이 점). */
    data class Dot(val cx: Float, val cy: Float, val r: Float, override val color: Int) : Decor

    /** 꼭짓점을 이어 칠하는 장식(별, 하트, 풀잎). */
    sealed interface Shape : Decor {
        fun points(): List<Pair<Float, Float>>
    }

    /** 끝이 다섯 개인 별. r은 바깥 꼭짓점까지, 안쪽 꼭짓점은 r × INNER. */
    data class Star(val cx: Float, val cy: Float, val r: Float, override val color: Int, val rotation: Float = 0f) : Shape {
        /** 꼭짓점 열 개(바깥·안쪽 번갈아, 첫 꼭짓점이 위). */
        override fun points(): List<Pair<Float, Float>> = List(10) { i ->
            val radius = if (i % 2 == 0) r else r * INNER
            val a = -PI / 2 + i * PI / 5 + rotation * PI / 180
            (cx + radius * cos(a)).toFloat() to (cy + radius * sin(a)).toFloat()
        }

        companion object {
            const val INNER = 0.48f
        }
    }

    /** 하트. (cx, cy)가 가운데, r이 폭의 절반이다. */
    data class Heart(val cx: Float, val cy: Float, val r: Float, override val color: Int, val rotation: Float = 0f) : Shape {
        override fun points(): List<Pair<Float, Float>> {
            val k = r / 16
            val rot = rotation * PI / 180
            return List(STEPS) { i ->
                val t = 2 * PI * i / STEPS
                val s = sin(t)
                val x = k * 16 * s * s * s
                // 곡선이 위 12, 아래 -17까지라 가운데로 2.5 올린다.
                val y = -k * (13 * cos(t) - 5 * cos(2 * t) - 2 * cos(3 * t) - cos(4 * t) + 2.5)
                (cx + x * cos(rot) - y * sin(rot)).toFloat() to (cy + x * sin(rot) + y * cos(rot)).toFloat()
            }
        }

        companion object {
            const val STEPS = 32
        }
    }

    /** 꼭짓점을 직접 준 다각형(나무의 세모 층). */
    data class Poly(val pts: List<Pair<Float, Float>>, override val color: Int) : Shape {
        override fun points(): List<Pair<Float, Float>> = pts
    }

    /** 풀잎·꼭지 같은 짧은 막대. (cx, cy)가 아래 끝 가운데고 rotation만큼 기울어 위로 뻗는다. */
    data class Blade(
        val cx: Float,
        val cy: Float,
        val length: Float,
        val width: Float,
        override val color: Int,
        val rotation: Float = 0f,
    ) : Shape {
        override fun points(): List<Pair<Float, Float>> {
            val rot = rotation * PI / 180
            val h = width / 2
            return listOf(-h to 0f, h to 0f, h to -length, -h to -length).map { (x, y) ->
                (cx + x * cos(rot) - y * sin(rot)).toFloat() to (cy + x * sin(rot) + y * cos(rot)).toFloat()
            }
        }
    }
}

/**
 * 컬러 네컷 한 장의 크기와 사진·로고 자리(px, 인쇄 스트립과 같은 단위). 프레임마다 다를 수 있다.
 * 흑백 인쇄는 늘 StripLayout(STRIP과 같은 배치)이다.
 */
data class FrameLayout(
    val width: Int,
    val height: Int,
    /** 고른 순서대로 사진이 들어가는 칸. */
    val cuts: List<Cut>,
    val logoLeft: Int,
    val logoTop: Int,
    val captionLeft: Int,
    val captionTop: Int,
) {
    data class Cut(val left: Int, val top: Int, val width: Int, val height: Int)

    init {
        require(cuts.size == StripLayout.CUTS) { "need ${StripLayout.CUTS} cuts, got ${cuts.size}" }
    }

    companion object {
        /** 세로 스트립(384×1216): 같은 크기 네 컷을 위에서 아래로. */
        val STRIP = FrameLayout(
            width = StripLayout.WIDTH,
            height = StripLayout.HEIGHT,
            cuts = List(StripLayout.CUTS) { Cut(StripLayout.MARGIN_X, StripLayout.cutTop(it), StripLayout.CUT_WIDTH, StripLayout.CUT_HEIGHT) },
            logoLeft = StripLayout.MARGIN_X,
            logoTop = StripLayout.LOGO_TOP,
            captionLeft = StripLayout.MARGIN_X,
            captionTop = StripLayout.CAPTION_TOP,
        )

        /**
         * PNG 프레임(frame.png)용 세로 스트립. 이미 만들어 둔 PNG의 뚫린 자리와 맞아야 해서
         * 컷 사이를 넓히기 전의 배치(컷 336×274, 사이 6px)를 그대로 둔다(docs/custom-frame.md).
         */
        val PNG_STRIP = STRIP.copy(cuts = List(StripLayout.CUTS) { Cut(StripLayout.MARGIN_X, 75 + it * 280, StripLayout.CUT_WIDTH, 274) })

        /** 가로 4×6 판(960×640): 왼쪽에 큰 컷 하나(4:3), 오른쪽에 작은 컷 셋. 로고는 큰 컷 아래. */
        val WIDE_BIG = FrameLayout(
            width = 960,
            height = 640,
            cuts = listOf(Cut(24, 24, 636, 477)) + List(3) { Cut(680, 24 + it * 204, 256, 184) },
            logoLeft = 24,
            logoTop = 535,
            captionLeft = 24,
            captionTop = 563,
        )

        /** 가로 4×6 판(960×640): 3:2 컷을 2×2로. 로고와 날짜는 아래 한 줄. */
        val WIDE_GRID = FrameLayout(
            width = 960,
            height = 640,
            cuts = List(4) { Cut(60 + (it % 2) * 432, 20 + (it / 2) * 296, 408, 272) },
            logoLeft = 60,
            logoTop = 600,
            captionLeft = 291,
            captionTop = 600,
        )
    }
}

/**
 * 프레임 하나의 생김새. 화면(StateOverlay의 ColorStrip)과 QR 이미지(ColorStripImage)가 같은 값을 그린다.
 * background가 null이면 사진 배경색을 따라간다(StripPalette).
 */
data class FrameStyle(
    /** 바탕 위쪽 색. backgroundBottom이 있으면 아래로 갈수록 그 색이 된다. */
    val background: Int?,
    val backgroundBottom: Int? = null,
    /** 로고색. background가 null이면 StripPalette의 로고색을 쓴다. */
    val ink: Int? = null,
    /** 컷 모서리 둥글기(px). */
    val cornerRadius: Int = 0,
    /** 컷 바깥 테두리 두께(px)와 색. */
    val border: Int = 0,
    val borderColor: Int = WHITE,
    /** 바탕 바로 위, 컷 아래에 목록 순서대로 그린다(언덕처럼 사진을 가리면 안 되는 큰 그림). */
    val backdrop: List<Decor> = emptyList(),
    /** 컷과 로고 위에, 목록 순서대로 그린다(로고는 맨 위). */
    val decor: List<Decor> = emptyList(),
    /** 위 왼쪽 로고·날짜를 찍는다. PNG 프레임은 그림에 다 들어 있어 찍지 않는다. */
    val logo: Boolean = true,
    /** 판 크기와 사진 자리. 장식 좌표도 이 판 기준이다. */
    val layout: FrameLayout = FrameLayout.STRIP,
) {
    /** 세로 위치(0~1)의 바탕색. background가 null이면 쓰지 않는다. */
    fun backgroundAt(t: Float): Int {
        val top = background ?: return 0
        val bottom = backgroundBottom ?: return top
        fun ch(c: Int, s: Int) = (c shr s) and 0xFF
        fun lerp(s: Int) = (ch(top, s) + (ch(bottom, s) - ch(top, s)) * t.coerceIn(0f, 1f)).toInt()
        return (0xFF shl 24) or (lerp(16) shl 16) or (lerp(8) shl 8) or lerp(0)
    }

    companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
        private const val PINK = 0xFFF7A8C4.toInt()
        private const val YELLOW = 0xFFFFDE73.toInt()
        private const val SKY = 0xFF9FCBF4.toInt()
        private const val LILAC = 0xFFC7B2F2.toInt()

        /** hasOverlay: PNG 프레임 파일을 읽었는가. 못 읽었으면 PNG 프레임도 컬러드로 그린다. */
        fun of(frame: StripFrame, hasOverlay: Boolean = false): FrameStyle = when (frame) {
            StripFrame.COLORED -> COLORED
            StripFrame.CLOUD -> CLOUD
            StripFrame.MEADOW -> MEADOW
            StripFrame.CHRISTMAS -> CHRISTMAS
            StripFrame.WIDE_BIG -> WIDE_BIG
            StripFrame.WIDE_GRID -> WIDE_GRID
            StripFrame.OVERLAY -> if (hasOverlay) OVERLAY else COLORED
        }

        private val COLORED = FrameStyle(background = null)

        /** 와이드 빅컷: 검은 바탕에 흰 로고, 살짝 둥근 컷. */
        private val WIDE_BIG = FrameStyle(background = 0xFF151515.toInt(), ink = WHITE, cornerRadius = 6, layout = FrameLayout.WIDE_BIG)

        /** 와이드 2×2: 흰 바탕에 짙은 로고, 네모난 컷. */
        private val WIDE_GRID = FrameStyle(background = WHITE, ink = 0xFF2E2E2E.toInt(), layout = FrameLayout.WIDE_GRID)

        /** PNG 프레임: 흰 바탕에 사진을 놓고 그 위에 그림을 덮는다. */
        private val OVERLAY = FrameStyle(background = WHITE, logo = false, layout = FrameLayout.PNG_STRIP)

        /** 구름 파스텔: 분홍→크림 바탕, 흰 테두리 둥근 컷, 아래에 구름 띠, 여백에 별과 반짝이 점. */
        private val CLOUD = FrameStyle(
            background = 0xFFF8C3D6.toInt(),
            backgroundBottom = 0xFFFDEAF1.toInt(),
            ink = 0xFFD9467F.toInt(),
            cornerRadius = 16,
            border = 4,
            decor = cloud(
                // 오른쪽 위(로고 옆) 구름
                listOf(Triple(282f, 54f, 13f), Triple(302f, 43f, 18f), Triple(326f, 47f, 15f), Triple(344f, 57f, 11f), Triple(312f, 60f, 12f)),
            ) + cloud(
                // 둘째·셋째 컷 사이 왼쪽 가장자리에서 삐져나온 구름
                listOf(Triple(4f, 352f, 15f), Triple(24f, 358f, 10f), Triple(-6f, 340f, 12f)),
            ) + cloud(
                // 셋째·넷째 컷 사이 오른쪽 가장자리 구름
                listOf(Triple(380f, 633f, 15f), Triple(360f, 640f, 10f), Triple(392f, 620f, 13f)),
            ) + cloud(
                // 맨 아래 구름 띠(마지막 컷 아래쪽을 조금 덮는다)
                listOf(
                    Triple(4f, 1206f, 26f), Triple(44f, 1213f, 22f), Triple(84f, 1201f, 30f), Triple(129f, 1211f, 24f),
                    Triple(171f, 1204f, 28f), Triple(213f, 1213f, 22f), Triple(254f, 1200f, 30f), Triple(297f, 1211f, 24f),
                    Triple(338f, 1204f, 28f), Triple(381f, 1207f, 26f),
                    // 덩이 사이가 비지 않게 아랫줄을 채운다.
                    Triple(24f, 1224f, 22f), Triple(64f, 1226f, 22f), Triple(106f, 1224f, 22f), Triple(150f, 1226f, 22f),
                    Triple(192f, 1224f, 22f), Triple(234f, 1226f, 22f), Triple(276f, 1224f, 22f), Triple(318f, 1226f, 22f),
                    Triple(360f, 1224f, 22f),
                ),
            ) + listOf(
                Decor.Star(252f, 24f, 8f, YELLOW, rotation = -12f),
                Decor.Star(368f, 20f, 7f, SKY, rotation = 10f),
                Decor.Star(12f, 210f, 7f, YELLOW, rotation = 8f),
                Decor.Star(372f, 300f, 8f, PINK, rotation = -10f),
                Decor.Star(12f, 520f, 7f, SKY, rotation = 14f),
                Decor.Star(372f, 820f, 7f, LILAC, rotation = -6f),
                Decor.Star(12f, 980f, 8f, PINK, rotation = 10f),
                Decor.Star(372f, 1080f, 6f, YELLOW),
                Decor.Star(62f, 1194f, 9f, YELLOW, rotation = -8f),
                Decor.Star(192f, 1190f, 9f, PINK, rotation = 12f),
                Decor.Star(322f, 1194f, 9f, SKY, rotation = -4f),
                Decor.Dot(238f, 62f, 2.5f, WHITE),
                Decor.Dot(8f, 420f, 2.5f, WHITE),
                Decor.Dot(376f, 720f, 2.5f, WHITE),
                Decor.Dot(10f, 860f, 2f, WHITE),
                Decor.Dot(374f, 980f, 2.5f, WHITE),
                Decor.Dot(376f, 140f, 2f, WHITE),
            ),
        )

        private const val CHARCOAL = 0xFF2E2E2E.toInt()
        private const val GRASS = 0xFFDCEB9C.toInt()
        private const val GRASS_DARK = 0xFF7C9A3C.toInt()
        private const val PETAL_EDGE = 0xFFB4C678.toInt()
        private const val POLLEN = 0xFFFFD24D.toInt()
        private const val CHOCO = 0xFF8B5A3C.toInt()
        private const val CHOCO_DARK = 0xFF5A3420.toInt()
        private const val CHOCO_LIGHT = 0xFFC9966F.toInt()
        private const val LEAF = 0xFF8CBF4F.toInt()

        /**
         * 초코 들판: 흰 바탕 아래로 물결치는 연둣빛 언덕, 짙은 테두리 컷, 들판에 흰 꽃과 풀, 컷 가장자리에 초코 하트.
         * 언덕은 컷 아래(backdrop)에 깔아 사진을 가리지 않는다.
         */
        private val MEADOW = FrameStyle(
            background = WHITE,
            ink = CHARCOAL,
            cornerRadius = 8,
            // 컷 사이(GAP 6px)에서 위아래 테두리가 붙지 않게 2px.
            border = 2,
            borderColor = CHARCOAL,
            backdrop = listOf(
                // 왼쪽 높은 둔덕, 오른쪽 낮은 둔덕, 그 아래를 다 채우는 큰 원.
                Decor.Dot(70f, 590f, 210f, GRASS),
                Decor.Dot(315f, 665f, 190f, GRASS),
                Decor.Dot(192f, 1420f, 900f, GRASS),
            ),
            decor = flower(14f, 652f, 9f) + flower(371f, 574f, 8f) + flower(13f, 812f, 7f) + flower(369f, 905f, 10f) +
                flower(15f, 1012f, 9f) + flower(372f, 1146f, 7f) + flower(96f, 1203f, 9f) + flower(302f, 1202f, 10f) +
                tuft(371f, 712f) + tuft(13f, 905f) + tuft(370f, 1046f) + tuft(12f, 1152f) + tuft(13f, 560f) +
                tuft(196f, 1210f) + tuft(354f, 1210f) + tuft(36f, 1210f) +
                chocoHeart(350f, 358f, 14f, rotation = 10f) + chocoHeart(27f, 770f, 16f, rotation = -12f) +
                chocoHeart(246f, 1198f, 11f, rotation = 8f),
        )

        /** 흰 꽃잎 다섯 장(연한 테두리)과 노란 꽃술. r은 꽃잎 끝까지. */
        private fun flower(cx: Float, cy: Float, r: Float): List<Decor> {
            val petals = List(5) { i ->
                val a = -PI / 2 + i * 2 * PI / 5
                (cx + 0.52f * r * cos(a)).toFloat() to (cy + 0.52f * r * sin(a)).toFloat()
            }
            return petals.map { (x, y) -> Decor.Dot(x, y, 0.48f * r + 1f, PETAL_EDGE) } +
                petals.map { (x, y) -> Decor.Dot(x, y, 0.48f * r, WHITE) } +
                Decor.Dot(cx, cy, 0.3f * r, POLLEN)
        }

        /** 풀 두 가닥. (cx, cy)가 뿌리다. */
        private fun tuft(cx: Float, cy: Float): List<Decor> = listOf(
            Decor.Blade(cx - 3f, cy, 8f, 2f, GRASS_DARK, rotation = -14f),
            Decor.Blade(cx + 3f, cy, 6f, 2f, GRASS_DARK, rotation = 12f),
        )

        /** 초코 하트: 짙은 테두리, 밝은 반짝임, 꼭지와 잎. */
        private fun chocoHeart(cx: Float, cy: Float, r: Float, rotation: Float = 0f): List<Decor> = listOf(
            Decor.Blade(cx, cy - 0.45f * r, 0.6f * r, 0.16f * r, CHOCO_DARK, rotation = rotation + 14f),
            Decor.Dot(cx + 0.36f * r, cy - 1.0f * r, 0.22f * r, LEAF),
            Decor.Heart(cx, cy, r, CHOCO_DARK, rotation),
            Decor.Heart(cx, cy, 0.8f * r, CHOCO, rotation),
            Decor.Dot(cx - 0.38f * r, cy - 0.3f * r, 0.13f * r, CHOCO_LIGHT),
        )

        private const val PINE = 0xFF1E5741.toInt()
        private const val PINE_DEEP = 0xFF143D2E.toInt()
        private const val PINE_DARK = 0xFF0F3324.toInt()
        private const val CREAM = 0xFFFFF1D0.toInt()
        private const val GOLD = 0xFFFFD36B.toInt()
        private const val BERRY = 0xFFE8394A.toInt()
        private const val HOLLY = 0xFF58B56F.toInt()
        private const val SNOW_SHADE = 0xFFD9ECE3.toInt()
        private const val TRUNK = 0xFF8B5A3C.toInt()

        /**
         * 크리스마스: 짙은 초록 바탕, 크림색 테두리 둥근 컷, 위에 꼬마전구 줄, 로고 옆 눈 덮인 나무 두 그루,
         * 컷 모서리에 호랑가시 잎과 빨간 열매, 여백에 눈송이와 금색 별, 맨 아래 눈 더미.
         */
        private val CHRISTMAS = FrameStyle(
            background = PINE,
            backgroundBottom = PINE_DEEP,
            ink = CREAM,
            cornerRadius = 14,
            border = 2,
            borderColor = CREAM,
            decor = lights() + tree(274f, 70f, 0.62f) + tree(326f, 68f, 1f) +
                // 나무 밑동의 눈 더미(첫 컷 윗변에 얹힌다).
                snow(
                    listOf(
                        Triple(252f, 78f, 6f), Triple(264f, 76f, 7f), Triple(280f, 76f, 7f), Triple(296f, 77f, 7f),
                        Triple(311f, 76f, 8f), Triple(327f, 75f, 9f), Triple(343f, 76f, 8f), Triple(357f, 78f, 6f),
                    ),
                ) +
                // 맨 아래 눈 더미(마지막 컷 아래쪽을 조금 덮는다).
                snow(
                    listOf(
                        Triple(2f, 1208f, 20f), Triple(38f, 1214f, 18f), Triple(76f, 1206f, 22f), Triple(118f, 1214f, 18f),
                        Triple(158f, 1208f, 20f), Triple(198f, 1215f, 18f), Triple(238f, 1206f, 22f), Triple(280f, 1214f, 18f),
                        Triple(320f, 1208f, 20f), Triple(358f, 1214f, 18f), Triple(388f, 1206f, 20f),
                        // 덩이 사이가 비지 않게 아랫줄을 채운다.
                        Triple(20f, 1228f, 22f), Triple(58f, 1230f, 22f), Triple(98f, 1228f, 22f), Triple(138f, 1230f, 22f),
                        Triple(178f, 1228f, 22f), Triple(218f, 1230f, 22f), Triple(258f, 1228f, 22f), Triple(298f, 1230f, 22f),
                        Triple(338f, 1228f, 22f), Triple(374f, 1230f, 22f),
                    ),
                ) +
                holly(33f, 357f, 1f, tilt = -18f) + holly(352f, 916f, 1f, tilt = 16f) + holly(192f, 1196f, 0.9f) +
                listOf(
                    Decor.Star(12f, 150f, 7f, GOLD, rotation = -10f),
                    Decor.Star(372f, 250f, 6f, GOLD, rotation = 12f),
                    Decor.Star(12f, 470f, 6f, GOLD, rotation = 8f),
                    Decor.Star(372f, 600f, 7f, GOLD, rotation = -8f),
                    Decor.Star(12f, 760f, 7f, GOLD, rotation = 14f),
                    Decor.Star(372f, 1060f, 6f, GOLD, rotation = -12f),
                    Decor.Star(12f, 1090f, 6f, GOLD, rotation = 6f),
                    Decor.Star(244f, 30f, 5f, GOLD, rotation = 10f),
                ) +
                // 눈송이
                listOf(
                    Triple(8f, 100f, 2.5f), Triple(17f, 215f, 1.8f), Triple(7f, 300f, 2.8f), Triple(16f, 400f, 2f),
                    Triple(8f, 560f, 2.5f), Triple(17f, 650f, 1.8f), Triple(7f, 860f, 2.8f), Triple(16f, 960f, 2f),
                    Triple(9f, 1160f, 2.4f), Triple(376f, 120f, 2.5f), Triple(367f, 190f, 1.8f), Triple(377f, 340f, 2.8f),
                    Triple(368f, 430f, 2f), Triple(376f, 520f, 2.4f), Triple(367f, 700f, 1.8f), Triple(377f, 790f, 2.8f),
                    Triple(368f, 880f, 2f), Triple(376f, 990f, 2.5f), Triple(367f, 1140f, 2f), Triple(236f, 58f, 2f),
                    Triple(300f, 26f, 1.8f), Triple(366f, 30f, 2.2f), Triple(352f, 50f, 1.6f), Triple(254f, 44f, 1.6f),
                ).map { (x, y, r) -> Decor.Dot(x, y, r, WHITE) },
        )

        /** 맨 위 전선과 꼬마전구(금·빨강·흰색이 번갈아 매달린다). */
        private fun lights(): List<Decor> {
            val colors = listOf(GOLD, BERRY, WHITE)
            return listOf<Decor>(Decor.Blade(0f, 3f, StripLayout.WIDTH.toFloat(), 1.4f, PINE_DARK, rotation = 90f)) +
                List(13) { i ->
                    val x = 12f + i * 30f
                    listOf(
                        Decor.Blade(x, 7f, 4f, 1.4f, PINE_DARK),
                        Decor.Dot(x, 9f, 3.6f, colors[i % colors.size]),
                    )
                }.flatten()
        }

        /** 눈 덮인 나무. (cx, base)가 맨 아래 층 가운데, k는 크기(1이면 높이 56px). 금색 별과 방울이 달린다. */
        private fun tree(cx: Float, base: Float, k: Float): List<Decor> {
            fun tier(apex: Float, bottom: Float, half: Float, color: Int) = Decor.Poly(
                listOf(cx to base - apex * k, cx + half * k to base - bottom * k, cx - half * k to base - bottom * k),
                color,
            )
            return listOf(
                Decor.Blade(cx, base + 7f * k, 8f * k, 7f * k, TRUNK),
                tier(26f, 0f, 26f, SNOW_SHADE),
                tier(37f, 14f, 20f, WHITE),
                tier(47f, 28f, 14f, SNOW_SHADE),
                Decor.Star(cx, base - 50f * k, 7f * k, GOLD),
                Decor.Dot(cx - 5f * k, base - 31f * k, 2.4f * k, BERRY),
                Decor.Dot(cx + 6f * k, base - 20f * k, 2.4f * k, GOLD),
                Decor.Dot(cx - 9f * k, base - 8f * k, 2.6f * k, BERRY),
                Decor.Dot(cx + 12f * k, base - 5f * k, 2.4f * k, GOLD),
                Decor.Dot(cx + 1f * k, base - 11f * k, 2.2f * k, HOLLY),
            )
        }

        /** 호랑가시: 양옆으로 벌어진 잎 두 장과 빨간 열매 세 알. */
        private fun holly(cx: Float, cy: Float, k: Float, tilt: Float = 0f): List<Decor> {
            val rot = tilt * PI / 180
            fun at(dx: Float, dy: Float) = (cx + k * (dx * cos(rot) - dy * sin(rot))).toFloat() to (cy + k * (dx * sin(rot) + dy * cos(rot))).toFloat()
            val leaves = listOf(-11f to 78f, 11f to -78f).flatMap { (dx, turn) ->
                val (x, y) = at(dx, 0f)
                listOf(Decor.Heart(x, y, 10f * k, PINE_DARK, turn + tilt), Decor.Heart(x, y, 8f * k, HOLLY, turn + tilt))
            }
            val berries = listOf(-3.5f to 0.5f, 3.5f to 0.5f, 0f to -4.5f).flatMap { (dx, dy) ->
                val (x, y) = at(dx, dy)
                listOf(Decor.Dot(x, y, 3.8f * k, BERRY), Decor.Dot(x - 1.1f * k, y - 1.2f * k, 1f * k, WHITE))
            }
            return leaves + berries
        }

        private fun snow(puffs: List<Triple<Float, Float, Float>>): List<Decor> = cloud(puffs)

        private fun cloud(puffs: List<Triple<Float, Float, Float>>): List<Decor> =
            puffs.map { (x, y, r) -> Decor.Dot(x, y, r, WHITE) }
    }
}

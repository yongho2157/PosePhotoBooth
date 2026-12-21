package com.yongho.posephotobooth.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.yongho.posephotobooth.resources.Res
import com.yongho.posephotobooth.resources.black_han_sans
import org.jetbrains.compose.resources.Font

/**
 * 디자인 캔버스("포즈부스 네컷 리디자인")의 색과 글꼴.
 * 먹색 바탕에 종이색 글씨, 강조 하나(주황), 성공은 초록. 제목은 Black Han Sans, 본문은 기기 기본 글꼴.
 */
internal object BoothColors {
    val Ink = Color(0xFF141414)
    val Paper = Color(0xFFF6F3EC)
    val Accent = Color(0xFFFF5B2E)
    val Good = Color(0xFF7EE08A)
    val Soft = Color(0xFFD6D1C5)
    val Muted = Color(0xFFA39E92)
    val Line = Color(0xFF3A3833)
    val Panel = Color(0xFF24231F)
    val Photo = Color(0xFF2A2926)
    val Error = Color(0xFFE5484D)

    /** 카메라 위에 얹는 카드 바탕. */
    val Overlay = Ink.copy(alpha = 0.86f)
}

/** 제목·숫자용 글꼴. */
@Composable
internal fun displayFont(): FontFamily = FontFamily(Font(Res.font.black_han_sans))

/** 디자인의 큰 제목(Black Han Sans). */
@Composable
internal fun Display(
    text: String,
    size: TextUnit,
    modifier: Modifier = Modifier,
    color: Color = BoothColors.Paper,
    align: TextAlign? = null,
) {
    Text(
        text,
        modifier = modifier,
        color = color,
        fontSize = size,
        fontFamily = displayFont(),
        lineHeight = size * 1.08f,
        textAlign = align,
    )
}

/** 본문. */
@Composable
internal fun BodyText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = BoothColors.Soft,
    size: TextUnit = 22.sp,
    bold: Boolean = false,
    align: TextAlign? = null,
) {
    Text(
        text,
        modifier = modifier,
        color = color,
        fontSize = size,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        lineHeight = size * 1.45f,
        textAlign = align,
    )
}

/** 작은 강조 꼬리표(예: "CUT 3 · 둘이 미션"). */
@Composable
internal fun Kicker(text: String, modifier: Modifier = Modifier, color: Color = BoothColors.Accent) {
    Text(text, modifier = modifier, color = color, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.02.em)
}

/** 둥근 알약 꼬리표. */
@Composable
internal fun Pill(text: String, background: Color, color: Color, modifier: Modifier = Modifier, size: TextUnit = 17.sp) {
    Text(
        text,
        modifier = modifier.background(background, RoundedCornerShape(999.dp)).padding(horizontal = 16.dp, vertical = 8.dp),
        color = color,
        fontSize = size,
        fontWeight = FontWeight.Bold,
    )
}

/** 디자인의 진행 막대(둥근 회색 바탕 위에 색 막대). */
@Composable
internal fun ProgressBar(progress: Float, color: Color, width: Dp, modifier: Modifier = Modifier, height: Dp = 12.dp) {
    Box(modifier.width(width).height(height).clip(RoundedCornerShape(height / 2)).background(BoothColors.Line)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(color))
    }
}

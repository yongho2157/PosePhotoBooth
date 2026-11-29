package com.yongho.posephotobooth.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yongho.posephotobooth.booth.BoothUiState
import com.yongho.posephotobooth.model.AppSettings
import com.yongho.posephotobooth.model.BoothState
import com.yongho.posephotobooth.model.Guide
import com.yongho.posephotobooth.model.ReviewDecision
import com.yongho.posephotobooth.model.VisionFrame

private val Scrim = Color.Black.copy(alpha = 0.55f)
private val Accent = Color(0xFFFFD54F)
private val Good = Color(0xFF66BB6A)

/** 상태별 안내 화면(4장 표). */
@Composable
fun StateOverlay(ui: BoothUiState, settings: AppSettings, frame: VisionFrame, modifier: Modifier = Modifier) {
    Box(modifier) {
        when (ui.state) {
            BoothState.IDLE -> Banner("가까이 와 주세요", "사진 찍으러 앞으로 오세요", Modifier.align(Alignment.Center))
            BoothState.GUIDE -> GuideOverlay(ui, settings, frame)
            BoothState.MISSION -> MissionOverlay(ui)
            BoothState.COUNTDOWN -> CountdownOverlay(ui)
            BoothState.CAPTURE -> Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.6f))) {
                Banner("찰칵!", null, Modifier.align(Alignment.Center))
            }
            BoothState.REVIEW -> ReviewOverlay(ui, settings)
            BoothState.PRINTING -> Column(
                Modifier.align(Alignment.Center).background(Scrim, RoundedCornerShape(24.dp)).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Title("사진을 출력하고 있어요")
                Spacer(Modifier.height(20.dp))
                LinearProgressIndicator(
                    progress = { ui.printProgress },
                    modifier = Modifier.width(360.dp).height(12.dp),
                    color = Accent,
                )
                Spacer(Modifier.height(8.dp))
                Body("${(ui.printProgress * 100).toInt()}%")
            }
            BoothState.DONE -> Banner(
                "고마워요!",
                "사진을 가져가세요", // TODO(2단계): 컬러 원본 QR 표시
                Modifier.align(Alignment.Center),
            )
            BoothState.ERROR -> Banner("잠시만요", ui.message ?: "부스와 연결하는 중이에요", Modifier.align(Alignment.Center))
        }
        val message = ui.message
        if (message != null && ui.state != BoothState.ERROR) {
            Body(
                message,
                Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp)
                    .background(Color(0xCCB71C1C), RoundedCornerShape(12.dp)).padding(12.dp),
            )
        }
    }
}

@Composable
private fun GuideOverlay(ui: BoothUiState, settings: AppSettings, frame: VisionFrame) {
    val t = settings.thresholds
    val ok = ui.guide == Guide.OK
    Box(Modifier.fillMaxSize()) {
        // 목표 위치: 어깨 중심이 들어와야 하는 가로 구간. 좌우 대칭이라 반전해도 같은 자리다.
        Canvas(Modifier.fillMaxSize()) {
            val mapper = PreviewMapper(size, frame.imageWidth, frame.imageHeight)
            val left = mapper.x(t.guideRightEdge, mirror = true)
            val right = mapper.x(t.guideLeftEdge, mirror = true)
            val color = if (ok) Good else Accent
            drawRoundRect(
                color = color.copy(alpha = 0.18f),
                topLeft = Offset(left, size.height * 0.08f),
                size = Size(right - left, size.height * 0.84f),
                cornerRadius = CornerRadius(24f),
            )
            drawRoundRect(
                color = color,
                topLeft = Offset(left, size.height * 0.08f),
                size = Size(right - left, size.height * 0.84f),
                cornerRadius = CornerRadius(24f),
                style = Stroke(width = 6f),
            )
        }
        val text = when (ui.guide) {
            Guide.NO_PERSON -> "네모 안에 서 주세요"
            else -> ui.guide.message
        }
        Banner(text, null, Modifier.align(Alignment.TopCenter).padding(top = 72.dp), color = if (ok) Good else Color.White)
    }
}

@Composable
private fun MissionOverlay(ui: BoothUiState) {
    val mission = ui.mission
    Column(
        Modifier.fillMaxSize().padding(top = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.background(Scrim, RoundedCornerShape(24.dp)).padding(horizontal = 40.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("미션", color = Accent, fontSize = 24.sp)
            Text(
                mission?.title ?: "미션을 고르는 중…",
                color = if (ui.judgement.match) Good else Color.White,
                fontSize = 72.sp,
                fontWeight = FontWeight.Black,
            )
            mission?.let { Body(it.hint) }
            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(
                progress = { ui.holdProgress },
                modifier = Modifier.width(420.dp).height(14.dp).clip(RoundedCornerShape(7.dp)),
                color = if (ui.judgement.match) Good else Accent,
            )
            Spacer(Modifier.height(6.dp))
            Body(if (ui.judgement.match) "좋아요! 그대로 유지해 주세요" else "자세를 잡아 주세요")
        }
    }
}

@Composable
private fun CountdownOverlay(ui: BoothUiState) {
    Box(Modifier.fillMaxSize()) {
        Text(
            text = ui.countdown?.toString() ?: "",
            color = Color.White,
            fontSize = 260.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier.align(Alignment.Center),
        )
        ui.mission?.let { Banner(it.title, null, Modifier.align(Alignment.TopCenter).padding(top = 64.dp)) }
    }
}

@Composable
private fun ReviewOverlay(ui: BoothUiState, settings: AppSettings) {
    Column(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.8f)).padding(horizontal = 32.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(32.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PhotoCard("컬러 원본", ui.photo?.colorPreview, mirror = settings.encode.mirror, smooth = true)
            PhotoCard("출력 미리보기 (${settings.encode.dither.label})", ui.photo?.printPreview, mirror = false, smooth = false)
        }
        Spacer(Modifier.height(20.dp))
        val decision = when (ui.reviewDecision) {
            ReviewDecision.PRINT -> "엄지 업! 출력할게요"
            ReviewDecision.RETAKE -> "손바닥! 다시 찍을게요"
            ReviewDecision.NONE -> "엄지 업 = 출력   ·   손바닥 = 다시 찍기"
        }
        Title(decision, color = if (ui.reviewDecision == ReviewDecision.NONE) Color.White else Good)
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { ui.holdProgress },
            modifier = Modifier.width(360.dp).height(10.dp),
            color = Good,
        )
    }
}

@Composable
private fun PhotoCard(label: String, image: ImageBitmap?, mirror: Boolean, smooth: Boolean) {
    Column(Modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
        Body(label)
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier.weight(1f).aspectRatio(4f / 5f).clip(RoundedCornerShape(12.dp))
                .border(2.dp, Color.White.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                .background(Color.DarkGray),
            contentAlignment = Alignment.Center,
        ) {
            if (image == null) {
                Body("만드는 중…")
            } else {
                Image(
                    bitmap = image,
                    contentDescription = label,
                    contentScale = ContentScale.Crop,
                    filterQuality = if (smooth) FilterQuality.Medium else FilterQuality.None,
                    modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = if (mirror) -1f else 1f },
                )
            }
        }
    }
}

@Composable
private fun Banner(title: String, subtitle: String?, modifier: Modifier = Modifier, color: Color = Color.White) {
    Column(
        modifier.background(Scrim, RoundedCornerShape(24.dp)).padding(horizontal = 40.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, color = color, fontSize = 56.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (!subtitle.isNullOrEmpty()) {
            Spacer(Modifier.height(8.dp))
            Body(subtitle)
        }
    }
}

@Composable
private fun Title(text: String, color: Color = Color.White) {
    Text(text, color = color, fontSize = 36.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
}

@Composable
private fun Body(text: String, modifier: Modifier = Modifier) {
    Text(text, color = Color.White, fontSize = 22.sp, textAlign = TextAlign.Center, modifier = modifier)
}

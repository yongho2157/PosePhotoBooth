package com.yongho.posephotobooth.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.yongho.posephotobooth.booth.BoothUiState
import com.yongho.posephotobooth.booth.FrameOverlay
import com.yongho.posephotobooth.booth.PhotoBundle
import com.yongho.posephotobooth.booth.ShareState
import com.yongho.posephotobooth.booth.ShotSelection
import com.yongho.posephotobooth.model.AppSettings
import com.yongho.posephotobooth.model.BoothState
import com.yongho.posephotobooth.model.Guide
import com.yongho.posephotobooth.model.Mission
import com.yongho.posephotobooth.model.PeopleGroup
import com.yongho.posephotobooth.model.PhotoFilter
import com.yongho.posephotobooth.model.ReviewDecision
import com.yongho.posephotobooth.model.StripFrame
import com.yongho.posephotobooth.model.VisionFrame
import com.yongho.posephotobooth.photo.Decor
import com.yongho.posephotobooth.photo.FrameLayout
import com.yongho.posephotobooth.photo.FrameStyle
import com.yongho.posephotobooth.photo.StripLayout
import com.yongho.posephotobooth.photo.StripPalette
import com.yongho.posephotobooth.photo.boothDate
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import com.yongho.posephotobooth.ui.BoothColors as C

/**
 * 상태별 화면. 디자인 캔버스의 화면을 따른다:
 * 01 대기, 01-1 인원 확인(자리 안내), 03 컷 미션, 04 카운트다운, 05 찰칵, 06 고르기·미리보기, 07 출력·QR.
 * 세로 화면(portrait)이면 옆에 붙던 판을 아래로 옮기고 나란히 놓던 것을 위아래로 쌓는다.
 */
@Composable
fun StateOverlay(
    ui: BoothUiState,
    settings: AppSettings,
    frame: VisionFrame,
    actions: BoothActions,
    modifier: Modifier = Modifier,
    frameOverlay: FrameOverlay? = null,
) {
    // 스트립을 그리는 곳들이 PNG 프레임을 읽는다.
    CompositionLocalProvider(LocalFrameOverlay provides frameOverlay) {
        StateOverlayContent(ui, settings, frame, actions, modifier)
    }
}

/** 직접 넣은 PNG 프레임(없으면 null). */
private val LocalFrameOverlay = compositionLocalOf<FrameOverlay?> { null }

@Composable
private fun StateOverlayContent(
    ui: BoothUiState,
    settings: AppSettings,
    frame: VisionFrame,
    actions: BoothActions,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier) {
        val portrait = maxHeight > maxWidth
        when (ui.state) {
            BoothState.IDLE -> AttractScreen(settings.frame, portrait)
            BoothState.GUIDE -> if (ui.choosingFrame) FrameSelectScreen(ui, settings.frame, actions, portrait) else GuideOverlay(ui, settings, frame, portrait)
            BoothState.MISSION -> MissionOverlay(ui, settings, portrait)
            BoothState.COUNTDOWN -> CountdownOverlay(ui, settings, portrait)
            BoothState.CAPTURE -> CaptureFlash(ui)
            BoothState.REVIEW -> when {
                !ui.multiCut -> ReviewOverlay(ui, settings, portrait)
                ui.filterStep -> FilterOverlay(ui, settings, actions, portrait)
                else -> SelectOverlay(ui, settings, actions, portrait)
            }
            BoothState.PRINTING -> PrintingOverlay(ui, portrait)
            BoothState.DONE -> DoneOverlay(ui, settings, actions.onFinish, portrait)
            BoothState.ERROR -> ErrorOverlay(ui.message ?: "부스와 연결하는 중이에요")
        }
        val message = ui.message
        if (message != null && ui.state != BoothState.ERROR) {
            BodyText(
                message,
                Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp)
                    .background(C.Error, RoundedCornerShape(14.dp)).padding(horizontal = 20.dp, vertical = 12.dp),
                color = Color.White,
                bold = true,
            )
        }
    }
}

// ---- 01 대기 ----

@Composable
private fun AttractScreen(frame: StripFrame, portrait: Boolean) {
    // 지금 프레임의 견본 한 장. 프레임은 손님이 앞에 서면 나오는 프레임 고르기 화면에서 바꾼다.
    val sample: @Composable (Modifier) -> Unit = { m ->
        BoxWithConstraints(m, contentAlignment = Alignment.Center) {
            val layout = FrameStyle.of(frame, hasOverlay = LocalFrameOverlay.current != null).layout
            // 스트립은 폭 280dp까지, 와이드 판은 그 스트립과 넓이가 비슷하도록 폭 560dp까지.
            val cap = if (layout.width > layout.height) 560.dp else 280.dp
            val width = minOf(cap, maxWidth * 0.92f, maxHeight * (layout.width.toFloat() / layout.height) * 0.92f)
            SampleStrip(frame, width, Modifier.rotate(4f))
        }
    }
    val headline: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Kicker("손동작만으로 찍는 네컷 사진")
            Display("네 컷,\n포즈로\n찍어요", if (portrait) 96.sp else 110.sp)
            BodyText("화면 앞에 서 주세요.\n프레임을 고르고, 미션 포즈로 찍고, 사진과 필터를 골라 뽑아요.", size = if (portrait) 24.sp else 26.sp)
        }
    }
    if (portrait) {
        Column(
            Modifier.fillMaxSize().background(C.Ink).padding(horizontal = 56.dp, vertical = 64.dp),
            verticalArrangement = Arrangement.spacedBy(36.dp),
        ) {
            Brand()
            headline()
            sample(Modifier.weight(1f).fillMaxWidth())
            GestureChips()
        }
        return
    }
    Row(
        Modifier.fillMaxSize().background(C.Ink).padding(horizontal = 72.dp, vertical = 64.dp),
        horizontalArrangement = Arrangement.spacedBy(56.dp),
    ) {
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
            Brand()
            headline()
            GestureChips()
        }
        sample(Modifier.width(320.dp).fillMaxHeight())
    }
}

@Composable
private fun GestureChips() {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        GestureChip("엄지 업", "고르기 · 확정")
        GestureChip("손바닥", "취소 · 다시")
        GestureChip("브이", "다음으로")
    }
}

@Composable
private fun Brand() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(14.dp).background(C.Accent, CircleShape))
        Text("POSE BOOTH", color = C.Paper, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.2.em)
        Text("포즈부스", color = C.Muted, fontSize = 16.sp)
    }
}

@Composable
private fun GestureChip(name: String, action: String) {
    Column(
        Modifier.border(2.dp, C.Line, RoundedCornerShape(16.dp)).padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Text(name, color = C.Paper, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(action, color = C.Muted, fontSize = 15.sp)
    }
}

/** 진행 단계. 고르기 화면들 위에 띠로 보여 준다. */
private enum class Step(val label: String) { FRAME("프레임"), SHOOT("촬영"), SELECT("사진 선택"), FILTER("필터"), PRINT("출력") }

/** 단계 띠: 지난 단계는 흐리게, 지금 단계는 강조한다. */
@Composable
private fun StepBar(current: Step, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Step.entries.forEach { step ->
            val on = step == current
            Pill(
                "${step.ordinal + 1} ${step.label}",
                background = if (on) C.Accent else C.Panel,
                color = when {
                    on -> C.Ink
                    step.ordinal < current.ordinal -> C.Muted
                    else -> C.Soft
                },
                size = 14.sp,
            )
        }
    }
}

/** 리모컨으로 이 화면을 쓰는 법 한 줄. */
@Composable
private fun RemoteHint(text: String) {
    BodyText("리모컨  $text", color = C.Muted, size = 15.sp)
}

/** 고르기 화면 아래의 큰 버튼. */
@Composable
private fun PrimaryButton(text: String, onClick: () -> Unit, enabled: Boolean = true, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(containerColor = C.Accent, contentColor = C.Ink),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.height(72.dp).width(280.dp),
    ) {
        Text(text, fontSize = 26.sp, fontFamily = displayFont())
    }
}

@Composable
private fun SecondaryButton(text: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(2.dp, C.Line),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = C.Paper),
        modifier = Modifier.height(72.dp),
    ) {
        Text(text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

// ---- 01-0 프레임 고르기 ----

/**
 * 촬영 전 프레임 고르기(1단계). 손님이 앞에 서면(ESP32 GUIDE) 먼저 이 화면이 나오고,
 * "다음"을 누르거나 시간이 다 되면 자리 안내로 넘어가 촬영을 시작한다.
 */
@Composable
private fun FrameSelectScreen(ui: BoothUiState, frame: StripFrame, actions: BoothActions, portrait: Boolean) {
    Column(
        Modifier.fillMaxSize().background(C.Ink).padding(start = 48.dp, end = 48.dp, top = 64.dp, bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        StepBar(Step.FRAME)
        Display("프레임을 골라 주세요", if (portrait) 44.sp else 52.sp)
        FramePicker(frame, actions.onSelectFrame, Modifier.weight(1f).fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            PrimaryButton("다음", actions.onConfirmFrame)
            BodyText("${ui.frameSecondsLeft}초 뒤 자동으로 넘어가요", color = C.Muted, size = 18.sp)
        }
        RemoteHint("◀◀ ▶▶ 프레임 바꾸기 · ▶|| 다음")
    }
}

/**
 * 프레임 고르기. 쓸 수 있는 프레임을 견본으로 나란히(같은 높이로) 보여 주고, 누르면 그 프레임으로 찍는다. 다 안 들어가면 옆으로 민다.
 * PNG 프레임은 파일을 읽었을 때만 보인다. 고른 프레임은 강조 테두리와 "선택됨" 꼬리표로 표시한다.
 */
@Composable
private fun FramePicker(selected: StripFrame, onSelect: (StripFrame) -> Unit, modifier: Modifier = Modifier) {
    val hasOverlay = LocalFrameOverlay.current != null
    val frames = StripFrame.available(hasOverlay)
    // 파일이 없는 PNG 프레임이 설정돼 있으면 실제로 그려지는 컬러드를 고른 것으로 보여 준다.
    val current = if (selected in frames) selected else StripFrame.COLORED
    val gap = 16.dp
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            // 꼬리표(약 44dp)와 선택 테두리(16dp)를 뺀 높이에 맞춘다(스트립 폭 240dp까지). 와이드 판은 같은 높이의 절반으로 그린다.
            val height = minOf(760.dp, maxHeight - 60.dp)
            val widths = frames.map { f ->
                val layout = FrameStyle.of(f, hasOverlay = hasOverlay).layout
                val wide = layout.width > layout.height
                (if (wide) height / 2 else height) * (layout.width.toFloat() / layout.height)
            }
            // 고른 프레임이 화면 밖에 있으면(리모컨으로 넘길 때) 가운데로 오게 민다. 칸 폭은 견본에 테두리 8dp를 더한 값이다.
            val scroll = rememberScrollState()
            val density = LocalDensity.current
            val viewport = maxWidth
            LaunchedEffect(current, height, viewport) {
                val at = frames.indexOf(current)
                val before = widths.take(at).fold(0.dp) { sum, w -> sum + w + 8.dp + gap }
                val target = before + (widths[at] + 8.dp) / 2 - viewport / 2
                scroll.animateScrollTo(with(density) { target.roundToPx() }.coerceAtLeast(0))
            }
            Row(
                Modifier.horizontalScroll(scroll),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.Top,
            ) {
                frames.forEachIndexed { i, f ->
                    val on = f == current
                    val width = widths[i]
                    Column(
                        Modifier.clickable { onSelect(f) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(Modifier.border(4.dp, if (on) C.Accent else Color.Transparent).padding(4.dp)) {
                            SampleStrip(f, width)
                        }
                        Pill(
                            if (on) "${f.label} · 선택됨" else f.label,
                            background = if (on) C.Accent else C.Panel,
                            color = if (on) C.Ink else C.Soft,
                            size = 14.sp,
                        )
                    }
                }
            }
        }
    }
}

/** 견본 스트립 한 장. 프레임을 실제 스트립과 같은 배치로, 폭 width로 그린다. */
@Composable
private fun SampleStrip(frame: StripFrame, width: Dp, modifier: Modifier = Modifier) {
    val overlay = LocalFrameOverlay.current.takeIf { frame == StripFrame.OVERLAY }
    val style = FrameStyle.of(frame, hasOverlay = overlay != null)
    // 컬러드는 사진 배경색을 따라가므로 견본 배경색(짙은 보라)으로 바탕을 정한다.
    val backdrop = if (style.background == null) Color(0xFF4E3664) else Color(0xFFF1E4EC)
    val palette = StripPalette.fromBackdrop(backdrop.red * 255.0, backdrop.green * 255.0, backdrop.blue * 255.0)
    val ink = style.ink?.let(::Color) ?: Color(palette.ink)
    StripCanvas(style, Color(palette.frame), ink, stripCaption(), modifier.width(width), overlay?.bitmap) {
        Box(Modifier.fillMaxSize().background(backdrop)) {
            Silhouette(Modifier.align(Alignment.BottomCenter).fillMaxHeight(0.8f).aspectRatio(1f), ink.copy(alpha = 0.5f))
        }
    }
}

/** 사진 자리 표시용 사람 실루엣. */
@Composable
private fun Silhouette(modifier: Modifier, color: Color) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawCircle(color, radius = w * 0.17f, center = Offset(w / 2, h * 0.36f))
        drawRoundRect(
            color,
            topLeft = Offset(w * 0.14f, h * 0.62f),
            size = Size(w * 0.72f, h * 0.6f),
            cornerRadius = CornerRadius(w * 0.36f),
        )
    }
}

// ---- 01-1 자리 안내·인원 확인 ----

@Composable
private fun GuideOverlay(ui: BoothUiState, settings: AppSettings, frame: VisionFrame, portrait: Boolean) {
    val t = settings.thresholds
    val ok = ui.guide == Guide.OK
    val guideText = when (ui.guide) {
        Guide.NO_PERSON -> "네모 안에\n서 주세요"
        else -> ui.guide.message
    }
    val guideColor = if (ok) C.Good else C.Paper
    Box(Modifier.fillMaxSize()) {
        // 목표 위치: 어깨 중심이 들어와야 하는 가로 구간. 좌우 대칭이라 반전해도 같은 자리다.
        Canvas(Modifier.fillMaxSize()) {
            val mapper = PreviewMapper(size, frame.imageWidth, frame.imageHeight)
            val left = mapper.x(t.guideRightEdge, mirror = true)
            val right = mapper.x(t.guideLeftEdge, mirror = true)
            val color = if (ok) C.Good else C.Accent
            drawRoundRect(
                color = color.copy(alpha = 0.14f),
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
        if (portrait) {
            // 세로: 카메라 아래쪽에 자리 안내와 인원 확인을 나란히 둔다.
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(C.Overlay)
                    .padding(horizontal = 40.dp, vertical = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(32.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Kicker("자리 잡기")
                    Display(guideText, 44.sp, color = guideColor)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PeopleCheck(ui.people, 48.sp)
                    PoseTip(ui, 30.sp)
                    BodyText("4명까지 함께 찍을 수 있어요", color = C.Muted, size = 15.sp)
                }
            }
        } else {
            SidePanel(Modifier.align(Alignment.CenterEnd)) {
                Kicker("자리 잡기")
                Display(guideText, 52.sp, color = guideColor)
                Spacer(Modifier.height(8.dp))
                PeopleCheck(ui.people, 64.sp)
                Spacer(Modifier.height(8.dp))
                PoseTip(ui, 36.sp)
                Spacer(Modifier.weight(1f))
                BodyText("4명까지 함께 찍을 수 있어요", color = C.Muted, size = 16.sp)
            }
        }
    }
}

/** 인원 확인: 몇 명인지와 혼자·둘이·여럿이 중 어느 포즈로 찍는지. 아무도 없으면 비운다. */
@Composable
private fun PeopleCheck(people: Int, size: TextUnit) {
    if (people < 1) return
    val group = PeopleGroup.of(people)
    Kicker("인원 확인", color = C.Muted)
    Display("${people}명이\n왔네요!", size)
    BodyText("${group.label} 포즈로 찍어요")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PeopleGroup.entries.forEach { g ->
            if (g == group) {
                Pill(g.label, C.Paper, C.Ink)
            } else {
                Text(
                    g.label,
                    color = C.Muted,
                    fontSize = 17.sp,
                    modifier = Modifier.border(1.5.dp, C.Line, RoundedCornerShape(999.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

/**
 * 첫 컷으로 낼 것 같은 포즈. 서 있는 모습(간격, 머리 위 여백, 카메라와의 거리)에 따라 바뀌고
 * 촬영이 시작될 때 정해진다. 추천을 안 쓰거나 아직 아무도 안 보이면 비운다.
 */
@Composable
private fun PoseTip(ui: BoothUiState, size: TextUnit) {
    val pick = ui.livePick ?: return
    Kicker("지금 어울리는 포즈", color = C.Muted)
    Display(pick.mission.title, size, color = C.Accent)
    BodyText(pick.reason ?: "움직이면 추천이 바뀌어요", color = C.Muted, size = 16.sp)
}

/** 카메라 오른쪽에 붙는 먹색 안내 판. */
@Composable
private fun SidePanel(modifier: Modifier = Modifier, width: Dp = 380.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.width(width).fillMaxHeight().background(C.Overlay).padding(horizontal = 36.dp, vertical = 48.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content,
    )
}

// ---- 03 컷 미션 ----

@Composable
private fun MissionOverlay(ui: BoothUiState, settings: AppSettings, portrait: Boolean) {
    val mission = ui.mission
    val match = ui.judgement.match
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.align(Alignment.TopCenter).padding(top = if (portrait) 64.dp else 48.dp)
                .background(C.Overlay, RoundedCornerShape(24.dp)).padding(horizontal = 48.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Kicker(missionKicker(ui, mission))
            Display(mission?.title ?: "미션을 고르는 중…", if (portrait) 64.sp else 88.sp, color = if (match) C.Good else C.Paper)
            mission?.let { BodyText(it.hint) }
            ui.missionReason?.let { BodyText(it, color = C.Muted, size = 16.sp) }
            Spacer(Modifier.height(10.dp))
            ProgressBar(ui.holdProgress, if (match) C.Good else C.Accent, 420.dp, height = 14.dp)
            BodyText(
                if (match) "좋아요! 그대로 유지해 주세요" else "자세를 잡아 주세요",
                color = if (match) C.Good else C.Soft,
                size = 18.sp,
                bold = match,
            )
        }
        if (ui.multiCut) CutRail(ui, settings, portrait, nowLabel = "지금")
    }
}

private fun missionKicker(ui: BoothUiState, mission: Mission?): String =
    listOfNotNull(
        if (ui.multiCut && ui.cut > 0) "CUT ${ui.cut}" else null,
        mission?.let { "${it.group.label} 미션" } ?: "미션",
    ).joinToString(" · ")

/**
 * 여러 컷 모드의 진행 표시: 찍은 컷은 사진, 지금 컷은 주황 테두리, 남은 컷은 점선.
 * 가로 화면은 오른쪽에 두 칸씩 세로로, 세로 화면은 아래쪽에 네 칸씩 가로로 놓는다.
 */
@Composable
private fun BoxScope.CutRail(ui: BoothUiState, settings: AppSettings, portrait: Boolean, nowLabel: String) {
    val shown = ui.totalCuts.coerceAtMost(8)
    val counter: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.Bottom) {
            Display("${ui.cut}", 40.sp)
            Display("/${ui.totalCuts}", 28.sp, color = C.Muted)
        }
    }
    val thumbs: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            (0 until shown).chunked(if (portrait) 4 else 2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { i -> CutThumb(ui, i, settings.encode.mirror, nowLabel) }
                }
            }
        }
    }
    val panel = Modifier.background(C.Overlay, RoundedCornerShape(20.dp)).padding(14.dp)
    if (portrait) {
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp).then(panel),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            counter()
            thumbs()
        }
    } else {
        Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 24.dp).width(200.dp).then(panel),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            counter()
            thumbs()
        }
    }
}

@Composable
private fun CutThumb(ui: BoothUiState, i: Int, mirror: Boolean, nowLabel: String) {
    val shot = ui.shots.getOrNull(i)
    val isNow = i == ui.cut - 1 && shot == null
    Box(
        Modifier.width(80.dp).aspectRatio(4f / 3f).clip(RoundedCornerShape(4.dp))
            .then(
                when {
                    shot != null -> Modifier.background(C.Photo)
                    isNow -> Modifier.border(3.dp, C.Accent, RoundedCornerShape(4.dp))
                    else -> Modifier.dashedBorder(C.Muted)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        val image = shot?.colorPreview
        when {
            image != null -> Image(
                bitmap = image,
                contentDescription = "${i + 1}번 컷",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = if (mirror) -1f else 1f },
            )
            isNow -> Text(nowLabel, color = C.Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            else -> Text("${i + 1}", color = C.Muted, fontSize = 13.sp)
        }
    }
}

private fun Modifier.dashedBorder(color: Color): Modifier = drawBehind {
    drawRoundRect(
        color = color,
        style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))),
        cornerRadius = CornerRadius(4.dp.toPx()),
    )
}

// ---- 04 카운트다운 ----

@Composable
private fun CountdownOverlay(ui: BoothUiState, settings: AppSettings, portrait: Boolean) {
    val n = ui.countdown
    Box(Modifier.fillMaxSize()) {
        ui.mission?.let {
            Row(
                Modifier.align(Alignment.TopCenter).padding(top = 56.dp)
                    .background(C.Overlay, RoundedCornerShape(999.dp)).padding(horizontal = 24.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (ui.multiCut && ui.cut > 0) Kicker("CUT ${ui.cut}", color = C.Accent)
                Text("${it.title} 그대로!", color = C.Paper, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
        }
        Box(Modifier.align(Alignment.Center).size(300.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 10.dp.toPx()
                val inset = stroke / 2
                val arcSize = Size(size.width - stroke, size.height - stroke)
                drawArc(
                    color = C.Paper.copy(alpha = 0.25f),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(stroke),
                )
                val left = ((n ?: 0).coerceIn(0, 3)) / 3f
                drawArc(
                    color = C.Accent,
                    startAngle = -90f,
                    sweepAngle = 360f * left,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
            Display(n?.toString() ?: "", 200.sp)
        }
        if (ui.multiCut) CutRail(ui, settings, portrait, nowLabel = "곧 찰칵")
    }
}

// ---- 05 찰칵 ----

@Composable
private fun CaptureFlash(ui: BoothUiState) {
    Column(
        Modifier.fillMaxSize().background(C.Paper.copy(alpha = 0.85f)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Display("찰칵!", 120.sp, color = C.Ink)
        if (ui.multiCut && ui.cut > 0) {
            val next = if (ui.cut < ui.totalCuts) "다음 컷 준비!" else "다 찍었어요! 이제 골라요"
            BodyText("${ui.cut} / ${ui.totalCuts} · $next", color = C.Ink, size = 26.sp, bold = true)
        }
    }
}

// ---- 06 고르기 (여러 컷 모드) ----

/** 손님이 누를 수 있는 것들(프레임 고르기, 사진 고르기, 필터 고르기, 완료 화면). */
class BoothActions(
    val onTogglePhoto: (Int) -> Unit,
    val onClear: () -> Unit,
    val onPrint: () -> Unit,
    val onFinish: () -> Unit,
    val onSelectFrame: (StripFrame) -> Unit = {},
    val onConfirmFrame: () -> Unit = {},
    val onGoToFilter: () -> Unit = {},
    val onBackToSelect: () -> Unit = {},
    val onSelectFilter: (PhotoFilter) -> Unit = {},
)

/**
 * 찍은 사진 중 4장 고르기(터치). 사진들 옆에 고른 순서대로 채워지는 스트립(다 고르면 출력 미리보기).
 * 사진을 누르면 고르고 다시 누르면 뺀다. 다 고르면 "출력하기"(또는 엄지 업 1초)로 출력한다.
 * 4컷이면 앱이 미리 다 골라 두어서 바로 "출력하기"가 보인다(순서를 바꾸려면 "다시 고르기").
 * 가로 화면은 [사진들 | 스트립]을 나란히, 세로 화면은 제목 · [사진들 | 스트립] · 버튼을 위아래로 놓는다.
 */
@Composable
private fun SelectOverlay(ui: BoothUiState, settings: AppSettings, actions: BoothActions, portrait: Boolean) {
    val sel = ui.selection ?: return
    // 사진이 네 장 이하면 2×2, 많으면 가로 화면에서 한 줄에 네 장.
    val columns = if (portrait || ui.shots.size <= 4) 2 else 4
    val header: @Composable () -> Unit = {
        StepBar(Step.SELECT)
        Display(if (sel.complete) "이 사진들로 할까요?" else "마음에 드는 ${sel.need}장을 눌러 골라요", if (portrait) 44.sp else 52.sp)
    }
    // 위쪽은 왼쪽 위 연결 상태 표시와 겹치지 않게 넉넉히 둔다.
    val screen = Modifier.fillMaxSize().background(C.Ink).padding(start = 48.dp, end = 48.dp, top = 64.dp, bottom = 40.dp)
    if (portrait) {
        Column(screen, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            header()
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                ShotGrid(ui, sel, columns, settings.encode.mirror, actions, Modifier.weight(1f).fillMaxHeight())
                PickedStrip(ui, sel, settings, Modifier.width(200.dp).fillMaxHeight())
            }
            SelectButtons(ui, sel, actions)
            SelectRemoteHint()
        }
        return
    }
    Row(screen, horizontalArrangement = Arrangement.spacedBy(40.dp)) {
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            header()
            ShotGrid(ui, sel, columns, settings.encode.mirror, actions, Modifier.weight(1f).fillMaxWidth())
            SelectButtons(ui, sel, actions)
            SelectRemoteHint()
        }
        PickedStrip(ui, sel, settings, Modifier.width(250.dp).fillMaxHeight())
    }
}

@Composable
private fun ShotGrid(
    ui: BoothUiState,
    sel: ShotSelection,
    columns: Int,
    mirror: Boolean,
    actions: BoothActions,
    modifier: Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        ui.shots.indices.chunked(columns).forEach { row ->
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                row.forEach { i ->
                    val order = sel.picked.indexOf(i).takeIf { it >= 0 }?.plus(1)
                    ShotThumb(
                        image = ui.shots[i].colorPreview,
                        number = i + 1,
                        order = order,
                        // 다 골랐으면 안 고른 사진은 흐리게(누르면 아무 일 없음).
                        dimmed = sel.complete && order == null,
                        focused = ui.cursor == i,
                        mirror = mirror,
                        onClick = { actions.onTogglePhoto(i) },
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun SelectButtons(ui: BoothUiState, sel: ShotSelection, actions: BoothActions) {
    Row(
        Modifier.height(72.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (sel.complete) {
            // 리모컨이 "다음" 버튼을 가리키면 흰 테두리를 두른다.
            val focus = if (ui.cursor == ui.shots.size) Modifier.border(4.dp, C.Paper, RoundedCornerShape(18.dp)) else Modifier
            PrimaryButton("다음", actions.onGoToFilter, modifier = focus)
        } else {
            BodyText("사진을 누르면 골라지고, 다시 누르면 빠져요")
        }
        if (sel.picked.isNotEmpty()) {
            SecondaryButton("다시 고르기", actions.onClear)
        }
    }
}

@Composable
private fun SelectRemoteHint() {
    RemoteHint("◀◀ ▶▶ 옮기기 · ▶|| 고르기/빼기 · 숫자 = 그 번호 사진 · − 다시 고르기")
}

@Composable
private fun ThumbHint(ui: BoothUiState) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BodyText("엄지 업 1초로도 출력돼요", color = C.Muted, size = 15.sp)
        ProgressBar(ui.holdProgress, C.Good, 200.dp, height = 10.dp)
    }
}

// ---- 06-1 필터 고르기 ----

/** 화면용 필터. QR 이미지(PhotoFilter.apply)와 같은 값이다. 원본이면 null. */
private fun PhotoFilter.toColorFilter(): ColorFilter? {
    if (this == PhotoFilter.ORIGINAL) return null
    val m = matrix
    return ColorFilter.colorMatrix(
        ColorMatrix(
            floatArrayOf(
                m[0], m[1], m[2], 0f, m[3],
                m[4], m[5], m[6], 0f, m[7],
                m[8], m[9], m[10], 0f, m[11],
                0f, 0f, 0f, 1f, 0f,
            ),
        ),
    )
}

/**
 * 필터 고르기(4단계). 고른 네 장에 입힐 필터를 누르면 옆의 스트립에 바로 보인다.
 * "출력하기"(또는 엄지 업 1초)로 출력한다. 필터는 QR로 받는 컬러 이미지에 들어가고 인쇄는 흑백이다.
 * 스트립은 화면 높이를 다 쓰고, 필터 견본은 남는 자리를 칸으로 나눠 꽉 채운다(견본이 작으면 필터 차이가 안 보인다).
 * 가로로 넓은 프레임(와이드)은 폭을 넉넉히 줘야 커지므로 가로 화면에서는 반쯤, 세로 화면에서는 위에 가로로 꽉 차게 놓는다.
 */
@Composable
private fun FilterOverlay(ui: BoothUiState, settings: AppSettings, actions: BoothActions, portrait: Boolean) {
    val sample = pickedShots(ui).firstOrNull()?.colorPreview
    val mirror = settings.encode.mirror
    val hasOverlay = settings.frame == StripFrame.OVERLAY && LocalFrameOverlay.current != null
    val wideFrame = FrameStyle.of(settings.frame, hasOverlay = hasOverlay).layout.let { it.width > it.height }
    // 필터 견본: columns칸씩 줄을 나눠 주어진 자리를 꽉 채운다. 사진은 칸에 맞춰 잘라 넣는다.
    val options: @Composable (Modifier, Int) -> Unit = { m, columns ->
        Column(m, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            PhotoFilter.entries.chunked(columns).forEach { row ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    row.forEach { f ->
                        val on = f == ui.filter
                        Column(
                            Modifier.weight(1f).fillMaxHeight().clickable { actions.onSelectFilter(f) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                Modifier.weight(1f).fillMaxWidth()
                                    .border(4.dp, if (on) C.Accent else Color.Transparent, RoundedCornerShape(12.dp))
                                    .padding(4.dp).clip(RoundedCornerShape(8.dp)).background(C.Photo),
                            ) {
                                if (sample != null) {
                                    Image(
                                        bitmap = sample,
                                        contentDescription = f.label,
                                        contentScale = ContentScale.Crop,
                                        colorFilter = f.toColorFilter(),
                                        modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = if (mirror) -1f else 1f },
                                    )
                                }
                            }
                            Pill(f.label, if (on) C.Accent else C.Panel, if (on) C.Ink else C.Soft, size = 17.sp)
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
    val printButton: @Composable () -> Unit = {
        PrimaryButton(if (ui.strip != null) "출력하기" else "준비 중…", actions.onPrint, enabled = ui.strip != null)
    }
    val backButton: @Composable () -> Unit = { SecondaryButton("사진 다시 고르기", actions.onBackToSelect) }
    val strip: @Composable (Modifier) -> Unit = { m ->
        Column(m, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ColorStrip(pickedShots(ui), mirror, settings.frame, ui.filter, Modifier.weight(1f))
            BodyText("컬러는 QR로 받아요 · 인쇄는 흑백", color = C.Muted, size = 15.sp, align = TextAlign.Center)
        }
    }
    val screen = Modifier.fillMaxSize().background(C.Ink).padding(start = 48.dp, end = 48.dp, top = 64.dp, bottom = 40.dp)
    if (portrait) {
        Column(screen, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            StepBar(Step.FILTER)
            if (wideFrame) {
                // 와이드: 스트립을 위에 가로로 크게, 견본은 그 아래 세 칸씩.
                Display("필터를 골라요", 44.sp)
                strip(Modifier.weight(1.2f).fillMaxWidth())
                options(Modifier.weight(1f).fillMaxWidth(), 3)
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    printButton()
                    backButton()
                }
                ThumbHint(ui)
                FilterRemoteHint()
            } else {
                // 세로 스트립: 오른쪽에 화면 높이만큼 크게, 왼쪽에 견본 두 칸씩과 버튼.
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Display("필터를 골라요", 44.sp)
                        options(Modifier.weight(1f).fillMaxWidth(), 2)
                        printButton()
                        backButton()
                        ThumbHint(ui)
                        FilterRemoteHint()
                    }
                    strip(Modifier.fillMaxHeight())
                }
            }
        }
        return
    }
    Row(screen, horizontalArrangement = Arrangement.spacedBy(40.dp)) {
        Column(Modifier.weight(if (wideFrame) 1.2f else 1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            StepBar(Step.FILTER)
            Display("필터를 골라요", 52.sp)
            options(Modifier.weight(1f).fillMaxWidth(), 3)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                printButton()
                backButton()
                Spacer(Modifier.weight(1f))
                ThumbHint(ui)
            }
            FilterRemoteHint()
        }
        // 세로 스트립은 높이에 맞춘 폭만 차지하고, 와이드는 화면의 절반 가까이 쓴다.
        strip(if (wideFrame) Modifier.weight(1f).fillMaxHeight() else Modifier.fillMaxHeight())
    }
}

@Composable
private fun FilterRemoteHint() {
    RemoteHint("◀◀ ▶▶ 필터 바꾸기 · ▶|| 출력하기 · − 사진 다시 고르기")
}

/** 고른 순서대로 채워지는 컬러 스트립(인쇄는 흑백, 컬러는 QR로 받는다). */
@Composable
private fun PickedStrip(ui: BoothUiState, sel: ShotSelection, settings: AppSettings, modifier: Modifier) {
    Column(
        modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Display("${sel.picked.size}", 40.sp, color = if (sel.complete) C.Good else C.Accent)
            Display(" / ${sel.need}", 28.sp, color = C.Muted)
        }
        ColorStrip(pickedShots(ui), settings.encode.mirror, settings.frame, ui.filter, Modifier.weight(1f))
        BodyText(
            if (sel.complete) "컬러는 QR로 받아요 · 인쇄는 흑백" else "고른 순서대로 위에서부터",
            color = C.Muted,
            size = 15.sp,
            align = TextAlign.Center,
        )
    }
}

/** 고른 순서대로의 사진. 아직 안 고른 칸은 null. */
private fun pickedShots(ui: BoothUiState): List<PhotoBundle?> {
    val sel = ui.selection ?: return emptyList()
    return List(sel.need) { slot -> sel.picked.getOrNull(slot)?.let { ui.shots.getOrNull(it) } }
}

/**
 * 컬러 네컷 스트립. QR로 받는 이미지(ColorStripImage)와 같은 프레임·배치를 화면에 그린다.
 * "컬러드"는 바탕·로고 색이 고른 사진의 배경색을 따라간다(StripPalette). 사진이 없는 칸은 점선 칸에 번호를 쓴다.
 */
@Composable
private fun ColorStrip(
    shots: List<PhotoBundle?>,
    mirror: Boolean,
    frame: StripFrame,
    filter: PhotoFilter,
    modifier: Modifier = Modifier,
) {
    val overlay = LocalFrameOverlay.current.takeIf { frame == StripFrame.OVERLAY }
    val style = FrameStyle.of(frame, hasOverlay = overlay != null)
    val palette = remember(shots, filter) { StripPalette.from(shots.mapNotNull { it?.source }).filtered(filter) }
    val ink = style.ink?.let(::Color) ?: Color(palette.ink)
    val colorFilter = remember(filter) { filter.toColorFilter() }
    StripCanvas(style, Color(palette.frame), ink, stripCaption(), modifier, overlay?.bitmap) { slot ->
        val image = shots.getOrNull(slot)?.colorPreview
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = "${slot + 1}번째 사진",
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Medium,
                colorFilter = colorFilter,
                modifier = Modifier.fillMaxSize().background(C.Photo).graphicsLayer { scaleX = if (mirror) -1f else 1f },
            )
        } else {
            Box(
                Modifier.fillMaxSize().background(Color.White.copy(alpha = if (style.border > 0) 0.45f else 0f))
                    .dashedBorder(ink.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center,
            ) {
                Text("${slot + 1}", color = ink.copy(alpha = 0.6f), fontSize = 14.sp)
            }
        }
    }
}

/**
 * 스트립 한 장: 프레임 바탕 → 바탕 그림(backdrop) → 컷 테두리 → 컷 칸(cut이 채운다, 모서리는 프레임대로 잘린다) → 장식 → 로고 → PNG 프레임(overlay).
 * QR 이미지(ColorStripImage)와 같은 순서·좌표다. frameColor는 바탕색이 정해지지 않은 프레임(컬러드)의 바탕이다.
 */
@Composable
private fun StripCanvas(
    style: FrameStyle,
    frameColor: Color,
    ink: Color,
    caption: String,
    modifier: Modifier,
    overlay: ImageBitmap? = null,
    cut: @Composable BoxScope.(slot: Int) -> Unit,
) {
    val top = style.background
    val background = if (top == null) {
        Modifier.background(frameColor)
    } else {
        Modifier.background(Brush.verticalGradient(listOf(Color(top), Color(style.backgroundBottom ?: top))))
    }
    val layout = style.layout
    BoxWithConstraints(modifier.aspectRatio(layout.width.toFloat() / layout.height).clipToBounds().then(background)) {
        // 인쇄 픽셀 하나가 화면에서 차지하는 크기.
        val px = maxWidth / layout.width
        val shape = RoundedCornerShape(px * style.cornerRadius)
        if (style.backdrop.isNotEmpty()) Canvas(Modifier.fillMaxSize()) { drawDecor(style.backdrop, layout.width) }
        layout.cuts.forEachIndexed { slot, c ->
            Box(
                Modifier.offset(px * c.left, px * c.top).size(px * c.width, px * c.height)
                    .then(if (style.border > 0) Modifier.outerBorder(px * style.border, Color(style.borderColor), px * style.cornerRadius) else Modifier)
                    .clip(shape),
                contentAlignment = Alignment.Center,
            ) { cut(slot) }
        }
        if (style.decor.isNotEmpty()) Canvas(Modifier.fillMaxSize()) { drawDecor(style.decor, layout.width) }
        if (style.logo) StripHeader(caption, ink, px, layout)
        if (overlay != null) {
            Image(
                bitmap = overlay,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                filterQuality = FilterQuality.Medium,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** 판 좌표(폭 layoutWidth)의 장식을 캔버스 크기에 맞춰 목록 순서대로 그린다. */
private fun DrawScope.drawDecor(decor: List<Decor>, layoutWidth: Int) {
    val s = size.width / layoutWidth
    decor.forEach { d ->
        when (d) {
            is Decor.Dot -> drawCircle(Color(d.color), radius = d.r * s, center = Offset(d.cx * s, d.cy * s))
            is Decor.Shape -> {
                val path = Path()
                d.points().forEachIndexed { i, (x, y) -> if (i == 0) path.moveTo(x * s, y * s) else path.lineTo(x * s, y * s) }
                path.close()
                drawPath(path, Color(d.color))
            }
        }
    }
}

/** 칸 바깥으로 두께 width만큼 둥근 테두리를 칠한다(QR 이미지처럼 사진 칸 크기는 그대로). */
private fun Modifier.outerBorder(width: Dp, color: Color, radius: Dp): Modifier = drawBehind {
    val b = width.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(-b, -b),
        size = Size(size.width + 2 * b, size.height + 2 * b),
        cornerRadius = CornerRadius(radius.toPx() + b),
    )
}

/**
 * 스트립 위 왼쪽 로고 두 줄: 속이 찬 "POSE BOOTH"와 그 아래 외곽선 caption.
 * px는 인쇄 픽셀 하나의 화면 크기이고, 글자 크기·자리는 인쇄의 점 글꼴(StripLayout.LOGO_*)에 맞춘다.
 */
@Composable
private fun StripHeader(caption: String, ink: Color, px: Dp, layout: FrameLayout) {
    val density = LocalDensity.current
    // 점 글꼴 한 줄 높이(7칸)에 대문자 높이를 맞춘다. Black Han Sans의 대문자 높이는 글자 크기의 약 0.75배.
    val size = with(density) { (px * StripLayout.LOGO_SCALE * 7 / 0.75f).toSp() }
    val stroke = with(density) { (px * 1.4f).toPx() }
    val line: @Composable (String, Dp, Dp, Boolean) -> Unit = { text, left, top, outlined ->
        Text(
            text,
            modifier = Modifier.padding(start = left, top = top),
            style = TextStyle(
                color = ink,
                fontSize = size,
                fontFamily = displayFont(),
                letterSpacing = 0.04.em,
                lineHeight = size,
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
                drawStyle = if (outlined) Stroke(width = stroke, join = StrokeJoin.Round) else Fill,
            ),
        )
    }
    line("POSE BOOTH", px * layout.logoLeft, px * (layout.logoTop - 3), false)
    line(caption, px * layout.captionLeft, px * (layout.captionTop - 3), true)
}

@OptIn(ExperimentalTime::class)
private fun stripCaption(): String = boothDate(Clock.System.now().toEpochMilliseconds())

@Composable
private fun ShotThumb(
    image: ImageBitmap?,
    number: Int,
    order: Int?,
    dimmed: Boolean,
    /** 리모컨이 이 사진을 가리키고 있다. 고른 사진은 순서 동그라미로 구분되므로 테두리는 강조색으로 바꾼다. */
    focused: Boolean,
    mirror: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(10.dp)
    val borderWidth = if (focused) 8.dp else if (order != null) 6.dp else 3.dp
    val borderColor = if (focused) C.Accent else if (order != null) C.Good else C.Line
    Box(
        modifier.clip(shape).background(C.Photo)
            .border(borderWidth, borderColor, shape)
            .clickable(onClickLabel = if (order != null) "${number}번 사진 빼기" else "${number}번 사진 고르기", onClick = onClick)
            .graphicsLayer { alpha = if (dimmed) 0.45f else 1f },
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = "${number}번 사진",
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.Medium,
                modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = if (mirror) -1f else 1f },
            )
        } else {
            BodyText("사진 없음", color = C.Muted, size = 16.sp)
        }
        Text(
            "$number",
            color = C.Ink,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                .background(C.Paper, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
        )
        if (order != null) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(8.dp).size(42.dp).background(C.Good, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Display("$order", 24.sp, color = C.Ink)
            }
        }
    }
}

// ---- 06 한 장 모드 미리보기 ----

@Composable
private fun ReviewOverlay(ui: BoothUiState, settings: AppSettings, portrait: Boolean) {
    val cards: @Composable RowScope.() -> Unit = {
        // 가로 화면은 높이에 맞추고, 세로 화면은 폭을 나눠 가진다.
        val card = if (portrait) Modifier.weight(1f) else Modifier.fillMaxHeight()
        PhotoCard("컬러 원본", ui.photo?.colorPreview, mirror = settings.encode.mirror, smooth = true, portrait, card)
        PhotoCard("출력 미리보기 · ${settings.encode.dither.label}", ui.photo?.printPreview, mirror = false, smooth = false, portrait, card)
    }
    val choices: @Composable ColumnScope.() -> Unit = {
        Kicker("한 장 완성!")
        Display("이대로\n뽑을까요?", 56.sp)
        val print = ui.reviewDecision == ReviewDecision.PRINT
        val retake = ui.reviewDecision == ReviewDecision.RETAKE
        Column(
            Modifier.fillMaxWidth().background(C.Panel, RoundedCornerShape(16.dp))
                .border(2.dp, if (print) C.Good else C.Panel, RoundedCornerShape(16.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("엄지 업 1초 = 출력하기", color = C.Good, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            ProgressBar(if (print) ui.holdProgress else 0f, C.Good, 300.dp, height = 10.dp)
        }
        Text(
            "손바닥 = 다시 찍기",
            color = if (retake) C.Accent else C.Paper,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth().background(C.Panel, RoundedCornerShape(16.dp)).padding(18.dp),
        )
    }
    if (portrait) {
        Column(
            Modifier.fillMaxSize().background(C.Ink).padding(horizontal = 48.dp, vertical = 64.dp),
            verticalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterVertically),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp), content = cards)
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp), content = choices)
        }
        return
    }
    Row(
        Modifier.fillMaxSize().background(C.Ink).padding(horizontal = 56.dp, vertical = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(24.dp), content = cards)
        Column(Modifier.width(360.dp), verticalArrangement = Arrangement.spacedBy(20.dp), content = choices)
    }
}

@Composable
private fun PhotoCard(
    label: String,
    image: ImageBitmap?,
    mirror: Boolean,
    smooth: Boolean,
    portrait: Boolean,
    modifier: Modifier,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            (if (portrait) Modifier.fillMaxWidth() else Modifier.weight(1f)).aspectRatio(4f / 5f).background(C.Paper).padding(12.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (image == null) {
                BodyText("만드는 중…", color = C.Ink)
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
        Spacer(Modifier.height(10.dp))
        BodyText(label, color = C.Muted, size = 16.sp)
    }
}

// ---- 07 출력 ----

/**
 * 출력 화면. 왼쪽에서 스트립이 프린터 출구로 나오고, 오른쪽에 단계와 진행률.
 * 1단계는 BLE 전송률, 2단계는 ESP32가 PRINT_PROGRESS로 알려준 인쇄 진행률이다.
 * 인쇄 진행을 알려주지 않는 펌웨어(v0.1)면 2단계에서 움직이는 막대만 보여준다.
 */
@Composable
private fun PrintingOverlay(ui: BoothUiState, portrait: Boolean) {
    val paper = ui.paperProgress
    // 종이가 나온 정도: 보내는 동안은 조금, 인쇄 중에는 진행률만큼.
    val out = if (!ui.photoSent) 0.06f + 0.1f * ui.printProgress else (paper ?: 0.5f)
    val slot: @Composable () -> Unit = { PrinterSlot(ui.strip?.preview ?: ui.photo?.printPreview, out) }
    if (portrait) {
        Column(
            Modifier.fillMaxSize().background(C.Ink).padding(horizontal = 56.dp, vertical = 64.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(48.dp, Alignment.CenterVertically),
        ) {
            slot()
            PrintingStatus(ui, paper, Modifier)
        }
        return
    }
    Row(
        Modifier.fillMaxSize().background(C.Ink).padding(horizontal = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(80.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        slot()
        PrintingStatus(ui, paper, Modifier.weight(1f))
    }
}

/** 출력 단계와 진행률. */
@Composable
private fun PrintingStatus(ui: BoothUiState, paper: Float?, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Kicker(if (ui.photoSent) "2/2 인쇄" else "1/2 보내기")
        Display(if (ui.photoSent) "사진을 뽑고\n있어요" else "사진을 보내고\n있어요", 64.sp)
        Spacer(Modifier.height(8.dp))
        when {
            !ui.photoSent -> ProgressBar(ui.printProgress, C.Accent, 420.dp)
            paper != null -> ProgressBar(paper, C.Good, 420.dp)
            else -> LinearProgressIndicator(
                modifier = Modifier.width(420.dp).height(12.dp).clip(RoundedCornerShape(6.dp)),
                color = C.Good,
                trackColor = C.Line,
            )
        }
        BodyText(
            when {
                !ui.photoSent -> "${(ui.printProgress * 100).toInt()}%"
                paper != null -> "${(paper * 100).toInt()}%"
                else -> "종이가 나오는 중이에요"
            },
        )
    }
}

/** 프린터 출구와 거기서 나오는 출력 이미지. out(0~1)만큼 아래로 나와 있다. */
@Composable
private fun PrinterSlot(image: ImageBitmap?, out: Float) {
    val stripWidth = 230.dp
    val stripHeight = stripWidth * (StripLayout.HEIGHT.toFloat() / StripLayout.WIDTH)
    val visible = 560.dp
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.width(300.dp).height(44.dp).background(C.Panel, RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(Modifier.padding(bottom = 10.dp).width(250.dp).height(6.dp).background(Color.Black, RoundedCornerShape(3.dp)))
        }
        Box(Modifier.width(stripWidth).height(visible).clipToBounds()) {
            val shown = minOf(visible, stripHeight * out.coerceIn(0f, 1f))
            // 스트립의 아래쪽부터 나온다: 이미지를 위로 밀어 올려 보이는 만큼만 드러낸다.
            // 스트립이 보이는 칸보다 길어서, 높이를 칸에 맞춰 줄이지 않게 위쪽 기준으로 제약을 푼다.
            Box(
                Modifier.wrapContentHeight(Alignment.Top, unbounded = true)
                    .width(stripWidth).height(stripHeight).offset(y = shown - stripHeight).background(Color.White),
            ) {
                if (image != null) {
                    Image(
                        bitmap = image,
                        contentDescription = "출력되는 사진",
                        contentScale = ContentScale.FillBounds,
                        filterQuality = FilterQuality.None,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
    }
}

// ---- 07 완료·QR ----

/**
 * 출력 완료. 컬러 스트립과 인쇄본(흑백)을 나란히 보여 주고, 사진과 타임랩스를 다 올렸으면 받기 QR을 보여준다.
 * 클라우드 설정 전에는 화면 구성을 볼 수 있게 "임시" 표시를 단 예시 QR을 띄운다.
 * QR을 찍을 시간이 모자라지 않게 "완료"를 눌러야 처음 화면으로 돌아간다.
 */
@Composable
private fun DoneOverlay(ui: BoothUiState, settings: AppSettings, onFinish: () -> Unit, portrait: Boolean) {
    // 세로 화면은 아래에 QR과 버튼이 들어갈 자리를 남기려고 사진을 조금 작게 그린다.
    val scale = if (portrait) 0.68f else 1f
    val prints: @Composable () -> Unit = {
        val bw = ui.strip?.preview ?: ui.photo?.printPreview
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.Bottom) {
            if (ui.multiCut) {
                LabeledPrint("컬러 · QR로 받아요") {
                    ColorStrip(pickedShots(ui), settings.encode.mirror, settings.frame, ui.filter, Modifier.height(560.dp * scale).rotate(-2f))
                }
            } else {
                ui.photo?.colorPreview?.let { color ->
                    LabeledPrint("컬러 · QR로 받아요") {
                        Image(
                            bitmap = color,
                            contentDescription = "컬러 사진",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.height(400.dp * scale).aspectRatio(4f / 5f).rotate(-2f)
                                .background(C.Paper).padding(10.dp)
                                .graphicsLayer { scaleX = if (settings.encode.mirror) -1f else 1f },
                        )
                    }
                }
            }
            if (bw != null) {
                LabeledPrint("인쇄본 · 흑백") {
                    Image(
                        bitmap = bw,
                        contentDescription = "출력한 사진",
                        contentScale = ContentScale.Fit,
                        filterQuality = FilterQuality.None,
                        modifier = Modifier.height((if (ui.multiCut) 460.dp else 400.dp) * scale).rotate(2f).background(Color.White),
                    )
                }
            }
        }
    }
    if (portrait) {
        Column(
            Modifier.fillMaxSize().background(C.Ink).padding(horizontal = 48.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(36.dp, Alignment.CenterVertically),
        ) {
            prints()
            DoneMessage(ui, settings, onFinish, Modifier, titleSize = 64.sp)
        }
        return
    }
    Row(
        Modifier.fillMaxSize().background(C.Ink).padding(horizontal = 72.dp),
        horizontalArrangement = Arrangement.spacedBy(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        prints()
        DoneMessage(ui, settings, onFinish, Modifier.weight(1f), titleSize = 80.sp)
    }
}

/** 고마워요 · QR · 완료 버튼. */
@Composable
private fun DoneMessage(ui: BoothUiState, settings: AppSettings, onFinish: () -> Unit, modifier: Modifier, titleSize: TextUnit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(22.dp)) {
        Display("고마워요!", titleSize)
        BodyText("아래 출구에서 사진을 가져가세요.", size = 24.sp)
        when (ui.share) {
            ShareState.OFF -> QrCard(sampleQrUrl(settings), temporary = true)
            ShareState.READY -> ui.downloadUrl?.let { QrCard(it) }
            ShareState.UPLOADING -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                BodyText("사진 받기 QR을 만드는 중이에요…")
                LinearProgressIndicator(
                    modifier = Modifier.width(320.dp).height(8.dp).clip(RoundedCornerShape(4.dp)),
                    color = C.Accent,
                    trackColor = C.Line,
                )
            }
            ShareState.FAILED -> BodyText("지금은 QR을 만들지 못했어요", color = C.Muted)
        }
        Button(
            onClick = onFinish,
            colors = ButtonDefaults.buttonColors(containerColor = C.Accent, contentColor = C.Ink),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.height(72.dp).width(280.dp),
        ) {
            Text("완료", fontSize = 26.sp, fontFamily = displayFont())
        }
        RemoteHint("▶|| 완료")
    }
}

@Composable
private fun LabeledPrint(label: String, content: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        content()
        BodyText(label, color = C.Muted, size = 15.sp)
    }
}

/** 클라우드 설정 전 화면 확인용 QR 주소. 실제 QR과 같은 다운로드 페이지를 연다(사진은 없다고 나온다). */
private fun sampleQrUrl(settings: AppSettings): String = settings.cloud.downloadUrl("sample")

/** @param temporary 클라우드 설정 전의 예시 QR이면 true. 찍어도 사진이 없다는 것을 같이 알린다. */
@Composable
private fun QrCard(url: String, temporary: Boolean = false) {
    Row(
        Modifier.background(C.Paper, RoundedCornerShape(20.dp)).padding(24.dp),
        horizontalArrangement = Arrangement.spacedBy(28.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            QrImage(url, Modifier.width(200.dp).graphicsLayer { alpha = if (temporary) 0.55f else 1f })
            if (temporary) Pill("임시 QR", C.Accent, C.Ink, Modifier.align(Alignment.Center), size = 15.sp)
        }
        Column(Modifier.width(280.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("휴대폰 카메라로 찍어 주세요", color = C.Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            BodyText("컬러 사진과 찍는 모습 영상을 받을 수 있어요.", color = Color(0xFF4A463F), size = 17.sp)
            if (temporary) {
                BodyText("(클라우드 설정 전이라 아직 사진이 올라가지 않아요)", color = C.Accent, size = 14.sp, bold = true)
            }
        }
    }
}

// ---- 오류 ----

@Composable
private fun ErrorOverlay(message: String) {
    Column(
        Modifier.fillMaxSize().background(C.Ink),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Brand()
        Spacer(Modifier.height(28.dp))
        Display("잠시만요", 88.sp)
        Spacer(Modifier.height(12.dp))
        BodyText(message, align = TextAlign.Center)
    }
}

package com.yongho.posephotobooth.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yongho.posephotobooth.booth.BoothUiState
import com.yongho.posephotobooth.model.PoseIndex
import com.yongho.posephotobooth.model.VisionFrame
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 인식 영상의 정규화 좌표를 프리뷰 화면 좌표로 바꾼다.
 * 프리뷰는 화면을 꽉 채우도록 가운데를 잘라 보여 준다(Android FILL_CENTER, iOS resizeAspectFill).
 */
class PreviewMapper(private val view: Size, imageWidth: Int, imageHeight: Int) {
    private val iw = if (imageWidth > 0) imageWidth.toFloat() else view.width
    private val ih = if (imageHeight > 0) imageHeight.toFloat() else view.height
    private val scale = max(view.width / iw, view.height / ih)
    private val dx = (view.width - iw * scale) / 2f
    private val dy = (view.height - ih * scale) / 2f

    fun x(nx: Float, mirror: Boolean): Float = (if (mirror) 1f - nx else nx) * iw * scale + dx
    fun y(ny: Float): Float = ny * ih * scale + dy
}

private val PersonColors = listOf(Color(0xFF00E5FF), Color(0xFFFF4081), Color(0xFFB2FF59), Color(0xFFFFAB40))

/** 관절 점과 선. 프리뷰와 맞추려고 좌우 반전해서 그린다. */
@Composable
fun SkeletonOverlay(frame: VisionFrame, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val m = PreviewMapper(size, frame.imageWidth, frame.imageHeight)
        frame.people.forEachIndexed { i, person ->
            val lm = person.landmarks
            if (lm.size < PoseIndex.COUNT) return@forEachIndexed
            val color = PersonColors[i % PersonColors.size]
            fun p(k: Int) = Offset(m.x(lm[k].x, mirror = true), m.y(lm[k].y))
            for ((a, b) in PoseIndex.CONNECTIONS) {
                if (lm[a].visibility < 0.3f || lm[b].visibility < 0.3f) continue
                drawLine(color.copy(alpha = 0.8f), p(a), p(b), strokeWidth = 5f)
            }
            for (k in 0 until PoseIndex.COUNT) {
                val alpha = lm[k].visibility.coerceIn(0.2f, 1f)
                drawCircle(Color.White.copy(alpha = alpha), radius = 7f, center = p(k))
                drawCircle(color.copy(alpha = alpha), radius = 4f, center = p(k))
            }
        }
    }
}

/** FPS, 판정 점수, 손동작·웃음 값, 인원 수, 마지막 BLE 명령, 사진 전송 속도. */
@Composable
fun DebugPanel(ui: BoothUiState, modifier: Modifier = Modifier) {
    val lines = buildList {
        add("FPS ${(ui.fps * 10).roundToInt() / 10.0}   people ${ui.people}")
        add("state ${ui.state}   mission ${ui.mission?.id ?: 0}")
        add("judge ${if (ui.judgement.match) "MATCH" else "-"} score ${ui.judgement.score}  hold ${(ui.holdProgress * 100).roundToInt()}%")
        if (ui.judgement.detail.isNotEmpty()) add(ui.judgement.detail)
        add("guide ${ui.guide}   review ${ui.reviewDecision}")
        if (ui.recommendDebug.isNotEmpty()) add(ui.recommendDebug)
        add("gesture ${ui.gesture?.let { "${it.category} ${(it.score * 100).roundToInt()}" } ?: "-"}   smile ${ui.smile?.let { (it * 100).roundToInt() } ?: "-"}")
        add("cmd ${ui.lastCommand}")
        ui.distanceCm?.let { add("distance ${it}cm") }
        if (ui.photoSpeed.isNotEmpty()) add("photo ${ui.photoSpeed}")
        add("config ack ${ui.configAck ?: "?"}")
    }
    Column(modifier.background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).padding(10.dp)) {
        lines.forEach { Text(it, color = Color(0xFF80FF80), fontSize = 13.sp, fontFamily = FontFamily.Monospace) }
    }
}

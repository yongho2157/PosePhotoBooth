package com.yongho.posephotobooth.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yongho.posephotobooth.booth.BoothUiState
import com.yongho.posephotobooth.booth.BoothViewModel
import com.yongho.posephotobooth.booth.TrialMark
import com.yongho.posephotobooth.model.AppSettings
import com.yongho.posephotobooth.model.DitherMode
import com.yongho.posephotobooth.model.Mission
import kotlin.math.roundToInt

/** 운영자 설정 화면. 화면 오른쪽 위 모서리를 길게 눌러 연다. */
@Composable
fun SettingsPanel(
    vm: BoothViewModel,
    ui: BoothUiState,
    settings: AppSettings,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val update = vm::updateSettings
    Surface(
        modifier = modifier.fillMaxHeight().width(460.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 6.dp,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("운영자 설정", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = onClose) { Text("닫기") }
            }

            Section("연결")
            SwitchRow("Mock 모드 (ESP32 없이)", settings.mockMode) { v -> update { it.copy(mockMode = v) } }
            if (settings.mockMode) {
                SwitchRow("Mock: 인식 없이 자동 성공", settings.mockAutoPass) { v -> update { it.copy(mockAutoPass = v) } }
                OutlinedButton(onClick = vm::mockReset) { Text("Mock 리모컨 RESET") }
            }
            Text("상태: ${ui.linkState.label}", style = MaterialTheme.typography.bodySmall)

            Section("실험 조건 (CONFIG)")
            val c = settings.config
            SwitchRow("1초 유지 규칙 (최근 N개 중 K개)", c.holdRule) { v -> update { it.copy(config = it.config.copy(holdRule = v)) } }
            SwitchRow("설 자리 안내", c.guideOn) { v -> update { it.copy(config = it.config.copy(guideOn = v)) } }
            SwitchRow("LED 링 조명", c.ledOn) { v -> update { it.copy(config = it.config.copy(ledOn = v)) } }
            Text("미션", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = c.missionMode == 0, onClick = {
                    update { it.copy(config = it.config.copy(missionMode = 0)) }
                }, label = { Text("무작위") })
                Mission.entries.forEach { m ->
                    FilterChip(selected = c.missionMode == m.id, onClick = {
                        update { it.copy(config = it.config.copy(missionMode = m.id)) }
                    }, label = { Text(m.title.removeSuffix("!")) })
                }
            }
            IntSliderRow("N (판정 창)", c.windowN, 1..30) { v ->
                update { it.copy(config = it.config.copy(windowN = v, needK = it.config.needK.coerceAtMost(v))) }
            }
            IntSliderRow("K (필요 성공 수)", c.needK, 1..c.windowN) { v -> update { it.copy(config = it.config.copy(needK = v)) } }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = vm::sendConfig) { Text("ESP32에 적용") }
                Spacer(Modifier.width(12.dp))
                Text(
                    when (ui.configAck) {
                        true -> "적용 확인됨"
                        false -> "ACK 값이 달라요"
                        null -> "확인 전"
                    },
                )
            }

            Section("출력 이미지")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DitherMode.entries.forEach { d ->
                    FilterChip(selected = settings.encode.dither == d, onClick = {
                        update { it.copy(encode = it.encode.copy(dither = d)) }
                    }, label = { Text(d.label) })
                }
            }
            SliderRow("밝기", settings.encode.brightness, -0.5f..0.5f) { v -> update { it.copy(encode = it.encode.copy(brightness = v)) } }
            SliderRow("대비", settings.encode.contrast, 0.5f..2f) { v -> update { it.copy(encode = it.encode.copy(contrast = v)) } }
            SliderRow("감마", settings.encode.gamma, 0.5f..2.5f) { v -> update { it.copy(encode = it.encode.copy(gamma = v)) } }
            SwitchRow("좌우 반전해서 출력 (프리뷰와 같게)", settings.encode.mirror) { v -> update { it.copy(encode = it.encode.copy(mirror = v)) } }

            Section("판정 문턱값")
            val t = settings.thresholds
            SliderRow("관절 visibility 최소", t.minVisibility, 0f..1f) { v -> update { it.copy(thresholds = it.thresholds.copy(minVisibility = v)) } }
            SliderRow("손동작 점수 최소", t.minGestureScore, 0f..1f) { v -> update { it.copy(thresholds = it.thresholds.copy(minGestureScore = v)) } }
            SliderRow("웃음 확률 최소 (2단계)", t.minSmile, 0f..1f) { v -> update { it.copy(thresholds = it.thresholds.copy(minSmile = v)) } }
            SliderRow("하트: 손목 거리 / 어깨너비", t.heartWristRatio, 0.1f..1.5f) { v -> update { it.copy(thresholds = it.thresholds.copy(heartWristRatio = v)) } }
            SliderRow("안내: 너무 가까움 (어깨너비 >)", t.guideTooClose, 0.1f..0.6f) { v -> update { it.copy(thresholds = it.thresholds.copy(guideTooClose = v)) } }
            SliderRow("안내: 너무 멂 (어깨너비 <)", t.guideTooFar, 0.05f..0.4f) { v -> update { it.copy(thresholds = it.thresholds.copy(guideTooFar = v)) } }
            SliderRow("안내: 왼쪽 경계", t.guideLeftEdge, 0.1f..0.5f) { v -> update { it.copy(thresholds = it.thresholds.copy(guideLeftEdge = v)) } }
            SliderRow("안내: 오른쪽 경계", t.guideRightEdge, 0.5f..0.9f) { v -> update { it.copy(thresholds = it.thresholds.copy(guideRightEdge = v)) } }

            Section("디버그와 로그")
            SwitchRow("디버그 오버레이", settings.debugOverlay) { v -> update { it.copy(debugOverlay = v) } }
            SwitchRow("RESULT 10Hz 전부 기록", settings.logAllResults) { v -> update { it.copy(logAllResults = v) } }
            Text("시행 번호: ${ui.trialNo}", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.markTrial(TrialMark.START) }) { Text("시행 시작") }
                OutlinedButton(onClick = { vm.markTrial(TrialMark.SUCCESS) }) { Text("성공") }
                OutlinedButton(onClick = { vm.markTrial(TrialMark.FAIL) }) { Text("실패") }
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = vm::exportLog) { Text("로그 내보내기") }
            Text("세션 ${ui.sessionId}", style = MaterialTheme.typography.bodySmall)
            ui.logFile?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(16.dp))
    HorizontalDivider()
    Spacer(Modifier.height(8.dp))
    Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Text("$label: ${(value * 100).roundToInt() / 100.0}", style = MaterialTheme.typography.bodyMedium)
        Slider(value = value, onValueChange = { onChange((it * 100).roundToInt() / 100f) }, valueRange = range)
    }
}

@Composable
private fun IntSliderRow(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Column {
        Text("$label: $value", style = MaterialTheme.typography.bodyMedium)
        val steps = (range.last - range.first - 1).coerceAtLeast(0)
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt().coerceIn(range)) },
            valueRange = range.first.toFloat()..range.last.coerceAtLeast(range.first + 1).toFloat(),
            steps = steps,
        )
    }
}

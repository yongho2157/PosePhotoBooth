package com.yongho.posephotobooth.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yongho.posephotobooth.ble.Protocol
import com.yongho.posephotobooth.booth.BoothUiState
import com.yongho.posephotobooth.booth.BoothViewModel
import com.yongho.posephotobooth.booth.TrialMark
import com.yongho.posephotobooth.model.AppSettings
import com.yongho.posephotobooth.model.BoothState
import com.yongho.posephotobooth.model.CloudSettings
import com.yongho.posephotobooth.model.DitherMode
import com.yongho.posephotobooth.model.Mission
import com.yongho.posephotobooth.model.PeopleGroup
import com.yongho.posephotobooth.model.RecommendMode
import com.yongho.posephotobooth.model.StripFrame
import kotlin.math.roundToInt

/** 운영자 설정 화면. 화면 오른쪽 위 모서리를 길게 눌러 연다. */
@OptIn(ExperimentalLayoutApi::class)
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("이전" to Protocol.KEY_PREV, "다음" to Protocol.KEY_NEXT, "확인" to Protocol.KEY_OK, "뒤로" to Protocol.KEY_BACK)
                        .forEach { (label, key) -> OutlinedButton(onClick = { vm.mockKey(key) }) { Text(label) } }
                }
            }
            Text("상태: ${ui.linkState.label}", style = MaterialTheme.typography.bodySmall)

            Section("실험 조건 (CONFIG)")
            val c = settings.config
            SwitchRow("1초 유지 규칙 (최근 N개 중 K개)", c.holdRule) { v -> update { it.copy(config = it.config.copy(holdRule = v)) } }
            SwitchRow("설 자리 안내", c.guideOn) { v -> update { it.copy(config = it.config.copy(guideOn = v)) } }
            SwitchRow("LED 링 조명", c.ledOn) { v -> update { it.copy(config = it.config.copy(ledOn = v)) } }
            Text("미션 (무작위 = 인원수에 맞춰 고름)", style = MaterialTheme.typography.bodyMedium)
            FilterChip(selected = c.missionMode == 0, onClick = {
                update { it.copy(config = it.config.copy(missionMode = 0)) }
            }, label = { Text("무작위") })
            PeopleGroup.entries.forEach { group ->
                Text(group.label, style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Mission.entries.filter { it.group == group }.forEach { m ->
                        FilterChip(selected = c.missionMode == m.id, onClick = {
                            update { it.copy(config = it.config.copy(missionMode = m.id)) }
                        }, label = { Text(m.title.removeSuffix("!")) })
                    }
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
            // 설정을 다시 보내면 ESP32가 미션 화면에서 미션을 새로 고른다(docs/firmware-missions.md).
            OutlinedButton(onClick = vm::sendConfig, enabled = ui.state == BoothState.MISSION) { Text("미션 다시 뽑기") }
            Text(
                if (ui.state == BoothState.MISSION) {
                    "지금 설정(고정 미션 또는 인원수)으로 미션을 새로 골라요. 지금: ${ui.mission?.title ?: "-"}"
                } else {
                    "미션 화면에서만 쓸 수 있어요"
                },
                style = MaterialTheme.typography.bodySmall,
            )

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
            Text("컬러 네컷 프레임 (QR 이미지·화면)", style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StripFrame.entries.forEach { f ->
                    FilterChip(selected = settings.frame == f, onClick = { update { it.copy(frame = f) } }, label = { Text(f.label) })
                }
            }
            if (settings.frame == StripFrame.OVERLAY) {
                val overlay by vm.frameOverlay.collectAsState()
                Text(
                    overlay?.let { "frame.png ${it.image.width}×${it.image.height}을 읽었어요" }
                        ?: "frame.png가 없어 컬러드로 그려요 (docs/custom-frame.md)",
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            Section("판정 문턱값")
            val t = settings.thresholds
            SliderRow("관절 visibility 최소", t.minVisibility, 0f..1f) { v -> update { it.copy(thresholds = it.thresholds.copy(minVisibility = v)) } }
            SliderRow("손동작 점수 최소", t.minGestureScore, 0f..1f) { v -> update { it.copy(thresholds = it.thresholds.copy(minGestureScore = v)) } }
            SliderRow("웃음 확률 최소 (2단계)", t.minSmile, 0f..1f) { v -> update { it.copy(thresholds = it.thresholds.copy(minSmile = v)) } }
            SliderRow("안내: 너무 가까움 (어깨너비 >)", t.guideTooClose, 0.1f..0.6f) { v -> update { it.copy(thresholds = it.thresholds.copy(guideTooClose = v)) } }
            SliderRow("안내: 너무 멂 (어깨너비 <)", t.guideTooFar, 0.05f..0.4f) { v -> update { it.copy(thresholds = it.thresholds.copy(guideTooFar = v)) } }
            SliderRow("안내: 왼쪽 경계", t.guideLeftEdge, 0.1f..0.5f) { v -> update { it.copy(thresholds = it.thresholds.copy(guideLeftEdge = v)) } }
            SliderRow("안내: 오른쪽 경계", t.guideRightEdge, 0.5f..0.9f) { v -> update { it.copy(thresholds = it.thresholds.copy(guideRightEdge = v)) } }
            SliderRow("포즈 판정 여유 (클수록 너그럽게)", t.poseTolerance, 0.5f..2f) { v -> update { it.copy(thresholds = it.thresholds.copy(poseTolerance = v)) } }
            SliderRow("인원수: 지나가는 사람 기준 (가장 큰 사람 대비)", t.participantRatio, 0.2f..0.9f) { v ->
                update { it.copy(thresholds = it.thresholds.copy(participantRatio = v)) }
            }

            Section("사진 받기 QR (Supabase)")
            val cloud = settings.cloud
            Text("9조 값이 기본으로 들어 있어요. 칸을 비우면 기본값을 써요.", style = MaterialTheme.typography.bodySmall)
            TextRow("Supabase 주소 (사진을 올리는 곳)", cloud.supabaseUrl, CloudSettings.DEFAULT_SUPABASE_URL) { v ->
                update { it.copy(cloud = it.cloud.copy(supabaseUrl = v.trim())) }
            }
            TextRow("공개용 키 (publishable / anon)", cloud.anonKey, "sb_publishable_…") { v ->
                update { it.copy(cloud = it.cloud.copy(anonKey = v.trim())) }
            }
            TextRow("버킷", cloud.bucket, "booth") { v -> update { it.copy(cloud = it.cloud.copy(bucket = v.trim())) } }
            TextRow("다운로드 페이지 주소 (QR이 여는 곳)", cloud.pageUrl, CloudSettings.DEFAULT_PAGE_URL) { v ->
                update { it.copy(cloud = it.cloud.copy(pageUrl = v.trim())) }
            }
            if (cloud.pageUrl.isNotBlank() && cloud.pageUrl.trim() != cloud.effectivePageUrl) {
                Text(
                    "이 칸에는 Supabase 주소가 아니라 다운로드 페이지(github.io) 주소를 넣어요. 지금은 기본 페이지를 써요.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = { update { it.copy(cloud = it.cloud.copy(pageUrl = CloudSettings.DEFAULT_PAGE_URL)) } }) {
                    Text("기본 페이지 주소로 되돌리기")
                }
            }
            Text(
                if (cloud.isConfigured) "설정됨: 출력할 때 사진과 타임랩스를 올리고 QR을 띄워요" else "비어 있으면 QR 없이 출력만 해요",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("QR이 여는 주소: ${cloud.downloadUrl("<id>")}", style = MaterialTheme.typography.bodySmall)
            Text("마지막 업로드: ${ui.share.name}${ui.downloadUrl?.let { " · $it" } ?: ""}", style = MaterialTheme.typography.bodySmall)

            Section("포즈 고르기")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RecommendMode.entries.forEach { m ->
                    FilterChip(selected = settings.recommend == m, onClick = { update { it.copy(recommend = m) } }, label = { Text(m.label) })
                }
            }
            Text(
                when {
                    settings.recommend == RecommendMode.RANDOM -> "ESP32가 인원수에 맞는 포즈 중에서 무작위로 골라요."
                    c.missionMode != 0 -> "위에서 미션을 고정해 두어서 추천을 쓰지 않아요. 미션을 무작위로 두면 추천이 골라요."
                    else -> "패드가 서 있는 모습(간격, 머리 위 여백, 카메라와의 거리)을 보고 골라요. 자리 잡는 동안 추천이 바뀌고 촬영이 시작될 때 정해져요."
                },
                style = MaterialTheme.typography.bodySmall,
            )
            Text("${ui.recommendStats} · 어느 쪽이든 미션 성공 여부는 기록해요 (로그 MISSION_END)", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = vm::clearRecommendStats) { Text("부스 기록 지우기") }

            Section("포즈 추천 모델 (시험)")
            val llmTest by vm.llmTest.collectAsState()
            Text(
                "문서 폴더의 .litertlm 모델로 미션을 몇 번 추천시켜 보고 시간·메모리·포즈 인식 속도를 재요. 아직 촬영에는 쓰지 않아요.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.runLlmTest(useGpu = false) }, enabled = !llmTest.running) { Text("추천 모델 시험 (CPU)") }
                OutlinedButton(onClick = { vm.runLlmTest(useGpu = true) }, enabled = !llmTest.running) { Text("GPU로 시험") }
            }
            llmTest.lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }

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
            Spacer(Modifier.height(8.dp))
            Button(onClick = vm::exportTimelapse, enabled = ui.timelapsePath != null) { Text("마지막 타임랩스 내보내기") }
            Text(ui.timelapsePath ?: "아직 만든 타임랩스가 없어요", style = MaterialTheme.typography.bodySmall)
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
private fun TextRow(label: String, value: String, placeholder: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    )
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

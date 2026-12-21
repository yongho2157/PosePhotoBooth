package com.yongho.posephotobooth.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yongho.posephotobooth.ble.LinkState
import com.yongho.posephotobooth.booth.BoothUiState
import com.yongho.posephotobooth.booth.BoothViewModel

/** 전체 화면 카메라 프리뷰 위에 상태별 오버레이를 올리는 단일 화면. */
@Composable
fun BoothScreen(vm: BoothViewModel, cameraPreview: @Composable (Modifier) -> Unit) {
    val ui by vm.ui.collectAsState()
    val settings by vm.settings.collectAsState()
    val frame by vm.frame.collectAsState()
    val frameOverlay by vm.frameOverlay.collectAsState()
    var settingsOpen by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().background(BoothColors.Ink)) {
        cameraPreview(Modifier.fillMaxSize())

        if (settings.debugOverlay) SkeletonOverlay(frame, Modifier.fillMaxSize())

        val actions = remember(vm) {
            BoothActions(
                vm::togglePhoto, vm::clearSelection, vm::confirmPrint, vm::finishDone,
                vm::selectFrame, vm::confirmFrame, vm::goToFilter, vm::backToSelect, vm::selectFilter,
            )
        }
        StateOverlay(ui, settings, frame, actions, Modifier.fillMaxSize(), frameOverlay)

        StatusBar(ui, Modifier.align(Alignment.TopStart).fillMaxWidth())

        if (settings.debugOverlay) DebugPanel(ui, Modifier.align(Alignment.BottomStart).padding(12.dp))

        // 운영자용: 오른쪽 위 모서리를 길게 누르면 설정 화면이 열린다.
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .size(120.dp)
                .pointerInput(Unit) { detectTapGestures(onLongPress = { settingsOpen = true }) },
        )

        if (settingsOpen) {
            SettingsPanel(
                vm = vm,
                ui = ui,
                settings = settings,
                onClose = { settingsOpen = false },
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
    }
}

@Composable
private fun StatusBar(ui: BoothUiState, modifier: Modifier = Modifier) {
    val color = when (ui.linkState) {
        LinkState.CONNECTED -> BoothColors.Good
        LinkState.SCANNING, LinkState.CONNECTING -> BoothColors.Accent
        LinkState.DISCONNECTED -> BoothColors.Error
    }
    Row(modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .background(BoothColors.Ink.copy(alpha = 0.6f), RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(10.dp).background(color, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(
                text = "${if (ui.mockMode) "Mock" else "BLE"} · ${ui.linkState.label}",
                color = BoothColors.Muted,
                fontSize = 14.sp,
            )
        }
    }
}

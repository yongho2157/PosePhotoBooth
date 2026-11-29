package com.yongho.posephotobooth

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.yongho.posephotobooth.booth.BoothDeps
import com.yongho.posephotobooth.booth.BoothViewModel
import com.yongho.posephotobooth.ui.BoothScreen

/**
 * 앱 진입점.
 * @param cameraPreview 전면 카메라 프리뷰(플랫폼 뷰). 화면 전체를 채우고 좌우 반전돼 있어야 한다.
 */
@Composable
fun App(deps: BoothDeps, cameraPreview: @Composable (Modifier) -> Unit) {
    val vm = viewModel { BoothViewModel(deps) }
    MaterialTheme(colorScheme = darkColorScheme()) {
        BoothScreen(vm, cameraPreview)
    }
}

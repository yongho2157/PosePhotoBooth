package com.yongho.posephotobooth

import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import androidx.compose.ui.window.ComposeUIViewController
import com.yongho.posephotobooth.booth.BoothDeps
import com.yongho.posephotobooth.vision.TimelapseRecorder
import com.yongho.posephotobooth.vision.VisionEngine
import platform.UIKit.UIView
import platform.UIKit.UIViewController

/**
 * Swift가 카메라와 인식, 포즈 추천 모델 실행을 구현해서 넘긴다.
 * @param previewView AVCaptureVideoPreviewLayer를 가진 뷰. Compose 아래에 깔린다.
 */
fun MainViewController(
    vision: VisionEngine,
    capturer: IosPhotoCapturer,
    decoder: IosPhotoDecoder,
    timelapse: TimelapseRecorder,
    llm: IosTextGenerator,
    previewView: UIView,
): UIViewController {
    val storage = IosStorage()
    val deps = BoothDeps(
        vision = vision,
        capturer = IosPhotoCapturerAdapter(capturer),
        decoder = IosPhotoDecoderAdapter(decoder),
        storage = storage,
        timelapse = timelapse,
        llm = IosTextGeneratorAdapter(llm),
    )
    val controller = ComposeUIViewController {
        App(deps) { modifier ->
            UIKitView(
                factory = { previewView },
                modifier = modifier,
                properties = UIKitInteropProperties(isInteractive = false, isNativeAccessibilityEnabled = false),
            )
        }
    }
    storage.presenter = controller
    return controller
}

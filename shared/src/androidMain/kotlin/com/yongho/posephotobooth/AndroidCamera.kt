package com.yongho.posephotobooth

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.yongho.posephotobooth.model.CapturedPhoto
import com.yongho.posephotobooth.model.Gesture
import com.yongho.posephotobooth.model.GestureResult
import com.yongho.posephotobooth.model.Landmark
import com.yongho.posephotobooth.model.Person
import com.yongho.posephotobooth.model.VisionFrame
import com.yongho.posephotobooth.model.VisionMode
import com.yongho.posephotobooth.vision.PhotoCapturer
import com.yongho.posephotobooth.vision.VisionEngine
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * CameraX(Preview, ImageAnalysis, ImageCapture) + MediaPipe tasks-vision.
 *
 * MediaPipe는 VIDEO 모드로 분석 스레드에서 바로 돌린다. 포즈와 손동작 결과를 한 프레임으로 묶기 쉽고,
 * STRATEGY_KEEP_ONLY_LATEST라 밀린 프레임은 버려지므로 실시간으로 동작한다.
 * 분석 영상은 회전을 반영해 똑바로 세우고 좌우 반전은 하지 않는다(카메라 원본 기준).
 */
class AndroidCamera(private val context: Context) : VisionEngine, PhotoCapturer {

    val previewView: PreviewView = PreviewView(context).apply {
        scaleType = PreviewView.ScaleType.FILL_CENTER
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
    }

    /** 분석 프레임을 함께 받아 타임랩스를 만든다. */
    val timelapse = AndroidTimelapse()

    private val analysisExecutor = Executors.newSingleThreadExecutor()
    private val captureExecutor = Executors.newSingleThreadExecutor()

    @Volatile private var modes: Set<VisionMode> = emptySet()
    @Volatile private var onFrame: ((VisionFrame) -> Unit)? = null

    // 아래는 분석 스레드에서만 쓴다.
    private var pose: PoseLandmarker? = null
    private var gesture: GestureRecognizer? = null
    private var modelsFailed = false
    private var lastTimestamp = 0L

    private val ratio43 = AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY

    private val imageCapture = ImageCapture.Builder()
        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
        .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(ratio43).build())
        .build()

    /** 카메라 권한을 받은 뒤 부른다. */
    fun bind(lifecycleOwner: LifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder()
                .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(ratio43).build())
                .build()
            preview.setSurfaceProvider(previewView.surfaceProvider)
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setAspectRatioStrategy(ratio43)
                        .setResolutionStrategy(
                            ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
                        )
                        .build(),
                )
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
            analysis.setAnalyzer(analysisExecutor, ::analyze)
            provider.unbindAll()
            provider.bindToLifecycle(
                lifecycleOwner,
                CameraSelector.DEFAULT_FRONT_CAMERA,
                preview,
                analysis,
                imageCapture,
            )
        }, ContextCompat.getMainExecutor(context))
    }

    override fun start(modes: Set<VisionMode>, onFrame: (VisionFrame) -> Unit) {
        this.modes = modes
        this.onFrame = onFrame
    }

    override fun setModes(modes: Set<VisionMode>) {
        this.modes = modes
    }

    override fun stop() {
        onFrame = null
        analysisExecutor.execute {
            pose?.close()
            gesture?.close()
            pose = null
            gesture = null
        }
    }

    private fun analyze(proxy: ImageProxy) {
        try {
            // 비트맵 변환은 인식이나 타임랩스가 쓸 때만 한다.
            val bitmap by lazy { proxy.toBitmap().rotated(proxy.imageInfo.rotationDegrees) }
            if (timelapse.wantsFrame(SystemClock.uptimeMillis())) timelapse.append(bitmap)
            val callback = onFrame ?: return
            val m = modes
            if (m.isEmpty() || !ensureModels()) return
            val ts = maxOf(SystemClock.uptimeMillis(), lastTimestamp + 1)
            lastTimestamp = ts
            val image = BitmapImageBuilder(bitmap).build()

            val people = if (VisionMode.POSE in m) {
                pose?.detectForVideo(image, ts)?.landmarks().orEmpty().map { lms ->
                    Person(lms.map { Landmark(it.x(), it.y(), it.z(), it.visibility().orElse(0f)) })
                }
            } else {
                emptyList()
            }
            val hand = if (VisionMode.GESTURE in m) {
                gesture?.recognizeForVideo(image, ts)?.gestures().orEmpty()
                    .mapNotNull { it.firstOrNull() }
                    .maxByOrNull { it.score() }
                    ?.let { GestureResult(Gesture.fromMediaPipeLabel(it.categoryName()), it.score()) }
            } else {
                null
            }
            // TODO(2단계): VisionMode.FACE — ML Kit Face Detection의 smilingProbability
            callback(VisionFrame(people, hand, smile = null, timestampMs = ts, bitmap.width, bitmap.height))
        } catch (e: RuntimeException) {
            Log.w(TAG, "analyze failed", e)
        } finally {
            proxy.close()
        }
    }

    private fun ensureModels(): Boolean {
        if (pose != null && gesture != null) return true
        if (modelsFailed) return false
        return try {
            pose = PoseLandmarker.createFromOptions(
                context,
                PoseLandmarker.PoseLandmarkerOptions.builder()
                    .setBaseOptions(baseOptions(POSE_MODEL))
                    .setRunningMode(RunningMode.VIDEO)
                    .setNumPoses(MAX_PEOPLE)
                    .build(),
            )
            gesture = GestureRecognizer.createFromOptions(
                context,
                GestureRecognizer.GestureRecognizerOptions.builder()
                    .setBaseOptions(baseOptions(GESTURE_MODEL))
                    .setRunningMode(RunningMode.VIDEO)
                    .setNumHands(2)
                    .build(),
            )
            true
        } catch (e: RuntimeException) {
            Log.e(TAG, "MediaPipe model load failed", e)
            modelsFailed = true
            false
        }
    }

    private fun baseOptions(asset: String) =
        BaseOptions.builder().setModelAssetPath(asset).setDelegate(Delegate.CPU).build()

    override fun capture(onResult: (CapturedPhoto?) -> Unit) {
        imageCapture.takePicture(
            captureExecutor,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val started = SystemClock.uptimeMillis()
                    val photo = try {
                        val bitmap = image.toBitmap().rotated(image.imageInfo.rotationDegrees)
                        val out = ByteArrayOutputStream()
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                        Log.d(TAG, "capture ${bitmap.width}x${bitmap.height} encoded in ${SystemClock.uptimeMillis() - started}ms")
                        CapturedPhoto(out.toByteArray(), bitmap.width, bitmap.height)
                    } catch (e: RuntimeException) {
                        Log.e(TAG, "capture encode failed", e)
                        null
                    } finally {
                        image.close()
                    }
                    onResult(photo)
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e(TAG, "capture failed", exception)
                    onResult(null)
                }
            },
        )
    }

    private fun Bitmap.rotated(degrees: Int): Bitmap {
        if (degrees == 0) return this
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(this, 0, 0, width, height, matrix, true)
    }

    private companion object {
        const val TAG = "PoseBooth"
        const val POSE_MODEL = "pose_landmarker_lite.task"
        const val GESTURE_MODEL = "gesture_recognizer.task"
        const val MAX_PEOPLE = 4
    }
}

/** 카메라 프리뷰. PreviewView가 전면 카메라를 거울처럼 반전해서 보여 준다. */
@Composable
fun AndroidCameraPreview(camera: AndroidCamera, modifier: Modifier = Modifier) {
    AndroidView(factory = { camera.previewView }, modifier = modifier)
}

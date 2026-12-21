package com.yongho.posephotobooth.vision

import com.yongho.posephotobooth.model.CapturedPhoto
import com.yongho.posephotobooth.model.RgbaImage
import com.yongho.posephotobooth.model.VisionFrame
import com.yongho.posephotobooth.model.VisionMode

// Swift가 구현하는 인터페이스라 suspend 대신 콜백을 쓴다.

/**
 * 카메라 분석 프레임으로 인식을 돌린다.
 * onFrame은 아무 스레드에서나 불릴 수 있다.
 */
interface VisionEngine {
    fun start(modes: Set<VisionMode>, onFrame: (VisionFrame) -> Unit)
    fun setModes(modes: Set<VisionMode>)
    fun stop()
}

interface PhotoCapturer {
    /** 전면 카메라로 컬러 사진을 찍는다. 실패하면 null. */
    fun capture(onResult: (CapturedPhoto?) -> Unit)
}

interface PhotoDecoder {
    /** JPEG을 풀어 긴 변이 maxSide 이하가 되게 줄인 ARGB 배열로 돌려준다. */
    fun decode(jpeg: ByteArray, maxSide: Int): RgbaImage?

    /** ARGB 배열을 JPEG(quality 0~100)으로 만든다. QR로 받는 컬러 네컷에 쓴다. 실패하면 null. */
    fun encodeJpeg(image: RgbaImage, quality: Int): ByteArray?
}

/** 타임랩스 녹화 옵션. 분석 프레임에서 sampleIntervalMs마다 한 장씩 골라 fps로 이어 붙인다. */
data class TimelapseOptions(
    val sampleIntervalMs: Int = 500,
    val fps: Int = 15,
    /** 영상의 긴 변(px). 짧은 변은 카메라 비율을 따른다. */
    val maxSide: Int = 720,
    /** true면 프리뷰처럼 좌우 반전해서 녹화한다. */
    val mirror: Boolean = true,
    /** 이만큼 담으면 더 담지 않는다(부스가 멈춰도 끝없이 녹화하지 않게). 500ms 간격이면 5분. */
    val maxFrames: Int = 600,
)

/**
 * 촬영하는 모습을 타임랩스 MP4로 만든다. 프레임은 패드 안에만 둔다.
 * 카메라 분석 프레임을 쓰므로 플랫폼 카메라 쪽에서 구현한다.
 */
interface TimelapseRecorder {
    /** 녹화를 시작한다. 녹화 중이었으면 그것을 버리고 새로 시작한다. */
    fun start(path: String, options: TimelapseOptions)

    /** 녹화를 끝내고 파일을 마무리한다. 성공하면 path, 담긴 프레임이 없거나 실패하면 null. 아무 스레드에서나 불린다. */
    fun finish(onResult: (String?) -> Unit)

    /** 녹화를 버리고 파일을 지운다. */
    fun cancel()
}

/** 카메라가 없을 때(시뮬레이터, 테스트) 쓰는 빈 구현. */
object NoTimelapseRecorder : TimelapseRecorder {
    override fun start(path: String, options: TimelapseOptions) = Unit
    override fun finish(onResult: (String?) -> Unit) = onResult(null)
    override fun cancel() = Unit
}

/** 카메라가 없을 때(시뮬레이터, 테스트) 쓰는 빈 구현. */
object NoVisionEngine : VisionEngine {
    override fun start(modes: Set<VisionMode>, onFrame: (VisionFrame) -> Unit) = Unit
    override fun setModes(modes: Set<VisionMode>) = Unit
    override fun stop() = Unit
}

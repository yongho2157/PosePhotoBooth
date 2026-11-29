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
}

/** 카메라가 없을 때(시뮬레이터, 테스트) 쓰는 빈 구현. */
object NoVisionEngine : VisionEngine {
    override fun start(modes: Set<VisionMode>, onFrame: (VisionFrame) -> Unit) = Unit
    override fun setModes(modes: Set<VisionMode>) = Unit
    override fun stop() = Unit
}

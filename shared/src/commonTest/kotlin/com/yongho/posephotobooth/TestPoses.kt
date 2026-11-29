package com.yongho.posephotobooth

import com.yongho.posephotobooth.model.Gesture
import com.yongho.posephotobooth.model.GestureResult
import com.yongho.posephotobooth.model.Landmark
import com.yongho.posephotobooth.model.Person
import com.yongho.posephotobooth.model.PoseIndex
import com.yongho.posephotobooth.model.VisionFrame

/**
 * 테스트용 가짜 관절 데이터. 좌표는 카메라 원본 기준(y는 아래로 커짐).
 * MediaPipe의 "왼쪽" 관절(11, 13, 15)은 사람의 왼쪽이라 원본 영상에서는 x가 더 크다.
 */
object TestPoses {

    fun person(
        centerX: Float = 0.5f,
        shoulderWidth: Float = 0.2f,
        joints: Map<Int, Pair<Float, Float>> = emptyMap(),
        visibility: Float = 0.9f,
    ): Person {
        val half = shoulderWidth / 2
        val base = mutableMapOf(
            PoseIndex.NOSE to (centerX to 0.30f),
            PoseIndex.LEFT_SHOULDER to (centerX + half to 0.50f),
            PoseIndex.RIGHT_SHOULDER to (centerX - half to 0.50f),
            PoseIndex.LEFT_ELBOW to (centerX + half * 1.2f to 0.65f),
            PoseIndex.RIGHT_ELBOW to (centerX - half * 1.2f to 0.65f),
            PoseIndex.LEFT_WRIST to (centerX + half * 1.2f to 0.80f),
            PoseIndex.RIGHT_WRIST to (centerX - half * 1.2f to 0.80f),
        )
        base.putAll(joints)
        return Person(
            List(PoseIndex.COUNT) { i ->
                val (x, y) = base[i] ?: (centerX to 0.9f)
                Landmark(x, y, 0f, visibility)
            },
        )
    }

    /** 만세: 손목은 코보다 위, 팔꿈치는 어깨보다 위. */
    fun manse(centerX: Float = 0.5f, w: Float = 0.2f) = person(
        centerX, w,
        mapOf(
            PoseIndex.LEFT_ELBOW to (centerX + w * 0.7f to 0.38f),
            PoseIndex.RIGHT_ELBOW to (centerX - w * 0.7f to 0.38f),
            PoseIndex.LEFT_WRIST to (centerX + w * 0.8f to 0.15f),
            PoseIndex.RIGHT_WRIST to (centerX - w * 0.8f to 0.15f),
        ),
    )

    /** 머리 위 하트: 손목은 코보다 위에서 모이고, 팔꿈치는 어깨보다 바깥. */
    fun heart(centerX: Float = 0.5f, w: Float = 0.2f) = person(
        centerX, w,
        mapOf(
            PoseIndex.LEFT_ELBOW to (centerX + w * 0.8f to 0.30f),
            PoseIndex.RIGHT_ELBOW to (centerX - w * 0.8f to 0.30f),
            PoseIndex.LEFT_WRIST to (centerX + w * 0.1f to 0.12f),
            PoseIndex.RIGHT_WRIST to (centerX - w * 0.1f to 0.12f),
        ),
    )

    fun frame(vararg people: Person, gesture: GestureResult? = null, ts: Long = 0L) =
        VisionFrame(people.toList(), gesture, null, ts, imageWidth = 640, imageHeight = 480)

    fun gesture(g: Gesture, score: Float = 0.9f) = GestureResult(g, score)
}

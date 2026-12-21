package com.yongho.posephotobooth.model

/**
 * MediaPipe 정규화 좌표. x, y는 0~1이고 y는 아래로 갈수록 커진다.
 * 좌표는 항상 카메라가 본 그대로(좌우 반전 안 함)의 기준이다. 화면에 그릴 때만 반전한다.
 */
data class Landmark(val x: Float, val y: Float, val z: Float, val visibility: Float)

/** 한 사람의 관절 33개. */
data class Person(val landmarks: List<Landmark>) {
    /** 어깨너비(정규화 x 기준). 관절이 모자라면 0. */
    val shoulderWidth: Float
        get() = if (landmarks.size > PoseIndex.RIGHT_SHOULDER) {
            kotlin.math.abs(landmarks[PoseIndex.LEFT_SHOULDER].x - landmarks[PoseIndex.RIGHT_SHOULDER].x)
        } else {
            0f
        }
}

/** MediaPipe Pose 관절 번호 중 판정에 쓰는 것. */
object PoseIndex {
    const val NOSE = 0
    const val LEFT_SHOULDER = 11
    const val RIGHT_SHOULDER = 12
    const val LEFT_ELBOW = 13
    const val RIGHT_ELBOW = 14
    const val LEFT_WRIST = 15
    const val RIGHT_WRIST = 16
    const val LEFT_INDEX = 19
    const val RIGHT_INDEX = 20
    const val COUNT = 33

    /** 디버그 오버레이에 그릴 뼈대 연결선. */
    val CONNECTIONS: List<Pair<Int, Int>> = listOf(
        0 to 1, 1 to 2, 2 to 3, 3 to 7, 0 to 4, 4 to 5, 5 to 6, 6 to 8, 9 to 10,
        11 to 12, 11 to 13, 13 to 15, 15 to 17, 15 to 19, 15 to 21, 17 to 19,
        12 to 14, 14 to 16, 16 to 18, 16 to 20, 16 to 22, 18 to 20,
        11 to 23, 12 to 24, 23 to 24, 23 to 25, 24 to 26, 25 to 27, 26 to 28,
        27 to 29, 28 to 30, 29 to 31, 30 to 32, 27 to 31, 28 to 32,
    )
}

/** BLE RESULT의 gesture 바이트 값과 같다. */
enum class Gesture(val code: Int) {
    NONE(0),
    THUMB_UP(1),
    OPEN_PALM(2),
    VICTORY(3),
    ;

    companion object {
        /** MediaPipe Gesture Recognizer 기본 모델의 카테고리 이름을 바꾼다. 모르는 이름은 NONE. */
        fun fromMediaPipeLabel(label: String?): Gesture = when (label) {
            "Thumb_Up" -> THUMB_UP
            "Open_Palm" -> OPEN_PALM
            "Victory" -> VICTORY
            else -> NONE
        }

        fun fromCode(code: Int): Gesture = entries.firstOrNull { it.code == code } ?: NONE
    }
}

data class GestureResult(val category: Gesture, val score: Float)

/**
 * 한 번의 인식 결과.
 * imageWidth, imageHeight는 인식에 쓴 영상 크기(회전 반영 뒤)다. 오버레이를 프리뷰에 맞출 때 쓴다.
 */
data class VisionFrame(
    val people: List<Person>,
    val gesture: GestureResult?,
    val smile: Float?,
    val timestampMs: Long,
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
) {
    companion object {
        val EMPTY = VisionFrame(emptyList(), null, null, 0L)
    }
}

enum class VisionMode { POSE, GESTURE, FACE }

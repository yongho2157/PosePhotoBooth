package com.yongho.posephotobooth.model

/** 부스 진행 상태. id는 BLE STATE 명령 값과 같다. */
enum class BoothState(val id: Int) {
    IDLE(0),
    GUIDE(1),
    MISSION(2),
    COUNTDOWN(3),
    CAPTURE(4),
    REVIEW(5),
    PRINTING(6),
    DONE(7),
    ERROR(8),
    ;

    companion object {
        fun fromId(id: Int): BoothState? = entries.firstOrNull { it.id == id }
    }
}

/**
 * 포즈 미션. id는 BLE MISSION 명령과 RESULT의 missionId 값과 같다.
 * 2번(머리 위 하트)은 인식이 불안정해서 뺐다. ESP32와 맞춘 번호를 유지하려고 2는 비워 둔다.
 */
enum class Mission(val id: Int, val title: String, val hint: String) {
    MANSE(1, "만세!", "두 팔을 머리 위로 쭉 뻗어 주세요"),
    VICTORY(3, "브이", "손가락으로 브이를 해 주세요"),
    SMILE(4, "활짝 웃기", "활짝 웃어 주세요"),
    ;

    companion object {
        fun fromId(id: Int): Mission? = entries.firstOrNull { it.id == id }
    }
}

/**
 * 설 자리 안내. code는 BLE RESULT의 guide 값과 같다.
 * LEFT/RIGHT는 사용자가 움직일 방향이다(사용자 기준 = 거울처럼 보이는 화면 기준).
 */
enum class Guide(val code: Int, val message: String) {
    OK(0, "좋아요!"),
    BACK(1, "한 걸음 뒤로"),
    FORWARD(2, "한 걸음 앞으로"),
    LEFT(3, "왼쪽으로 조금"),
    RIGHT(4, "오른쪽으로 조금"),
    NO_PERSON(5, ""),
    ;

    companion object {
        fun fromCode(code: Int): Guide = entries.firstOrNull { it.code == code } ?: NO_PERSON
    }
}

/**
 * 미션 판정 결과. evaluated가 false면 관절이 안 보여서 판정하지 못한 것이다.
 * detail은 조건별 통과 여부와 측정값이다(디버그 오버레이와 로그에서 문턱값을 맞출 때 본다).
 */
data class Judgement(val match: Boolean, val score: Int, val evaluated: Boolean, val detail: String = "") {
    companion object {
        val NOT_EVALUATED = Judgement(match = false, score = 0, evaluated = false)
    }
}

/** REVIEW 화면 손동작 판정. */
enum class ReviewDecision { NONE, PRINT, RETAKE }

/** 촬영한 컬러 사진(JPEG). 카메라가 본 그대로이며 좌우 반전하지 않은 상태다. */
class CapturedPhoto(val jpeg: ByteArray, val width: Int, val height: Int)

/** ARGB(0xAARRGGBB) 픽셀 배열. */
class RgbaImage(val width: Int, val height: Int, val pixels: IntArray) {
    init {
        require(pixels.size == width * height) { "pixels.size=${pixels.size}, expected ${width * height}" }
    }

    /** 긴 변이 maxSide 이하가 되게 가장 가까운 점으로 줄인다(화면 미리보기용). */
    fun scaledDown(maxSide: Int): RgbaImage {
        val longSide = maxOf(width, height)
        if (longSide <= maxSide) return this
        val w = (width.toLong() * maxSide / longSide).toInt().coerceAtLeast(1)
        val h = (height.toLong() * maxSide / longSide).toInt().coerceAtLeast(1)
        val out = IntArray(w * h) { i -> pixels[(i / w) * height / h * width + (i % w) * width / w] }
        return RgbaImage(w, h, out)
    }
}

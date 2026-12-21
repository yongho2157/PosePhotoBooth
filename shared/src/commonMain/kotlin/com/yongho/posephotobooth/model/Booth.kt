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

/** 미션을 고르는 인원 묶음. 자리 안내 동안 센 참여자 수로 정한다. */
enum class PeopleGroup(val label: String, val minPeople: Int) {
    SOLO("혼자", 1),
    DUO("둘이", 2),
    GROUP("여럿이", 3),
    ;

    companion object {
        /** 0명(아직 못 셈)은 혼자로 본다. */
        fun of(people: Int): PeopleGroup = when {
            people >= 3 -> GROUP
            people == 2 -> DUO
            else -> SOLO
        }
    }
}

/**
 * 포즈 미션. id는 BLE MISSION 명령과 RESULT의 missionId 값과 같다.
 * 2번(머리 위 하트)과 8번(팔짱)은 인식이 불안정해서 뺐다. ESP32와 맞춘 번호를 유지하려고 비워 둔다.
 * 5·6·11·13번은 친구끼리 하기 부담스러운 포즈(꽃받침, 주먹 볼콕, 반쪽 하트, 볼 맞대기)를 간단한 포즈로 바꾼 것이다.
 * ESP32는 번호만 고르므로 펌웨어는 그대로 두고 번호를 이어 쓴다.
 * 혼자 1~9, 둘이 10~19, 여럿이 20~29.
 *
 * @param inRandomPool false면 무작위로 고르지 않는다(인식이 아직 없는 미션). 고정하면 고를 수 있다.
 */
enum class Mission(
    val id: Int,
    val group: PeopleGroup,
    val title: String,
    val hint: String,
    val inRandomPool: Boolean = true,
) {
    MANSE(1, PeopleGroup.SOLO, "만세!", "두 팔을 머리 위로 쭉 뻗어 주세요"),
    VICTORY(3, PeopleGroup.SOLO, "브이", "손가락으로 브이를 해 주세요"),
    SMILE(4, PeopleGroup.SOLO, "활짝 웃기", "활짝 웃어 주세요", inRandomPool = false),
    THUMBS_UP(5, PeopleGroup.SOLO, "엄지 척", "엄지를 척 들어 주세요"),
    HELLO(6, PeopleGroup.SOLO, "손 인사", "한 손을 얼굴 옆으로 들어 안녕~"),
    COVER_MOUTH(7, PeopleGroup.SOLO, "입 가리기", "한 손으로 입을 살짝 가려 주세요"),

    DUO_MANSE(10, PeopleGroup.DUO, "같이 만세!", "둘 다 두 팔을 머리 위로 쭉!"),
    HIGH_FIVE(11, PeopleGroup.DUO, "하이파이브", "안쪽 손을 들어 손바닥을 마주쳐요"),
    SHOULDER_HUG(12, PeopleGroup.DUO, "어깨동무", "옆 사람 어깨에 팔을 둘러요"),
    SIT_STAND(13, PeopleGroup.DUO, "앉고 서고", "한 명은 서고, 한 명은 살짝 앉아요"),
    MIRROR(14, PeopleGroup.DUO, "거울 포즈", "둘 다 바깥쪽 팔만 위로 쭉!"),

    ALL_MANSE(20, PeopleGroup.GROUP, "다같이 만세!", "모두 두 팔을 머리 위로 쭉!"),
    ONE_MANSE(21, PeopleGroup.GROUP, "한 명만 만세", "딱 한 명만 만세, 나머지는 팔을 내려요"),
    WAVE(22, PeopleGroup.GROUP, "파도 타기", "한 명은 서고 옆 사람은 앉고, 번갈아 가며!"),
    POINT_CENTER(23, PeopleGroup.GROUP, "가운데 가리키기", "양 끝 사람이 팔을 뻗어 가운데를 가리켜요"),
    ;

    companion object {
        fun fromId(id: Int): Mission? = entries.firstOrNull { it.id == id }

        /** 이 인원수일 때 무작위로 고를 수 있는 미션. */
        fun randomPool(people: Int): List<Mission> {
            val group = PeopleGroup.of(people)
            return entries.filter { it.group == group && it.inRandomPool }
        }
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

package com.yongho.posephotobooth.model

/**
 * 판정 문턱값. 모든 문턱값은 여기 한곳에 모으고 설정 화면에서 바꾼다.
 * 기본값은 지시서 5장의 초기값이며 현장에서 조정한다.
 */
data class Thresholds(
    /** 쓰는 관절의 visibility가 이 값보다 작으면 판정하지 않는다. */
    val minVisibility: Float = 0.5f,
    /** Victory, Thumb_Up, Open_Palm 점수 문턱값. */
    val minGestureScore: Float = 0.6f,
    /** 웃음 확률 문턱값(2단계). */
    val minSmile: Float = 0.8f,
    /** 머리 위 하트: 두 손목 사이 거리 < 어깨너비 × 이 값. */
    val heartWristRatio: Float = 0.5f,
    /** 어깨너비가 이보다 크면 "한 걸음 뒤로". */
    val guideTooClose: Float = 0.30f,
    /** 어깨너비가 이보다 작으면 "한 걸음 앞으로". */
    val guideTooFar: Float = 0.15f,
    /** 어깨 중심 x(카메라 원본 기준)가 이보다 작으면 "왼쪽으로 조금". */
    val guideLeftEdge: Float = 0.40f,
    /** 어깨 중심 x(카메라 원본 기준)가 이보다 크면 "오른쪽으로 조금". */
    val guideRightEdge: Float = 0.60f,
)

/** BLE CONFIG 6바이트와 같은 실험 조건. */
data class BoothConfig(
    val holdRule: Boolean = true,
    val guideOn: Boolean = true,
    val ledOn: Boolean = true,
    /** 0 = 무작위, 1~4 = 해당 미션 고정. */
    val missionMode: Int = 0,
    val windowN: Int = 10,
    val needK: Int = 8,
)

enum class DitherMode(val label: String) {
    FLOYD_STEINBERG("오차 확산"),
    BAYER_8X8("순서 디더링"),
}

/** 출력 이미지 보정 값. */
data class EncodeOptions(
    val dither: DitherMode = DitherMode.FLOYD_STEINBERG,
    /** -1 ~ 1. 0이면 그대로. */
    val brightness: Float = 0f,
    /** 0.5 ~ 2. 1이면 그대로. */
    val contrast: Float = 1f,
    /** 1보다 크면 중간 톤이 밝아진다. 감열지는 어둡게 나오기 쉬워 기본을 조금 밝게 둔다. */
    val gamma: Float = 1.2f,
    /** true면 좌우 반전해서 출력(프리뷰와 같게). */
    val mirror: Boolean = true,
)

/** 운영자 설정 전체. */
data class AppSettings(
    val mockMode: Boolean = true,
    /** Mock 모드에서 인식 결과와 상관없이 판정을 성공으로 본다(카메라 없는 시뮬레이터 시험용). */
    val mockAutoPass: Boolean = false,
    val debugOverlay: Boolean = true,
    /** 켜면 RESULT를 10Hz 전부 기록한다. 끄면 값이 바뀔 때만 기록한다. */
    val logAllResults: Boolean = false,
    val encode: EncodeOptions = EncodeOptions(),
    val thresholds: Thresholds = Thresholds(),
    val config: BoothConfig = BoothConfig(),
)

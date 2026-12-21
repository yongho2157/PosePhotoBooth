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
    /** 어깨너비가 이보다 크면 "한 걸음 뒤로". */
    val guideTooClose: Float = 0.30f,
    /** 어깨너비가 이보다 작으면 "한 걸음 앞으로". */
    val guideTooFar: Float = 0.15f,
    /** 어깨 중심 x(카메라 원본 기준)가 이보다 작으면 "왼쪽으로 조금". */
    val guideLeftEdge: Float = 0.40f,
    /** 어깨 중심 x(카메라 원본 기준)가 이보다 크면 "오른쪽으로 조금". */
    val guideRightEdge: Float = 0.60f,
    /**
     * 손 인사·입 가리기·2인·단체 포즈의 거리 기준을 한꺼번에 늘리거나 줄인다. 1보다 크면 판정이 너그러워진다.
     * 포즈마다 기준이 여러 개라 현장에서는 이 값 하나로 맞춘다.
     */
    val poseTolerance: Float = 1f,
    /** 어깨너비가 가장 큰 사람의 이 비율보다 작게 보이면 지나가는 사람으로 보고 인원수에서 뺀다. */
    val participantRatio: Float = 0.5f,
)

/** BLE CONFIG 6바이트와 같은 실험 조건. */
data class BoothConfig(
    val holdRule: Boolean = true,
    val guideOn: Boolean = true,
    val ledOn: Boolean = true,
    /** 0 = 인원수에 맞춰 무작위, 그 밖의 값 = 해당 id의 미션 고정. */
    val missionMode: Int = 0,
    val windowN: Int = 10,
    val needK: Int = 8,
)

/** 컷마다 미션을 누가 고르는가. */
enum class RecommendMode(val label: String) {
    /** ESP32가 인원수에 맞는 묶음에서 무작위로 고른다(처음부터 있던 방식). */
    RANDOM("무작위"),

    /** 패드가 서 있는 모습을 보고 골라 ESP32에 알려 준다(recommend/LiveRecommender). */
    LIVE("상황 추천"),
}

enum class DitherMode(val label: String) {
    FLOYD_STEINBERG("오차 확산"),
    BAYER_8X8("순서 디더링"),
}

/**
 * 컬러 네컷(QR로 받는 이미지와 화면 미리보기)의 프레임. 흑백 인쇄는 프레임과 상관없이 같은 배치(세로 스트립)다.
 * 와이드 프레임은 판 크기와 컷 배치가 다르다(FrameLayout).
 */
enum class StripFrame(val label: String) {
    /** 사진 배경색을 따라가는 단색 바탕, 네모난 컷. */
    COLORED("컬러드"),

    /** 분홍 파스텔 바탕, 흰 테두리를 두른 둥근 컷, 구름·별 장식. */
    CLOUD("구름 파스텔"),

    /** 흰 바탕 아래 연둣빛 언덕, 짙은 테두리 컷, 흰 꽃·풀·초코 하트 장식. */
    MEADOW("초코 들판"),

    /** 짙은 초록 바탕, 크림색 테두리 둥근 컷, 꼬마전구·눈 덮인 나무·호랑가시·눈 더미 장식. */
    CHRISTMAS("크리스마스"),

    /** 가로 4×6 판. 검은 바탕, 왼쪽에 큰 컷 하나와 오른쪽에 작은 컷 셋. */
    WIDE_BIG("와이드 빅컷"),

    /** 가로 4×6 판. 흰 바탕, 2×2로 놓은 네 컷. */
    WIDE_GRID("와이드 2×2"),

    /**
     * 직접 넣은 투명 PNG(frame.png)를 사진 위에 덮는다(docs/custom-frame.md).
     * 파일이 없으면 컬러드로 그린다.
     */
    OVERLAY("PNG 프레임"),
    ;

    companion object {
        /** 손님이 고를 수 있는 프레임. PNG 프레임은 파일을 읽었을 때만 넣는다. */
        fun available(hasOverlay: Boolean): List<StripFrame> = entries.filter { it != OVERLAY || hasOverlay }
    }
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
    val frame: StripFrame = StripFrame.COLORED,
    val thresholds: Thresholds = Thresholds(),
    val config: BoothConfig = BoothConfig(),
    val cloud: CloudSettings = CloudSettings(),
    /** 미션 고르는 방식. 운영자가 미션을 고정(config.missionMode)해 두면 그쪽이 먼저다. */
    val recommend: RecommendMode = RecommendMode.LIVE,
)

/**
 * 사진·타임랩스를 올릴 Supabase Storage와 QR이 가리킬 다운로드 페이지. 9조 부스 값이 기본으로 들어 있다.
 * 키는 공개용(publishable) 키라 앱에 넣어도 된다. 버킷 정책상 sessions/ 아래에 올리기만 되고
 * 목록 보기·덮어쓰기·지우기는 막혀 있다(docs/supabase-setup.sql). 설정 화면에서 바꿀 수 있다.
 */
data class CloudSettings(
    /** 9조 부스의 Supabase 프로젝트. */
    val supabaseUrl: String = DEFAULT_SUPABASE_URL,
    /** 프로젝트의 공개용 키(publishable 또는 anon). service_role·secret 키는 절대 넣지 않는다. */
    val anonKey: String = DEFAULT_PUBLISHABLE_KEY,
    val bucket: String = "booth",
    /** QR이 여는 다운로드 페이지(공개 저장소 yongho2157/posebooth-download의 GitHub Pages). */
    val pageUrl: String = DEFAULT_PAGE_URL,
) {
    val isConfigured: Boolean
        get() = effectiveSupabaseUrl.startsWith("https://") && anonKey.isNotBlank() && bucket.isNotBlank()

    /**
     * 올릴 때 쓰는 Supabase API 주소. 대시보드 주소(https://supabase.com/dashboard/project/<ref>)를 넣었으면
     * API 주소(https://<ref>.supabase.co)로 바꾼다. 끝의 /는 뗀다.
     */
    val effectiveSupabaseUrl: String
        get() {
            val u = supabaseUrl.trim().trimEnd('/')
            val ref = DASHBOARD_PROJECT.find(u)?.groupValues?.get(1)
            return if (ref != null) "https://$ref.supabase.co" else u
        }

    /** 다운로드 페이지 칸의 값을 쓸 수 없다(비었거나 https가 아니거나, 페이지가 아니라 Supabase 주소). */
    val pageUrlInvalid: Boolean
        get() {
            val p = pageUrl.trim()
            return !p.startsWith("https://") || "supabase.co" in p || "supabase.com" in p
        }

    /**
     * QR이 실제로 여는 페이지. 다운로드 페이지 칸에 Supabase 주소를 넣으면 QR이 Supabase를 열어
     * {"error":"requested path is invalid"}만 보이므로, 그런 값은 무시하고 기본 페이지를 쓴다.
     */
    val effectivePageUrl: String
        get() = if (pageUrlInvalid) DEFAULT_PAGE_URL else pageUrl.trim()

    /** QR에 넣을 주소. */
    fun downloadUrl(shareId: String): String {
        val base = effectivePageUrl
        return base + (if ('?' in base) "&" else "?") + "id=" + shareId
    }

    companion object {
        const val DEFAULT_SUPABASE_URL = "https://wcbhznmwzpmyhvnqozxc.supabase.co"
        const val DEFAULT_PUBLISHABLE_KEY = "sb_publishable_gaF87xVpytElKOnolmuPZA_2-J9H118"
        const val DEFAULT_PAGE_URL = "https://yongho2157.github.io/posebooth-download/"
        private val DASHBOARD_PROJECT = Regex("""supabase\.com/dashboard/project/([a-z0-9]+)""")
    }
}

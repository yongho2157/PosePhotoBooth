package com.yongho.posephotobooth.recommend

import com.yongho.posephotobooth.model.Mission
import com.yongho.posephotobooth.model.PeopleGroup
import com.yongho.posephotobooth.model.PoseIndex
import com.yongho.posephotobooth.model.Thresholds
import com.yongho.posephotobooth.model.VisionFrame
import com.yongho.posephotobooth.vision.centerX
import com.yongho.posephotobooth.vision.participants
import kotlin.math.abs

/**
 * 추천 모델에 넘기는 "지금 서 있는 모습" 요약. 영상이나 관절 좌표는 넘기지 않고 이 숫자들만 쓴다.
 * 간격과 키 차이는 어깨너비를 1로 본 배수라 카메라와의 거리와 상관없이 비교할 수 있다.
 */
data class PoseContext(
    val people: Int,
    /** 옆 사람과의 어깨 중심 간격 중 가장 큰 값(어깨너비 배수). 혼자면 null. */
    val spacing: Float?,
    /** 코가 가장 높은 사람과 가장 낮은 사람의 높이 차이(어깨너비 배수). 혼자면 null. */
    val heightDiff: Float?,
    /** 가장 크게 보이는 사람의 어깨너비(화면 폭 대비 0~1). 클수록 카메라에 가깝다. */
    val size: Float,
    /** 머리 위 여백: 가장 높은 코의 y(0 = 화면 맨 위). 작으면 팔을 들 자리가 없다. */
    val headroom: Float,
    /** 이번 판에 이미 낸 미션. */
    val used: List<Mission> = emptyList(),
) {
    val group: PeopleGroup get() = PeopleGroup.of(people)

    /** 지금 추천할 수 있는 미션: 인원 묶음의 무작위 대상에서 이미 낸 것을 뺀다. 다 냈으면 처음부터 다시 고른다. */
    val candidates: List<Mission>
        get() {
            val pool = Mission.randomPool(people)
            return pool.filter { it !in used }.ifEmpty { pool }
        }

    companion object {
        /** 아무도 안 보일 때. 혼자 묶음에서 고르게 된다(ESP32의 인원 0명 규칙과 같다). */
        val EMPTY = PoseContext(people = 0, spacing = null, heightDiff = null, size = 0f, headroom = 1f)

        fun from(frame: VisionFrame, t: Thresholds = Thresholds(), used: List<Mission> = emptyList()): PoseContext {
            val people = frame.participants(t)
            if (people.isEmpty()) return EMPTY.copy(used = used)
            val widths = people.map { it.shoulderWidth }
            val unit = widths.average().toFloat().coerceAtLeast(0.01f)
            val noses = people.map { it.landmarks[PoseIndex.NOSE].y }
            // participants는 왼쪽부터 정렬돼 있어 이웃끼리의 간격만 보면 된다.
            val spacing = people.zipWithNext { a, b -> abs(b.centerX - a.centerX) / unit }.maxOrNull()
            val heightDiff = if (people.size >= 2) (noses.max() - noses.min()) / unit else null
            return PoseContext(people.size, spacing, heightDiff, widths.max(), noses.min(), used)
        }
    }
}

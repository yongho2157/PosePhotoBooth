package com.yongho.posephotobooth.booth

import com.yongho.posephotobooth.model.BoothState
import com.yongho.posephotobooth.model.Mission
import com.yongho.posephotobooth.model.VisionMode

/** 연산을 아끼려고 상태별로 필요한 인식만 켠다. */
object VisionModes {

    fun forState(state: BoothState, mission: Mission?, debugOverlay: Boolean): Set<VisionMode> = when (state) {
        BoothState.GUIDE -> setOf(VisionMode.POSE)
        BoothState.MISSION, BoothState.COUNTDOWN, BoothState.CAPTURE -> forMission(mission)
        BoothState.REVIEW -> setOf(VisionMode.GESTURE)
        // 대기 화면에서는 인식을 끈다. 디버그 오버레이를 켜면 관절을 보려고 포즈만 켠다.
        BoothState.IDLE -> if (debugOverlay) setOf(VisionMode.POSE) else emptySet()
        BoothState.PRINTING, BoothState.DONE, BoothState.ERROR -> emptySet()
    }

    fun forMission(mission: Mission?): Set<VisionMode> = when (mission) {
        Mission.VICTORY, Mission.THUMBS_UP -> setOf(VisionMode.GESTURE)
        Mission.SMILE -> setOf(VisionMode.FACE)
        // 나머지는 모두 몸 관절로 판정한다.
        else -> setOf(VisionMode.POSE)
    }
}

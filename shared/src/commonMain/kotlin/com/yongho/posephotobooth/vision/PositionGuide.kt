package com.yongho.posephotobooth.vision

import com.yongho.posephotobooth.model.Guide
import com.yongho.posephotobooth.model.PoseIndex
import com.yongho.posephotobooth.model.Thresholds
import com.yongho.posephotobooth.model.VisionFrame
import kotlin.math.abs

/**
 * 설 자리 안내.
 *
 * 좌우 기준: 카메라 원본 영상에서 사람이 왼쪽(x가 작음)에 있으면, 그 사람은 자기 오른쪽으로 치우쳐 서 있다.
 * 거울처럼 반전된 화면에서는 오른쪽에 보인다. 이때 안내는 "왼쪽으로 조금"(LEFT)이고,
 * 사용자가 보는 화면에서도 왼쪽으로 움직이면 가운데로 온다. 그래서 LEFT/RIGHT는 사용자가 움직일 방향이다.
 */
object PositionGuide {

    /**
     * @param mirrored frame 좌표가 이미 좌우 반전(화면 기준)돼 있으면 true.
     *   이 앱의 VisionEngine은 카메라 원본 좌표를 주므로 보통 false다.
     */
    fun guide(frame: VisionFrame, mirrored: Boolean, t: Thresholds = Thresholds()): Guide {
        val person = frame.primaryPerson() ?: return Guide.NO_PERSON
        val ls = person.landmarks[PoseIndex.LEFT_SHOULDER]
        val rs = person.landmarks[PoseIndex.RIGHT_SHOULDER]
        if (ls.visibility < t.minVisibility || rs.visibility < t.minVisibility) return Guide.NO_PERSON

        val width = abs(ls.x - rs.x)
        val center = (ls.x + rs.x) / 2f
        val rawCenter = if (mirrored) 1f - center else center
        return when {
            width > t.guideTooClose -> Guide.BACK
            width < t.guideTooFar -> Guide.FORWARD
            rawCenter < t.guideLeftEdge -> Guide.LEFT
            rawCenter > t.guideRightEdge -> Guide.RIGHT
            else -> Guide.OK
        }
    }
}

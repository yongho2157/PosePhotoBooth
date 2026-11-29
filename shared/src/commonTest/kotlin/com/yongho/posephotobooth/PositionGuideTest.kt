package com.yongho.posephotobooth

import com.yongho.posephotobooth.TestPoses.frame
import com.yongho.posephotobooth.TestPoses.person
import com.yongho.posephotobooth.model.Guide
import com.yongho.posephotobooth.vision.PositionGuide
import kotlin.test.Test
import kotlin.test.assertEquals

class PositionGuideTest {

    private fun guide(centerX: Float, w: Float, mirrored: Boolean = false) =
        PositionGuide.guide(frame(person(centerX, w)), mirrored)

    @Test
    fun ok() = assertEquals(Guide.OK, guide(0.5f, 0.2f))

    @Test
    fun tooClose() = assertEquals(Guide.BACK, guide(0.5f, 0.35f))

    @Test
    fun tooFar() = assertEquals(Guide.FORWARD, guide(0.5f, 0.1f))

    /** 원본 영상 왼쪽 = 사용자 기준 오른쪽에 서 있음 → 왼쪽으로 움직여야 한다. */
    @Test
    fun leftInCameraImageMeansMoveLeft() = assertEquals(Guide.LEFT, guide(0.3f, 0.2f))

    @Test
    fun rightInCameraImageMeansMoveRight() = assertEquals(Guide.RIGHT, guide(0.7f, 0.2f))

    /** 이미 화면 기준으로 반전된 좌표라면 반대로 계산해야 같은 사람에게 같은 안내가 나온다. */
    @Test
    fun mirroredCoordinates() {
        assertEquals(Guide.LEFT, guide(0.7f, 0.2f, mirrored = true))
        assertEquals(Guide.RIGHT, guide(0.3f, 0.2f, mirrored = true))
    }

    /** 거리 안내가 좌우 안내보다 먼저다. */
    @Test
    fun distanceComesFirst() = assertEquals(Guide.BACK, guide(0.2f, 0.4f))

    @Test
    fun noPerson() = assertEquals(Guide.NO_PERSON, PositionGuide.guide(frame(), mirrored = false))

    @Test
    fun invisibleShoulders() =
        assertEquals(Guide.NO_PERSON, PositionGuide.guide(frame(person(visibility = 0.2f)), mirrored = false))
}

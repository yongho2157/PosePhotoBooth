package com.yongho.posephotobooth.ble

import com.yongho.posephotobooth.model.BoothConfig
import com.yongho.posephotobooth.photo.PrintImage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

enum class LinkState(val label: String) {
    DISCONNECTED("연결 끊김"),
    SCANNING("찾는 중"),
    CONNECTING("연결 중"),
    CONNECTED("연결됨"),
}

/** ESP32와 주고받는 통로. 실제(Kable)와 Mock 두 가지가 있다. */
interface BoothLink {
    val linkState: StateFlow<LinkState>
    val commands: Flow<BoothCommand>

    /** 연결을 시작한다. 끊기면 알아서 다시 연결한다. */
    suspend fun connect()
    suspend fun sendResult(packet: ResultPacket)

    /**
     * 출력 이미지를 보내고 PHOTO_RESULT를 기다린다. 실패면 한 번 다시 보낸다.
     * @return ESP32가 OK로 답하면 true.
     */
    suspend fun sendPhoto(image: PrintImage, jobId: Int, onProgress: (Float) -> Unit): Boolean
    suspend fun sendConfig(config: BoothConfig)
    suspend fun disconnect()
}

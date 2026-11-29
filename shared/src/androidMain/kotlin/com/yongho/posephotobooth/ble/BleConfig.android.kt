package com.yongho.posephotobooth.ble

import com.juul.kable.PeripheralBuilder

/**
 * MTU 247을 요청한다(DATA 240바이트 + 헤더 4바이트 + ATT 헤더 3바이트).
 * Android 14부터는 값과 상관없이 517을 요청하고, 실제 값은 ESP32와 협상해서 정해진다.
 */
internal actual fun PeripheralBuilder.configurePlatform() {
    mtu = 247
}

internal actual val fallbackPhotoPayload: Int = Protocol.PHOTO_MAX_PAYLOAD

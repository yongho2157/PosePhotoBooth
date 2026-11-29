package com.yongho.posephotobooth.ble

import com.juul.kable.PeripheralBuilder

/** iOS는 앱이 MTU를 정할 수 없다. */
internal actual fun PeripheralBuilder.configurePlatform() = Unit

internal actual val fallbackPhotoPayload: Int = 160

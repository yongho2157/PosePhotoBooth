package com.yongho.posephotobooth.ble

/**
 * ESP32가 PHOTO 프레임을 받아 확인하는 과정을 흉내 낸다(6.3절).
 * MockBoothLink와 테스트에서 쓰고, 펌웨어 구현의 참고용이기도 하다.
 */
class PhotoReceiver {
    private var start: PhotoFrame.Start? = null
    private var buffer = ByteArray(0)
    private var received = 0
    private var nextIndex = 0
    private var outOfOrder = false

    val width: Int get() = start?.width ?: 0
    val height: Int get() = start?.height ?: 0

    /** 받은 이미지 데이터(END에서 OK가 난 뒤 유효). */
    fun data(): ByteArray = buffer.copyOf(received)

    /** 프레임 하나를 받는다. END에서 결과 코드를, 그 밖에는 null을 돌려준다. */
    fun feed(bytes: ByteArray): PhotoResultCode? {
        when (val f = Protocol.decodePhotoFrame(bytes)) {
            is PhotoFrame.Start -> {
                start = f
                buffer = ByteArray(f.totalBytes)
                received = 0
                nextIndex = 0
                outOfOrder = false
            }
            is PhotoFrame.Data -> {
                val s = start ?: return null
                if (f.jobId != s.jobId) return null
                if (f.index != nextIndex) outOfOrder = true
                nextIndex = f.index + 1
                if (received + f.payload.size > buffer.size) {
                    outOfOrder = true
                    return null
                }
                f.payload.copyInto(buffer, received)
                received += f.payload.size
            }
            is PhotoFrame.End -> {
                val s = start ?: return PhotoResultCode.LENGTH_ERROR
                if (f.jobId != s.jobId) return PhotoResultCode.LENGTH_ERROR
                if (outOfOrder || received != s.totalBytes) return PhotoResultCode.LENGTH_ERROR
                return if (Crc32.of(buffer) == s.crc32) PhotoResultCode.OK else PhotoResultCode.CRC_ERROR
            }
            null -> Unit
        }
        return null
    }
}

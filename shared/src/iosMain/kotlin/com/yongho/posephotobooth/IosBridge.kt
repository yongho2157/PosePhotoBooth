package com.yongho.posephotobooth

import com.yongho.posephotobooth.model.CapturedPhoto
import com.yongho.posephotobooth.model.Gesture
import com.yongho.posephotobooth.model.RgbaImage
import com.yongho.posephotobooth.vision.PhotoCapturer
import com.yongho.posephotobooth.vision.PhotoDecoder
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.dataWithBytes
import platform.posix.memcpy

// Swift(iosApp)가 구현하는 인터페이스. 사진처럼 큰 데이터는 NSData로 주고받는다.

/** 똑바로 세운(회전 반영, 좌우 반전 안 함) JPEG과 가로·세로. */
class IosCapturedPhoto(val jpeg: NSData, val width: Int, val height: Int)

interface IosPhotoCapturer {
    /** 실패하면 null. 람다 인자에 Int를 바로 쓰면 Swift에서 KotlinInt로 박싱돼 클래스로 감쌌다. */
    fun capture(onResult: (IosCapturedPhoto?) -> Unit)
}

/** RGBA 순서 바이트(한 점에 4바이트). */
class IosRgba(val data: NSData, val width: Int, val height: Int)

interface IosPhotoDecoder {
    /** JPEG을 풀어 긴 변이 maxSide 이하가 되게 줄인다. */
    fun decode(jpeg: NSData, maxSide: Int): IosRgba?

    /** RGBA를 JPEG(quality 0~1)으로 만든다. 실패하면 null. */
    fun encodeJpeg(rgba: IosRgba, quality: Double): NSData?
}

/** Swift에서 MediaPipe 카테고리 이름을 Gesture로 바꿀 때 쓴다. */
fun gestureFromLabel(label: String?): Gesture = Gesture.fromMediaPipeLabel(label)

internal fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    val out = ByteArray(size)
    if (size > 0) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}

internal fun ByteArray.toNSData(): NSData =
    if (isEmpty()) NSData() else usePinned { NSData.dataWithBytes(it.addressOf(0), size.toULong()) }

internal class IosPhotoCapturerAdapter(private val swift: IosPhotoCapturer) : PhotoCapturer {
    override fun capture(onResult: (CapturedPhoto?) -> Unit) {
        swift.capture { photo ->
            onResult(photo?.let { CapturedPhoto(it.jpeg.toByteArray(), it.width, it.height) })
        }
    }
}

internal class IosPhotoDecoderAdapter(private val swift: IosPhotoDecoder) : PhotoDecoder {
    override fun decode(jpeg: ByteArray, maxSide: Int): RgbaImage? {
        val rgba = swift.decode(jpeg.toNSData(), maxSide) ?: return null
        val bytes = rgba.data.toByteArray()
        val n = rgba.width * rgba.height
        if (bytes.size < n * 4) return null
        val pixels = IntArray(n) { i ->
            val o = i * 4
            val r = bytes[o].toInt() and 0xFF
            val g = bytes[o + 1].toInt() and 0xFF
            val b = bytes[o + 2].toInt() and 0xFF
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return RgbaImage(rgba.width, rgba.height, pixels)
    }

    override fun encodeJpeg(image: RgbaImage, quality: Int): ByteArray? {
        val bytes = ByteArray(image.pixels.size * 4)
        image.pixels.forEachIndexed { i, p ->
            val o = i * 4
            bytes[o] = (p shr 16).toByte()
            bytes[o + 1] = (p shr 8).toByte()
            bytes[o + 2] = p.toByte()
            bytes[o + 3] = 0xFF.toByte()
        }
        return swift.encodeJpeg(IosRgba(bytes.toNSData(), image.width, image.height), quality / 100.0)?.toByteArray()
    }
}

package com.yongho.posephotobooth

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.content.FileProvider
import com.yongho.posephotobooth.model.RgbaImage
import com.yongho.posephotobooth.platform.AppStorage
import com.yongho.posephotobooth.vision.PhotoDecoder
import java.io.ByteArrayOutputStream
import java.io.File

/** 앱 전용 외부 저장소(Android/data/<패키지>/files)를 쓴다. */
class AndroidStorage(private val context: Context) : AppStorage {
    override val documentsDir: String =
        (context.getExternalFilesDir(null) ?: context.filesDir).absolutePath

    override fun share(path: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(path))
        val video = path.endsWith(".mp4")
        val send = Intent(Intent.ACTION_SEND).apply {
            type = if (video) "video/mp4" else "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(send, if (video) "타임랩스 내보내기" else "로그 내보내기")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

object AndroidPhotoDecoder : PhotoDecoder {
    override fun decode(jpeg: ByteArray, maxSide: Int): RgbaImage? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(
            jpeg, 0, jpeg.size,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return null
        val longSide = maxOf(decoded.width, decoded.height)
        val bitmap = if (longSide > maxSide) {
            val s = maxSide.toFloat() / longSide
            Bitmap.createScaledBitmap(decoded, (decoded.width * s).toInt(), (decoded.height * s).toInt(), true)
        } else {
            decoded
        }
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return RgbaImage(bitmap.width, bitmap.height, pixels)
    }

    override fun encodeJpeg(image: RgbaImage, quality: Int): ByteArray? = runCatching {
        val bitmap = Bitmap.createBitmap(image.pixels, image.width, image.height, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream()
        if (bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) out.toByteArray() else null
    }.getOrNull()
}

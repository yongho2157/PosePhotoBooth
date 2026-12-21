package com.yongho.posephotobooth

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.util.Log
import android.view.Surface
import com.yongho.posephotobooth.vision.TimelapseOptions
import com.yongho.posephotobooth.vision.TimelapseRecorder
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/**
 * 분석 프레임에서 몇 장씩 골라 타임랩스 MP4(H.264)로 묶는다. 프레임은 기기 밖으로 나가지 않는다.
 *
 * MediaCodec 입력 Surface에 비트맵을 그리고 MediaMuxer로 파일에 쓴다. 실제 일은 모두 전용 스레드에서 한다.
 * Surface에 그린 프레임의 시각은 실제 시각이라, 파일에 쓸 때 1/fps 간격으로 다시 매긴다.
 */
class AndroidTimelapse : TimelapseRecorder {

    private val executor = Executors.newSingleThreadExecutor()

    /** 녹화 중일 때 고르는 간격(ms). null이면 녹화하지 않는다. */
    @Volatile private var intervalMs: Long? = null

    // 분석 스레드에서만 쓴다.
    private var lastSampleAt = Long.MIN_VALUE / 2

    // 아래는 executor에서만 쓴다.
    private var options: TimelapseOptions? = null
    private var path: String? = null
    private var codec: MediaCodec? = null
    private var surface: Surface? = null
    private var muxer: MediaMuxer? = null
    private var track = -1
    private var width = 0
    private var height = 0
    private var framesIn = 0
    private var framesOut = 0L
    private val info = MediaCodec.BufferInfo()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    override fun start(path: String, options: TimelapseOptions) {
        intervalMs = options.sampleIntervalMs.toLong()
        executor.execute {
            discard()
            this.options = options
            this.path = path
        }
    }

    override fun finish(onResult: (String?) -> Unit) {
        intervalMs = null
        executor.execute {
            val p = path
            if (codec == null || framesIn == 0 || p == null) {
                discard()
                onResult(null)
                return@execute
            }
            val ok = try {
                drain(endOfStream = true)
                muxer?.stop()
                framesOut > 0
            } catch (e: IllegalStateException) {
                Log.e(TAG, "timelapse finish failed", e)
                false
            }
            release()
            if (!ok) File(p).delete()
            // 다음 start의 discard가 다 만든 파일을 지우지 않게 경로까지 잊는다.
            options = null
            path = null
            onResult(if (ok) p else null)
        }
    }

    override fun cancel() {
        intervalMs = null
        executor.execute { discard() }
    }

    /** 분석 스레드에서 매 프레임 부른다. true면 이번 프레임을 [append]로 넘긴다. */
    fun wantsFrame(nowMs: Long): Boolean {
        val interval = intervalMs ?: return false
        if (nowMs - lastSampleAt < interval) return false
        lastSampleAt = nowMs
        return true
    }

    /** 회전을 반영해 똑바로 세운 비트맵. 넘긴 뒤에는 고치지 않는다. */
    fun append(bitmap: Bitmap) {
        executor.execute { add(bitmap) }
    }

    // ---- 쓰기 (executor) ----

    private fun add(bitmap: Bitmap) {
        val o = options ?: return
        val p = path ?: return
        if (framesIn >= o.maxFrames) return
        if (codec == null && !open(p, o, bitmap.width, bitmap.height)) {
            discard()
            return
        }
        val s = surface ?: return
        try {
            val canvas = s.lockHardwareCanvas()
            try {
                val matrix = Matrix().apply {
                    setScale(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
                    if (o.mirror) postScale(-1f, 1f, width / 2f, height / 2f)
                }
                canvas.drawBitmap(bitmap, matrix, paint)
            } finally {
                s.unlockCanvasAndPost(canvas)
            }
            framesIn++
            drain(endOfStream = false)
        } catch (e: IllegalStateException) {
            Log.e(TAG, "timelapse frame failed", e)
            discard()
        }
    }

    /**
     * 첫 프레임 크기를 보고 인코더를 연다. 긴 변은 maxSide.
     * 하드웨어 인코더가 16의 배수를 요구하는 기기가 있어 16 단위로 맞춘다(비율이 2% 안쪽으로 바뀜).
     */
    private fun open(path: String, o: TimelapseOptions, srcWidth: Int, srcHeight: Int): Boolean {
        val scale = minOf(1f, o.maxSide.toFloat() / maxOf(srcWidth, srcHeight))
        width = maxOf(16, (srcWidth * scale).toInt() / 16 * 16)
        height = maxOf(16, (srcHeight * scale).toInt() / 16 * 16)
        return try {
            File(path).delete()
            val format = MediaFormat.createVideoFormat(MIME, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
                setInteger(MediaFormat.KEY_FRAME_RATE, o.fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                // B 프레임이 있으면 출력 순서가 바뀌어 시각을 다시 매길 수 없다.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            }
            val c = MediaCodec.createEncoderByType(MIME)
            codec = c
            c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            surface = c.createInputSurface()
            c.start()
            muxer = MediaMuxer(path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            true
        } catch (e: IOException) {
            Log.e(TAG, "timelapse open failed", e)
            false
        } catch (e: IllegalStateException) {
            Log.e(TAG, "timelapse open failed", e)
            false
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "timelapse open failed (${width}x$height)", e)
            false
        }
    }

    /** 인코더 출력을 파일에 옮긴다. endOfStream이면 입력을 닫고 끝 표시가 나올 때까지 기다린다. */
    private fun drain(endOfStream: Boolean) {
        val c = codec ?: return
        val mx = muxer ?: return
        val fps = options?.fps ?: return
        if (endOfStream) c.signalEndOfInputStream()
        var waits = 0
        while (true) {
            val index = c.dequeueOutputBuffer(info, if (endOfStream) WAIT_US else 0L)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream || ++waits > MAX_WAITS) return
                }
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    track = mx.addTrack(c.outputFormat)
                    mx.start()
                }
                index >= 0 -> {
                    val buffer = c.getOutputBuffer(index)
                    val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (!config && info.size > 0 && track >= 0 && buffer != null) {
                        info.presentationTimeUs = framesOut * 1_000_000L / fps
                        mx.writeSampleData(track, buffer, info)
                        framesOut++
                    }
                    c.releaseOutputBuffer(index, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }

    /** 쓰던 파일을 버리고 처음 상태로 돌린다. */
    private fun discard() {
        release()
        path?.let { File(it).delete() }
        options = null
        path = null
    }

    private fun release() {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        runCatching { surface?.release() }
        runCatching { muxer?.release() }
        codec = null
        surface = null
        muxer = null
        track = -1
        framesIn = 0
        framesOut = 0
    }

    private companion object {
        const val TAG = "PoseBooth"
        const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC
        const val BIT_RATE = 2_000_000
        const val WAIT_US = 10_000L
        /** 끝 표시를 기다리는 최대 횟수(10ms × 200 = 2초). */
        const val MAX_WAITS = 200
    }
}

package com.yongho.posephotobooth.platform

import com.yongho.posephotobooth.model.AppSettings
import com.yongho.posephotobooth.model.BoothConfig
import com.yongho.posephotobooth.model.CloudSettings
import com.yongho.posephotobooth.model.DitherMode
import com.yongho.posephotobooth.model.EncodeOptions
import com.yongho.posephotobooth.model.RecommendMode
import com.yongho.posephotobooth.model.StripFrame
import com.yongho.posephotobooth.model.Thresholds
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import kotlinx.io.writeString

/** 운영자 설정을 문서 폴더의 settings.properties(key=value)에 저장한다. */
class SettingsStore(storage: AppStorage) {
    private val file = Path(storage.documentsDir, "settings.properties")

    fun load(): AppSettings = runCatching {
        if (!SystemFileSystem.exists(file)) return AppSettings()
        val text = SystemFileSystem.source(file).buffered().use { it.readString() }
        fromProperties(parse(text))
    }.getOrDefault(AppSettings())

    fun save(settings: AppSettings) {
        runCatching {
            SystemFileSystem.sink(file).buffered().use { sink ->
                toProperties(settings).forEach { (k, v) -> sink.writeString("$k=$v\n") }
            }
        }
    }

    companion object {
        internal fun parse(text: String): Map<String, String> = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && '=' in it }
            .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }

        internal fun toProperties(s: AppSettings): List<Pair<String, String>> = listOf(
            "mockMode" to s.mockMode.toString(),
            "mockAutoPass" to s.mockAutoPass.toString(),
            "debugOverlay" to s.debugOverlay.toString(),
            "logAllResults" to s.logAllResults.toString(),
            "encode.dither" to s.encode.dither.name,
            "encode.brightness" to s.encode.brightness.toString(),
            "encode.contrast" to s.encode.contrast.toString(),
            "encode.gamma" to s.encode.gamma.toString(),
            "encode.mirror" to s.encode.mirror.toString(),
            "frame" to s.frame.name,
            "th.minVisibility" to s.thresholds.minVisibility.toString(),
            "th.minGestureScore" to s.thresholds.minGestureScore.toString(),
            "th.minSmile" to s.thresholds.minSmile.toString(),
            "th.guideTooClose" to s.thresholds.guideTooClose.toString(),
            "th.guideTooFar" to s.thresholds.guideTooFar.toString(),
            "th.guideLeftEdge" to s.thresholds.guideLeftEdge.toString(),
            "th.guideRightEdge" to s.thresholds.guideRightEdge.toString(),
            "th.poseTolerance" to s.thresholds.poseTolerance.toString(),
            "th.participantRatio" to s.thresholds.participantRatio.toString(),
            "config.holdRule" to s.config.holdRule.toString(),
            "config.guideOn" to s.config.guideOn.toString(),
            "config.ledOn" to s.config.ledOn.toString(),
            "config.missionMode" to s.config.missionMode.toString(),
            "config.windowN" to s.config.windowN.toString(),
            "config.needK" to s.config.needK.toString(),
            "cloud.supabaseUrl" to s.cloud.supabaseUrl,
            "cloud.anonKey" to s.cloud.anonKey,
            "cloud.bucket" to s.cloud.bucket,
            "cloud.pageUrl" to s.cloud.pageUrl,
            "recommend" to s.recommend.name,
        )

        internal fun fromProperties(p: Map<String, String>): AppSettings {
            val d = AppSettings()
            fun b(k: String, def: Boolean) = p[k]?.toBooleanStrictOrNull() ?: def
            fun f(k: String, def: Float) = p[k]?.toFloatOrNull() ?: def
            fun i(k: String, def: Int) = p[k]?.toIntOrNull() ?: def
            return AppSettings(
                mockMode = b("mockMode", d.mockMode),
                mockAutoPass = b("mockAutoPass", d.mockAutoPass),
                debugOverlay = b("debugOverlay", d.debugOverlay),
                logAllResults = b("logAllResults", d.logAllResults),
                encode = EncodeOptions(
                    dither = DitherMode.entries.firstOrNull { it.name == p["encode.dither"] } ?: d.encode.dither,
                    brightness = f("encode.brightness", d.encode.brightness),
                    contrast = f("encode.contrast", d.encode.contrast),
                    gamma = f("encode.gamma", d.encode.gamma),
                    mirror = b("encode.mirror", d.encode.mirror),
                ),
                frame = StripFrame.entries.firstOrNull { it.name == p["frame"] } ?: d.frame,
                thresholds = Thresholds(
                    minVisibility = f("th.minVisibility", d.thresholds.minVisibility),
                    minGestureScore = f("th.minGestureScore", d.thresholds.minGestureScore),
                    minSmile = f("th.minSmile", d.thresholds.minSmile),
                    guideTooClose = f("th.guideTooClose", d.thresholds.guideTooClose),
                    guideTooFar = f("th.guideTooFar", d.thresholds.guideTooFar),
                    guideLeftEdge = f("th.guideLeftEdge", d.thresholds.guideLeftEdge),
                    guideRightEdge = f("th.guideRightEdge", d.thresholds.guideRightEdge),
                    poseTolerance = f("th.poseTolerance", d.thresholds.poseTolerance),
                    participantRatio = f("th.participantRatio", d.thresholds.participantRatio),
                ),
                config = BoothConfig(
                    holdRule = b("config.holdRule", d.config.holdRule),
                    guideOn = b("config.guideOn", d.config.guideOn),
                    ledOn = b("config.ledOn", d.config.ledOn),
                    missionMode = i("config.missionMode", d.config.missionMode),
                    windowN = i("config.windowN", d.config.windowN),
                    needK = i("config.needK", d.config.needK),
                ),
                cloud = CloudSettings(
                    // 예전에 빈칸으로 저장된 기기도 기본 프로젝트를 쓰게 한다.
                    supabaseUrl = p["cloud.supabaseUrl"]?.takeIf { it.isNotBlank() } ?: d.cloud.supabaseUrl,
                    anonKey = p["cloud.anonKey"]?.takeIf { it.isNotBlank() } ?: d.cloud.anonKey,
                    bucket = p["cloud.bucket"]?.takeIf { it.isNotBlank() } ?: d.cloud.bucket,
                    pageUrl = p["cloud.pageUrl"]?.takeIf { it.isNotBlank() } ?: d.cloud.pageUrl,
                ),
                recommend = RecommendMode.entries.firstOrNull { it.name == p["recommend"] } ?: d.recommend,
            )
        }
    }
}

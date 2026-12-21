package com.yongho.posephotobooth.log

import com.yongho.posephotobooth.platform.AppStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.writeString

enum class LogEventType {
    SESSION_START, CONFIG, STATE, MISSION, RESULT, COUNTDOWN, CAPTURE, RETAKE,
    PHOTO_START, PHOTO_END, PRINT_DONE, TRIAL_MARK, TIMELAPSE, UPLOAD, CUT, SELECT, LLM_TEST,
    RECOMMEND, MISSION_END,
}

/** CSV 한 줄. 열 순서는 [CsvExperimentLogger.HEADER]와 같다. */
data class LogEvent(
    val timestamp: String,
    val sessionId: String,
    val trialNo: Int,
    val event: LogEventType,
    val state: String,
    val missionId: Int,
    val match: Boolean,
    val score: Int,
    val gesture: Int,
    val smile: Int,
    val guide: Int,
    val people: Int,
    val holdRule: Boolean,
    val guideOn: Boolean,
    val ledOn: Boolean,
    val dither: String,
    val extra: String = "",
)

interface ExperimentLogger {
    fun log(event: LogEvent)

    /** 지금 쓰고 있는 파일 경로(없으면 null). */
    val currentFile: String?
}

/**
 * 앱 문서 폴더의 logs/ 아래에 세션마다 CSV 파일 하나를 만든다.
 * 쓰기는 백그라운드에서 순서대로 처리한다.
 */
class CsvExperimentLogger(
    storage: AppStorage,
    sessionId: String,
    scope: CoroutineScope,
) : ExperimentLogger {

    private val dir = Path(storage.documentsDir, "logs")
    private val file = Path(dir, "posebooth_$sessionId.csv")
    private val queue = Channel<String>(Channel.UNLIMITED)

    override val currentFile: String = file.toString()

    init {
        scope.launch(Dispatchers.Default) {
            runCatching {
                SystemFileSystem.createDirectories(dir)
                val isNew = !SystemFileSystem.exists(file)
                SystemFileSystem.sink(file, append = true).buffered().use { sink ->
                    if (isNew) {
                        sink.writeString(HEADER + "\n")
                        sink.flush()
                    }
                    for (line in queue) {
                        sink.writeString(line + "\n")
                        sink.flush()
                    }
                }
            }
        }
    }

    override fun log(event: LogEvent) {
        queue.trySend(toCsv(event))
    }

    companion object {
        const val HEADER = "timestamp,sessionId,trialNo,event,state,missionId,match,score,gesture,smile," +
            "guide,people,holdRule,guideOn,ledOn,dither,extra"

        fun toCsv(e: LogEvent): String = listOf(
            e.timestamp, e.sessionId, e.trialNo.toString(), e.event.name, e.state, e.missionId.toString(),
            e.match.bit(), e.score.toString(), e.gesture.toString(), e.smile.toString(), e.guide.toString(),
            e.people.toString(), e.holdRule.bit(), e.guideOn.bit(), e.ledOn.bit(), e.dither, e.extra,
        ).joinToString(",") { escape(it) }

        private fun Boolean.bit() = if (this) "1" else "0"

        private fun escape(s: String): String =
            if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }
}

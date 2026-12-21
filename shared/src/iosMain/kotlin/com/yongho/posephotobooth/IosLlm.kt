package com.yongho.posephotobooth

import com.yongho.posephotobooth.recommend.LlmLoad
import com.yongho.posephotobooth.recommend.LlmReply
import com.yongho.posephotobooth.recommend.TextGenerator
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

// Swift(iosApp의 LlmService)가 구현하는 추천 모델 인터페이스. IosBridge.kt처럼 suspend 대신 콜백을 쓰고,
// 람다 인자에 Int를 바로 쓰면 Swift에서 KotlinInt로 박싱되므로 결과는 클래스로 감싼다.

/** error가 null이면 성공. 메모리는 앱이 쓰는 양(MB), availableMb는 앱이 더 쓸 수 있는 양. */
class IosLlmLoad(val error: String?, val loadMs: Int, val memoryBeforeMb: Int, val memoryMb: Int, val availableMb: Int)

/** 실패하면 text가 null이고 error에 이유가 들어 있다. setupMs는 ms 중 모델에 묻기 전 준비에 든 시간. */
class IosLlmReply(val text: String?, val error: String?, val ms: Int, val setupMs: Int, val memoryMb: Int, val availableMb: Int)

interface IosTextGenerator {
    /** LiteRTLM 패키지가 앱에 들어 있는가. */
    val available: Boolean

    /** 아무 스레드에서나 onResult를 불러도 된다. */
    fun load(modelPath: String, useGpu: Boolean, onResult: (IosLlmLoad) -> Unit)

    /** choicesPattern이 있으면 그 정규식에 맞는 글만 나오게 제한한다(예: "(10|11|12)"). */
    fun generate(prompt: String, choicesPattern: String?, maxTokens: Int, onResult: (IosLlmReply) -> Unit)

    fun unload()
}

internal class IosTextGeneratorAdapter(private val swift: IosTextGenerator) : TextGenerator {
    override val available: Boolean get() = swift.available

    override suspend fun load(modelPath: String, useGpu: Boolean): LlmLoad = suspendCancellableCoroutine { cont ->
        swift.load(modelPath, useGpu) { r ->
            if (cont.isActive) cont.resume(LlmLoad(r.error, r.loadMs, r.memoryBeforeMb, r.memoryMb, r.availableMb))
        }
    }

    override suspend fun generate(prompt: String, choices: List<String>, maxTokens: Int): LlmReply =
        suspendCancellableCoroutine { cont ->
            val pattern = if (choices.isEmpty()) null else choices.joinToString("|", prefix = "(", postfix = ")")
            swift.generate(prompt, pattern, maxTokens) { r ->
                if (cont.isActive) cont.resume(LlmReply(r.text, r.error, r.ms, r.setupMs, r.memoryMb, r.availableMb))
            }
        }

    override fun unload() = swift.unload()
}

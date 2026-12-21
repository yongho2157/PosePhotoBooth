import Foundation
import Shared
import os

#if canImport(LiteRTLM)
import LiteRTLM
#endif

/// 포즈 추천용 언어 모델을 패드 안에서 돌린다(LiteRT-LM). 영상은 넣지 않고 글로 된 상황 요약만 넣는다.
///
/// LiteRTLM 패키지를 Xcode에 추가하기 전에도 앱이 빌드되도록 `canImport`로 감쌌다. 패키지가 없으면
/// `available`이 false이고, 설정 화면의 "추천 모델 시험"이 패키지를 추가하라고 알려 준다.
/// 추가 방법은 docs/pose-recommender.md.
final class LlmService: NSObject, IosTextGenerator {

    var available: Bool {
        #if canImport(LiteRTLM)
        return true
        #else
        return false
        #endif
    }

    func load(modelPath: String, useGpu: Bool, onResult: @escaping (IosLlmLoad) -> Void) {
        #if canImport(LiteRTLM)
        let runner = self.runner
        Task.detached(priority: .userInitiated) {
            let r = await runner.load(modelPath: modelPath, useGpu: useGpu)
            onResult(IosLlmLoad(error: r.error, loadMs: r.ms, memoryBeforeMb: r.memoryBeforeMb, memoryMb: r.memoryMb, availableMb: r.availableMb))
        }
        #else
        onResult(IosLlmLoad(error: Self.missingPackage, loadMs: 0, memoryBeforeMb: 0, memoryMb: 0, availableMb: 0))
        #endif
    }

    func generate(prompt: String, choicesPattern: String?, maxTokens: Int32, onResult: @escaping (IosLlmReply) -> Void) {
        #if canImport(LiteRTLM)
        let runner = self.runner
        Task.detached(priority: .userInitiated) {
            let r = await runner.generate(prompt: prompt, choicesPattern: choicesPattern, maxTokens: Int(maxTokens))
            onResult(IosLlmReply(text: r.text, error: r.error, ms: r.ms, memoryMb: r.memoryMb, availableMb: r.availableMb))
        }
        #else
        onResult(IosLlmReply(text: nil, error: Self.missingPackage, ms: 0, memoryMb: 0, availableMb: 0))
        #endif
    }

    func unload() {
        #if canImport(LiteRTLM)
        let runner = self.runner
        Task.detached { await runner.unload() }
        #endif
    }

    private static let missingPackage = "LiteRTLM 패키지가 앱에 없어요"

    #if canImport(LiteRTLM)
    private let runner = LlmRunner()
    #endif
}

/// 앱이 쓰는 메모리(MB)와 더 쓸 수 있는 메모리(MB). 시뮬레이터에서는 더 쓸 수 있는 양이 0으로 나온다.
private enum AppMemory {
    static func usedMb() -> Int32 {
        var info = task_vm_info_data_t()
        var count = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<integer_t>.size)
        let result = withUnsafeMutablePointer(to: &info) { pointer in
            pointer.withMemoryRebound(to: integer_t.self, capacity: Int(count)) {
                task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), $0, &count)
            }
        }
        guard result == KERN_SUCCESS else { return 0 }
        return Int32(clamping: info.phys_footprint / 1_048_576)
    }

    static func availableMb() -> Int32 {
        Int32(clamping: os_proc_available_memory() / 1_048_576)
    }
}

#if canImport(LiteRTLM)

private struct LoadOutcome: Sendable {
    var error: String?
    var ms: Int32 = 0
    var memoryBeforeMb: Int32 = 0
    var memoryMb: Int32 = 0
    var availableMb: Int32 = 0
}

private struct ReplyOutcome: Sendable {
    var text: String?
    var error: String?
    var ms: Int32 = 0
    var memoryMb: Int32 = 0
    var availableMb: Int32 = 0
}

/// 엔진은 한 번에 하나의 요청만 처리하게 actor로 감싼다.
private actor LlmRunner {
    private var engine: LiteRTLM.Engine?
    /// 출력 제한(정규식)을 쓸 수 있는 모델인가. 한 번 실패하면 이 모델에서는 다시 시도하지 않는다.
    private var canConstrain = true

    func load(modelPath: String, useGpu: Bool) async -> LoadOutcome {
        engine = nil
        canConstrain = true
        var outcome = LoadOutcome(memoryBeforeMb: AppMemory.usedMb())
        let started = Date()
        do {
            // XNNPACK 캐시 등이 문서 폴더(파일 앱에 보이는 곳)에 생기지 않게 캐시 폴더를 따로 준다.
            let cache = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
                .appendingPathComponent("litertlm", isDirectory: true)
            try FileManager.default.createDirectory(at: cache, withIntermediateDirectories: true)
            let config = try LiteRTLM.EngineConfig(
                modelPath: modelPath,
                backend: useGpu ? LiteRTLM.Backend.gpu : LiteRTLM.Backend.cpu(),
                cacheDir: cache.path
            )
            let engine = LiteRTLM.Engine(engineConfig: config)
            try await engine.initialize()
            self.engine = engine
        } catch {
            outcome.error = Self.describe(error)
        }
        outcome.ms = Self.elapsedMs(since: started)
        outcome.memoryMb = AppMemory.usedMb()
        outcome.availableMb = AppMemory.availableMb()
        return outcome
    }

    func generate(prompt: String, choicesPattern: String?, maxTokens: Int) async -> ReplyOutcome {
        var outcome = ReplyOutcome()
        let started = Date()
        if let engine {
            do {
                outcome.text = try await answer(engine, prompt: prompt, pattern: choicesPattern, maxTokens: maxTokens)
            } catch {
                outcome.error = Self.describe(error)
            }
        } else {
            outcome.error = "모델을 먼저 불러와야 해요"
        }
        outcome.ms = Self.elapsedMs(since: started)
        outcome.memoryMb = AppMemory.usedMb()
        outcome.availableMb = AppMemory.availableMb()
        return outcome
    }

    func unload() {
        engine = nil
    }

    /// 후보 번호만 나오게 제한해서 물어보고, 이 모델이 제한을 지원하지 않으면 제한 없이 다시 묻는다.
    private func answer(_ engine: LiteRTLM.Engine, prompt: String, pattern: String?, maxTokens: Int) async throws -> String {
        if let pattern, canConstrain {
            do {
                return try await send(engine, prompt: prompt, pattern: pattern, maxTokens: maxTokens)
            } catch {
                canConstrain = false
            }
        }
        return try await send(engine, prompt: prompt, pattern: nil, maxTokens: maxTokens)
    }

    /// 추천은 앞 대화와 상관없는 한 번짜리 질문이라 매번 새 대화를 만들고 닫는다.
    private func send(_ engine: LiteRTLM.Engine, prompt: String, pattern: String?, maxTokens: Int) async throws -> String {
        let config = LiteRTLM.ConversationConfig(enableResponseFormat: pattern != nil)
        let conversation = try await engine.createConversation(with: config)
        defer { conversation.close() }
        let response = try await conversation.sendMessage(
            LiteRTLM.Message(prompt),
            maxOutputTokens: maxTokens,
            responseFormat: pattern.map { LiteRTLM.ResponseFormat.regex(pattern: $0) }
        )
        return response.toString
    }

    private static func elapsedMs(since start: Date) -> Int32 {
        Int32(clamping: Int(Date().timeIntervalSince(start) * 1000))
    }

    private static func describe(_ error: Error) -> String {
        (error as? LocalizedError)?.errorDescription ?? String(describing: error)
    }
}

#endif

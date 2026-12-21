import AVFoundation
import CoreImage
import Shared

/// 분석 프레임에서 몇 장씩 골라 타임랩스 MP4(H.264)로 묶는다. 프레임은 기기 밖으로 나가지 않는다.
///
/// - start/finish/cancel은 아무 스레드에서나, append는 분석 큐에서만 부른다.
/// - 고른 프레임은 queue에서 줄이고(좌우 반전 포함) 1/fps 간격 시각으로 이어 붙인다.
///   0.5초마다 고르고 15fps로 붙이면 7.5배 빨리 감은 영상이 된다.
final class TimelapseWriter: NSObject, TimelapseRecorder {

    private let queue = DispatchQueue(label: "posebooth.timelapse")
    private let ciContext = CIContext()

    // 녹화 중일 때 고르는 간격(초). nil이면 녹화하지 않는다. lock으로 지킨다.
    private let lock = NSLock()
    private var sampleInterval: Double?

    // 분석 큐에서만 쓴다.
    private var lastSampleSeconds = -Double.infinity

    // 아래는 queue에서만 쓴다.
    private var options: TimelapseOptions?
    private var url: URL?
    private var writer: AVAssetWriter?
    private var input: AVAssetWriterInput?
    private var adaptor: AVAssetWriterInputPixelBufferAdaptor?
    private var frameCount: Int64 = 0

    // MARK: - TimelapseRecorder

    func start(path: String, options: TimelapseOptions) {
        setSampleInterval(Double(options.sampleIntervalMs) / 1000)
        queue.async {
            self.discard()
            self.options = options
            self.url = URL(fileURLWithPath: path)
        }
    }

    func finish(onResult: @escaping (String?) -> Void) {
        setSampleInterval(nil)
        queue.async {
            guard let writer = self.writer, let input = self.input, let url = self.url, let options = self.options,
                  self.frameCount > 0
            else {
                self.discard()
                onResult(nil)
                return
            }
            input.markAsFinished()
            // 마지막 프레임도 1/fps만큼 보이게 끝 시각을 정한다.
            writer.endSession(atSourceTime: CMTime(value: self.frameCount, timescale: CMTimeScale(options.fps)))
            // 다음 start의 discard가 다 만든 파일을 지우지 않게 경로까지 잊는다.
            self.reset()
            self.options = nil
            self.url = nil
            writer.finishWriting {
                if writer.status == .completed {
                    onResult(url.path)
                } else {
                    NSLog("PoseBooth: timelapse finish failed: \(String(describing: writer.error))")
                    try? FileManager.default.removeItem(at: url)
                    onResult(nil)
                }
            }
        }
    }

    func cancel() {
        setSampleInterval(nil)
        queue.async { self.discard() }
    }

    // MARK: - 프레임 받기

    /// 분석 큐에서 매 프레임 부른다. 녹화 중이고 간격이 됐을 때만 프레임을 넘긴다.
    func append(_ sampleBuffer: CMSampleBuffer) {
        lock.lock()
        let interval = sampleInterval
        lock.unlock()
        guard let interval else { return }

        let seconds = CMTimeGetSeconds(CMSampleBufferGetPresentationTimeStamp(sampleBuffer))
        guard seconds - lastSampleSeconds >= interval,
              let pixelBuffer = CMSampleBufferGetImageBuffer(sampleBuffer)
        else { return }
        lastSampleSeconds = seconds
        queue.async { self.add(pixelBuffer) }
    }

    private func setSampleInterval(_ value: Double?) {
        lock.lock()
        sampleInterval = value
        lock.unlock()
    }

    // MARK: - 쓰기 (queue)

    private func add(_ source: CVPixelBuffer) {
        guard let options, let url, frameCount < Int64(options.maxFrames) else { return }
        if writer == nil, !openWriter(url: url, source: source, options: options) {
            discard()
            return
        }
        guard let input, let adaptor, input.isReadyForMoreMediaData, let pool = adaptor.pixelBufferPool else { return }

        var target: CVPixelBuffer?
        CVPixelBufferPoolCreatePixelBuffer(nil, pool, &target)
        guard let target else { return }
        let width = CGFloat(CVPixelBufferGetWidth(target))
        let height = CGFloat(CVPixelBufferGetHeight(target))

        var image = CIImage(cvPixelBuffer: source)
        image = image.transformed(by: CGAffineTransform(
            scaleX: width / image.extent.width,
            y: height / image.extent.height
        ))
        if options.mirror {
            image = image.transformed(by: CGAffineTransform(a: -1, b: 0, c: 0, d: 1, tx: width, ty: 0))
        }
        ciContext.render(image, to: target)

        let time = CMTime(value: frameCount, timescale: CMTimeScale(options.fps))
        if adaptor.append(target, withPresentationTime: time) {
            frameCount += 1
        } else {
            NSLog("PoseBooth: timelapse append failed: \(String(describing: writer?.error))")
        }
    }

    /// 첫 프레임 크기를 보고 영상 크기를 정한다. 긴 변은 maxSide, H.264라 가로·세로는 짝수로 맞춘다.
    private func openWriter(url: URL, source: CVPixelBuffer, options: TimelapseOptions) -> Bool {
        let sourceWidth = CVPixelBufferGetWidth(source)
        let sourceHeight = CVPixelBufferGetHeight(source)
        let scale = min(1.0, Double(options.maxSide) / Double(max(sourceWidth, sourceHeight)))
        let width = max(2, Int(Double(sourceWidth) * scale) / 2 * 2)
        let height = max(2, Int(Double(sourceHeight) * scale) / 2 * 2)

        try? FileManager.default.removeItem(at: url)
        guard let writer = try? AVAssetWriter(outputURL: url, fileType: .mp4) else { return false }
        let input = AVAssetWriterInput(mediaType: .video, outputSettings: [
            AVVideoCodecKey: AVVideoCodecType.h264,
            AVVideoWidthKey: width,
            AVVideoHeightKey: height,
        ])
        input.expectsMediaDataInRealTime = true
        let adaptor = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: input, sourcePixelBufferAttributes: [
            kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
            kCVPixelBufferWidthKey as String: width,
            kCVPixelBufferHeightKey as String: height,
        ])
        guard writer.canAdd(input) else { return false }
        writer.add(input)
        guard writer.startWriting() else {
            NSLog("PoseBooth: timelapse start failed: \(String(describing: writer.error))")
            return false
        }
        writer.startSession(atSourceTime: .zero)

        self.writer = writer
        self.input = input
        self.adaptor = adaptor
        return true
    }

    /// 쓰던 파일을 버리고 처음 상태로 돌린다.
    private func discard() {
        if writer?.status == .writing { writer?.cancelWriting() }
        if let url { try? FileManager.default.removeItem(at: url) }
        reset()
        options = nil
        url = nil
    }

    private func reset() {
        writer = nil
        input = nil
        adaptor = nil
        frameCount = 0
    }
}

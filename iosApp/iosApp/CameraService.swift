import AVFoundation
import MediaPipeTasksVision
import Shared
import UIKit

/// 카메라 세션 하나로 프리뷰, 분석 프레임, 사진 촬영을 함께 처리하고 MediaPipe로 인식한다.
///
/// - 분석 프레임과 사진은 회전을 반영해 똑바로 세우고 좌우 반전은 하지 않는다(카메라 원본 기준).
///   프리뷰만 거울처럼 반전된다. Kotlin 쪽 좌표 규칙과 같다.
/// - MediaPipe는 VIDEO 모드로 분석 큐에서 바로 돌린다. 늦은 프레임은 버린다.
final class CameraService: NSObject, VisionEngine, IosPhotoCapturer, IosPhotoDecoder {

    let previewView = PreviewView()
    /// 분석 프레임을 함께 받아 타임랩스를 만든다.
    let timelapse = TimelapseWriter()

    private let session = AVCaptureSession()
    private let sessionQueue = DispatchQueue(label: "posebooth.session")
    private let analysisQueue = DispatchQueue(label: "posebooth.analysis")
    private let videoOutput = AVCaptureVideoDataOutput()
    private let photoOutput = AVCapturePhotoOutput()
    private var device: AVCaptureDevice?
    private var rotationCoordinator: AVCaptureDevice.RotationCoordinator?
    private var rotationObservations: [NSKeyValueObservation] = []

    // 아래는 analysisQueue에서만 쓴다.
    private var modes: Set<VisionMode> = []
    private var onFrame: ((VisionFrame) -> Void)?
    private var poseLandmarker: PoseLandmarker?
    private var gestureRecognizer: GestureRecognizer?
    private var modelsLoaded = false
    private var lastTimestampMs = 0

    private var pendingCapture: ((IosCapturedPhoto?) -> Void)?

    override init() {
        super.init()
        previewView.previewLayer.session = session
        previewView.previewLayer.videoGravity = .resizeAspectFill
        AVCaptureDevice.requestAccess(for: .video) { [weak self] granted in
            guard granted, let self else { return }
            self.sessionQueue.async { self.configureSession() }
        }
    }

    // MARK: - VisionEngine

    func start(modes: Set<VisionMode>, onFrame: @escaping (VisionFrame) -> Void) {
        analysisQueue.async {
            self.modes = modes
            self.onFrame = onFrame
        }
    }

    func setModes(modes: Set<VisionMode>) {
        analysisQueue.async { self.modes = modes }
    }

    func stop() {
        analysisQueue.async { self.onFrame = nil }
        sessionQueue.async { self.session.stopRunning() }
    }

    // MARK: - 세션 설정

    private func configureSession() {
        session.beginConfiguration()
        session.sessionPreset = .photo // 4:3

        guard
            let camera = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .front),
            let input = try? AVCaptureDeviceInput(device: camera),
            session.canAddInput(input)
        else {
            session.commitConfiguration()
            return
        }
        session.addInput(input)
        device = camera

        videoOutput.videoSettings = [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA]
        videoOutput.alwaysDiscardsLateVideoFrames = true
        videoOutput.setSampleBufferDelegate(self, queue: analysisQueue)
        if session.canAddOutput(videoOutput) { session.addOutput(videoOutput) }
        if session.canAddOutput(photoOutput) { session.addOutput(photoOutput) }

        for connection in [videoOutput.connection(with: .video), photoOutput.connection(with: .video)] {
            guard let connection else { continue }
            if connection.isVideoMirroringSupported {
                connection.automaticallyAdjustsVideoMirroring = false
                connection.isVideoMirrored = false
            }
        }
        session.commitConfiguration()

        DispatchQueue.main.async { self.setUpRotation(camera) }
        session.startRunning()
    }

    /// 화면 방향(가로·세로)이 바뀌면 프리뷰, 분석 프레임, 사진의 회전 각도를 맞춘다.
    private func setUpRotation(_ camera: AVCaptureDevice) {
        // Mac에서 iPad 앱으로 돌 때는 RotationCoordinator 값(0도)대로면 영상이 뒤집혀 나온다. 180도로 고정한다.
        if ProcessInfo.processInfo.isiOSAppOnMac {
            applyRotation(preview: Self.macRotationAngle, capture: Self.macRotationAngle)
            return
        }
        let coordinator = AVCaptureDevice.RotationCoordinator(device: camera, previewLayer: previewView.previewLayer)
        rotationCoordinator = coordinator
        let apply: () -> Void = { [weak self] in
            guard let self, let c = self.rotationCoordinator else { return }
            self.applyRotation(
                preview: c.videoRotationAngleForHorizonLevelPreview,
                capture: c.videoRotationAngleForHorizonLevelCapture
            )
        }
        rotationObservations = [
            coordinator.observe(\.videoRotationAngleForHorizonLevelPreview, options: [.new]) { _, _ in
                DispatchQueue.main.async(execute: apply)
            },
            coordinator.observe(\.videoRotationAngleForHorizonLevelCapture, options: [.new]) { _, _ in
                DispatchQueue.main.async(execute: apply)
            },
        ]
        apply()
    }

    private static let macRotationAngle: CGFloat = 180

    private func applyRotation(preview previewAngle: CGFloat, capture captureAngle: CGFloat) {
        if let pc = previewView.previewLayer.connection, pc.isVideoRotationAngleSupported(previewAngle) {
            pc.videoRotationAngle = previewAngle
        }
        sessionQueue.async {
            for connection in [self.videoOutput.connection(with: .video), self.photoOutput.connection(with: .video)] {
                if let connection, connection.isVideoRotationAngleSupported(captureAngle) {
                    connection.videoRotationAngle = captureAngle
                }
            }
        }
    }

    // MARK: - MediaPipe

    private func loadModelsIfNeeded() -> Bool {
        if modelsLoaded { return poseLandmarker != nil && gestureRecognizer != nil }
        modelsLoaded = true
        guard
            let posePath = Bundle.main.path(forResource: "pose_landmarker_lite", ofType: "task"),
            let gesturePath = Bundle.main.path(forResource: "gesture_recognizer", ofType: "task")
        else {
            NSLog("PoseBooth: model files are missing from the app bundle")
            return false
        }
        do {
            let poseOptions = PoseLandmarkerOptions()
            poseOptions.baseOptions.modelAssetPath = posePath
            poseOptions.runningMode = .video
            poseOptions.numPoses = 4
            poseLandmarker = try PoseLandmarker(options: poseOptions)

            let gestureOptions = GestureRecognizerOptions()
            gestureOptions.baseOptions.modelAssetPath = gesturePath
            gestureOptions.runningMode = .video
            gestureOptions.numHands = 2
            gestureRecognizer = try GestureRecognizer(options: gestureOptions)
        } catch {
            NSLog("PoseBooth: MediaPipe load failed: \(error)")
            return false
        }
        return true
    }

    private func analyze(_ sampleBuffer: CMSampleBuffer) {
        guard let onFrame, !modes.isEmpty, loadModelsIfNeeded() else { return }
        guard let pixelBuffer = CMSampleBufferGetImageBuffer(sampleBuffer) else { return }

        let seconds = CMTimeGetSeconds(CMSampleBufferGetPresentationTimeStamp(sampleBuffer))
        let timestampMs = max(Int(seconds * 1000), lastTimestampMs + 1)
        lastTimestampMs = timestampMs

        guard let image = try? MPImage(pixelBuffer: pixelBuffer, orientation: .up) else { return }
        let width = Int32(CVPixelBufferGetWidth(pixelBuffer))
        let height = Int32(CVPixelBufferGetHeight(pixelBuffer))

        var people: [Person] = []
        if modes.contains(.pose), let pose = poseLandmarker,
           let result = try? pose.detect(videoFrame: image, timestampInMilliseconds: timestampMs) {
            people = result.landmarks.map { landmarks in
                Person(landmarks: landmarks.map {
                    Landmark(x: $0.x, y: $0.y, z: $0.z, visibility: $0.visibility?.floatValue ?? 0)
                })
            }
        }

        var gesture: GestureResult?
        if modes.contains(.gesture), let recognizer = gestureRecognizer,
           let result = try? recognizer.recognize(videoFrame: image, timestampInMilliseconds: timestampMs) {
            let best = result.gestures.compactMap { $0.first }.max { $0.score < $1.score }
            if let best {
                gesture = GestureResult(
                    category: IosBridgeKt.gestureFromLabel(label: best.categoryName),
                    score: best.score
                )
            }
        }

        // TODO(2단계): .face — ML Kit 또는 MediaPipe Face Landmarker blendshape로 웃음 확률
        onFrame(VisionFrame(
            people: people,
            gesture: gesture,
            smile: nil,
            timestampMs: Int64(timestampMs),
            imageWidth: width,
            imageHeight: height
        ))
    }

    // MARK: - IosPhotoCapturer

    func capture(onResult: @escaping (IosCapturedPhoto?) -> Void) {
        sessionQueue.async {
            #if targetEnvironment(simulator)
            // 시뮬레이터에는 카메라가 없다. 출력 파이프라인을 끝까지 시험할 수 있게 시험용 그림을 쓴다.
            if !self.session.isRunning {
                onResult(Self.simulatorTestPhoto())
                return
            }
            #endif
            guard self.session.isRunning, self.pendingCapture == nil else {
                onResult(nil)
                return
            }
            self.pendingCapture = onResult
            let settings = AVCapturePhotoSettings(format: [AVVideoCodecKey: AVVideoCodecType.jpeg])
            self.photoOutput.capturePhoto(with: settings, delegate: self)
        }
    }

    #if targetEnvironment(simulator)
    private static func simulatorTestPhoto() -> IosCapturedPhoto? {
        let size = CGSize(width: 1280, height: 960)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let image = UIGraphicsImageRenderer(size: size, format: format).image { ctx in
            let colors = [UIColor.black.cgColor, UIColor.white.cgColor] as CFArray
            if let gradient = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: colors, locations: [0, 1]) {
                ctx.cgContext.drawLinearGradient(gradient, start: .zero, end: CGPoint(x: size.width, y: 0), options: [])
            }
            UIColor.systemOrange.setFill()
            UIBezierPath(ovalIn: CGRect(x: 440, y: 180, width: 400, height: 520)).fill()
            ("POSEBOOTH" as NSString).draw(
                at: CGPoint(x: 420, y: 760),
                withAttributes: [.font: UIFont.boldSystemFont(ofSize: 96), .foregroundColor: UIColor.systemBlue]
            )
        }
        guard let jpeg = image.jpegData(compressionQuality: 0.9) else { return nil }
        return IosCapturedPhoto(jpeg: jpeg, width: Int32(size.width), height: Int32(size.height))
    }
    #endif

    // MARK: - IosPhotoDecoder

    func decode(jpeg: Data, maxSide: Int32) -> IosRgba? {
        guard let image = UIImage(data: jpeg)?.cgImage else { return nil }
        let longSide = max(image.width, image.height)
        let scale = min(1.0, Double(maxSide) / Double(longSide))
        let width = max(1, Int(Double(image.width) * scale))
        let height = max(1, Int(Double(image.height) * scale))
        var bytes = Data(count: width * height * 4)
        let drawn = bytes.withUnsafeMutableBytes { buffer -> Bool in
            guard let context = CGContext(
                data: buffer.baseAddress,
                width: width,
                height: height,
                bitsPerComponent: 8,
                bytesPerRow: width * 4,
                space: CGColorSpaceCreateDeviceRGB(),
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue | CGBitmapInfo.byteOrder32Big.rawValue
            ) else { return false }
            context.interpolationQuality = .high
            context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        return drawn ? IosRgba(data: bytes, width: Int32(width), height: Int32(height)) : nil
    }

    func encodeJpeg(rgba: IosRgba, quality: Double) -> Data? {
        let width = Int(rgba.width)
        let height = Int(rgba.height)
        guard let provider = CGDataProvider(data: rgba.data as CFData),
              let image = CGImage(
                  width: width,
                  height: height,
                  bitsPerComponent: 8,
                  bitsPerPixel: 32,
                  bytesPerRow: width * 4,
                  space: CGColorSpaceCreateDeviceRGB(),
                  bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.noneSkipLast.rawValue),
                  provider: provider,
                  decode: nil,
                  shouldInterpolate: false,
                  intent: .defaultIntent
              ) else { return nil }
        return UIImage(cgImage: image).jpegData(compressionQuality: CGFloat(quality))
    }
}

extension CameraService: AVCaptureVideoDataOutputSampleBufferDelegate {
    func captureOutput(_ output: AVCaptureOutput, didOutput sampleBuffer: CMSampleBuffer, from connection: AVCaptureConnection) {
        timelapse.append(sampleBuffer)
        analyze(sampleBuffer)
    }
}

extension CameraService: AVCapturePhotoCaptureDelegate {
    func photoOutput(_ output: AVCapturePhotoOutput, didFinishProcessingPhoto photo: AVCapturePhoto, error: Error?) {
        let callback = pendingCapture
        pendingCapture = nil
        guard error == nil, let data = photo.fileDataRepresentation(), let image = UIImage(data: data) else {
            callback?(nil)
            return
        }
        // 회전 정보(EXIF)를 픽셀에 반영해 똑바로 세운 JPEG으로 다시 만든다.
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let upright = UIGraphicsImageRenderer(size: image.size, format: format).image { _ in
            image.draw(in: CGRect(origin: .zero, size: image.size))
        }
        guard let jpeg = upright.jpegData(compressionQuality: 0.9) else {
            callback?(nil)
            return
        }
        callback?(IosCapturedPhoto(jpeg: jpeg, width: Int32(upright.size.width), height: Int32(upright.size.height)))
    }
}

/// AVCaptureVideoPreviewLayer를 바탕 레이어로 쓰는 뷰. 전면 카메라 프리뷰는 자동으로 좌우 반전된다.
final class PreviewView: UIView {
    override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }

    var previewLayer: AVCaptureVideoPreviewLayer {
        // swiftlint:disable:next force_cast
        layer as! AVCaptureVideoPreviewLayer
    }
}

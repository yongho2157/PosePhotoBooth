import Shared
import SwiftUI
import UIKit

struct ComposeView: UIViewControllerRepresentable {
    let camera: CameraService

    func makeUIViewController(context: Self.Context) -> UIViewController {
        MainViewControllerKt.MainViewController(
            vision: camera,
            capturer: camera,
            decoder: camera,
            timelapse: camera.timelapse,
            previewView: camera.previewView
        )
    }

    func updateUIViewController(_ uiViewController: UIViewController, context: Self.Context) {}
}

struct ContentView: View {
    @State private var camera = CameraService()

    var body: some View {
        ComposeView(camera: camera)
            .ignoresSafeArea()
            .statusBarHidden(true)
            .persistentSystemOverlays(.hidden)
            .onAppear {
                // 부스 모드: 화면이 꺼지지 않게 한다.
                UIApplication.shared.isIdleTimerDisabled = true
            }
    }
}

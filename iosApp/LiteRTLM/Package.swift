// swift-tools-version: 5.9
// LiteRT-LM v0.21.0의 Swift API를 담은 로컬 패키지.
//
// 공식 패키지(https://github.com/google-ai-edge/LiteRT-LM)를 Xcode에 바로 넣으면 저장소 전체를 받느라
// 한 시간 넘게 걸리고 Git LFS가 없으면 실패한다. 그래서 MediaPipeVision처럼 필요한 부분만 로컬 패키지로 둔다.
// - Sources/LiteRTLM: 공식 저장소 v0.21.0의 swift/ 폴더(테스트와 apple_fm 제외) 그대로
// - CLiteRTLM.xcframework: 공식 릴리스의 iOS용 바이너리(약 100MB). 저장소에는 넣지 않고
//   fetch-xcframework.sh로 받는다.
// 버전을 올릴 때는 README.md를 본다.

import PackageDescription

let package = Package(
  name: "LiteRTLM",
  platforms: [
    .iOS(.v15)
  ],
  products: [
    .library(name: "LiteRTLM", targets: ["LiteRTLM"])
  ],
  targets: [
    .binaryTarget(name: "CLiteRTLM", path: "CLiteRTLM.xcframework"),
    .target(name: "LiteRTLM", dependencies: ["CLiteRTLM"], path: "Sources/LiteRTLM"),
  ]
)

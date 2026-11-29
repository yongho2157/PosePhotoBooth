// swift-tools-version: 5.8

// MediaPipe Tasks Vision 1.2.3을 로컬 경로 패키지로 감싼다.
//
// 원본: https://github.com/google-ai-edge/mediapipe/blob/v1.2.3/Package.swift
// 원본 패키지는 링커에 -all_load(unsafeFlags)를 넘기는데, Xcode는 원격 패키지의 unsafeFlags를 막는다
// (원본 주석도 로컬 경로로 참조하라고 안내한다). 그래서 Vision에 필요한 부분만 남겨 여기 둔다.
// 바이너리는 SPM이 아래 URL에서 체크섬을 확인하며 받는다. 버전을 올릴 때는 원본 Package.swift의
// URL과 체크섬을 그대로 옮긴다.

import PackageDescription

let package = Package(
    name: "MediaPipeVision",
    platforms: [
        .iOS(.v15)
    ],
    products: [
        .library(
            name: "MediaPipeTasksVision",
            targets: [
                "MediaPipeTasksVision",
                "MediaPipeTasksCommon",
            ]
        ),
    ],
    targets: [
        .binaryTarget(
            name: "MediaPipeTasksCommonBinary",
            url: "https://dl.google.com/cpdc/20261111-125016/MediaPipeTasksCommon-1.2.3.xcframework.zip",
            checksum: "39990d7ff26dedeef5e0f43e7a8656ead9219b52133ae390af5e9ffcfa208b1f"
        ),
        .binaryTarget(
            name: "MediaPipeTaskGraphsBinary",
            url: "https://dl.google.com/cpdc/20261111-125016/MediaPipeTaskGraphs-1.2.3.xcframework.zip",
            checksum: "706d2c894767e281ac5c02c27f1f4bba3c1f88b25a1a0ef51d134685ae30e05c"
        ),
        .binaryTarget(
            name: "MediaPipeTasksVision",
            url: "https://dl.google.com/cpdc/20261111-125016/MediaPipeTasksVision-1.2.3.xcframework.zip",
            checksum: "5b420e4ce53681dbccc1b7ddcda3bd90a84d3e8c5f5b465abf02968d5155ceb1"
        ),
        .target(
            name: "MediaPipeTasksCommon",
            dependencies: [
                "MediaPipeTasksCommonBinary",
                "MediaPipeTaskGraphsBinary",
                "MediaPipeTasksVision",
            ],
            resources: [
                .copy("PrivacyInfo.xcprivacy"),
            ],
            linkerSettings: [
                // C++ 계산기 등록 생성자(REGISTER_CALCULATOR)가 링커에서 빠지지 않게 한다.
                .unsafeFlags(["-Xlinker", "-all_load"]),
                .linkedLibrary("c++"),
                .linkedLibrary("sqlite3"),
                .linkedFramework("Accelerate"),
                .linkedFramework("AVFoundation"),
                .linkedFramework("CoreMedia"),
                .linkedFramework("AudioToolbox"),
                .linkedFramework("CoreGraphics"),
                .linkedFramework("CoreImage"),
                .linkedFramework("CoreVideo"),
                .linkedFramework("QuartzCore"),
            ]
        ),
    ]
)

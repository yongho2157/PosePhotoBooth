# 포즈부스 (AI 포즈 미션 미니 포토부스, 피지컬미디어 9조)

사람이 다가오면 설 자리를 안내하고 '만세' 같은 포즈 미션을 냅니다. 미션을 1초 유지하면 3·2·1 카운트다운 뒤 자동으로 찍습니다. 엄지 업이면 흑백 사진이 감열 프린터로 나오고, 손바닥을 보이면 다시 찍습니다.

이 저장소는 **패드 앱**(iPad 주 기기, 갤럭시 탭 예비)입니다. 진행은 ESP32가 정하고, 패드는 카메라·인식·화면·출력 이미지 만들기와 BLE 센트럴을 맡습니다. 영상은 패드 밖으로 보내지 않고 BLE로는 인식 결과와 출력용 흑백 이미지만 보냅니다.

```
[iPad 앱] --BLE--> [ESP32 DevKitC V4] --UART--> [감열 프린터]
```

## 구조

```
PosePhotoBooth/
├─ shared/                          # KMP 공유 모듈(Compose Multiplatform UI 포함)
│  └─ src/
│     ├─ commonMain/kotlin/com/yongho/posephotobooth/
│     │  ├─ App.kt                  # 진입점
│     │  ├─ model/                  # Landmark, VisionFrame, Mission, BoothState, Guide, 설정
│     │  ├─ booth/                  # BoothViewModel, 상태별 인식 모드(VisionModes)
│     │  ├─ ble/                    # Protocol, BoothLink, KableBoothLink, MockBoothLink, PhotoReceiver
│     │  ├─ vision/                 # VisionEngine 등 플랫폼 인터페이스, MissionJudge, PositionGuide
│     │  ├─ photo/                  # PrintImageEncoder(자르기·축소·흑백·보정·디더링·패킹), Bmp
│     │  ├─ log/                    # ExperimentLogger (CSV)
│     │  ├─ platform/               # AppStorage, SettingsStore
│     │  ├─ cloud/                  # CloudUploader (1단계 스텁)
│     │  └─ ui/                     # 상태별 화면, 디버그 오버레이, 설정 화면
│     ├─ commonTest/                # Protocol, PrintImageEncoder, MissionJudge, PositionGuide, Mock 전체 흐름 테스트
│     ├─ androidMain/               # CameraX + MediaPipe, 파일 저장, BLE MTU 설정
│     └─ iosMain/                   # Swift 구현을 받는 연결부(NSData ↔ ByteArray), UIKitView 프리뷰
├─ androidApp/                      # Android 앱(MainActivity, 권한 요청, 매니페스트)
├─ iosApp/                          # Xcode 프로젝트. Swift: CameraService(AVFoundation + MediaPipe)
└─ models/                          # MediaPipe 모델 파일. Android assets와 iOS 앱 번들이 함께 쓴다.
```

지시서의 `composeApp/`은 최신 KMP 마법사 구조에 맞춰 `shared/`(공유 코드) + `androidApp/`(Android 앱)으로 나뉘어 있습니다.

## 실제 쓴 버전

| 항목 | 버전 |
|---|---|
| Kotlin | 2.4.21 |
| Compose Multiplatform | 1.12.2 (material3 1.12.0-alpha03) |
| Android Gradle Plugin | 9.1.1 |
| Gradle | 9.5.1 |
| JDK | 21 (Zulu) |
| Android compileSdk / targetSdk / minSdk | 37 / 37 / 24 |
| androidx lifecycle (KMP) | 2.11.0 |
| kotlinx-coroutines | 1.11.0 |
| kotlinx-io | 0.9.3 |
| Kable (BLE) | 0.46.0 |
| CameraX | 1.7.0 |
| MediaPipe tasks-vision (Android) | 1.2.3 |
| MediaPipeTasksVision (iOS, Swift Package Manager, 로컬 래퍼 `iosApp/MediaPipeVision`) | 1.2.3 |
| MediaPipe 모델 | `pose_landmarker_lite.task`, `gesture_recognizer.task` (float16/latest) |
| Xcode / iOS SDK | 27.2 |
| iOS 최소 버전 | 17.0 (`AVCaptureDevice.RotationCoordinator` 때문) |

버전은 `gradle/libs.versions.toml`에 고정돼 있습니다.

MediaPipe iOS 메모:
- CocoaPods 배포는 중단(deprecated)돼 Swift Package Manager로 넣었습니다.
- 공식 패키지는 링커에 `-all_load`(unsafeFlags)를 넘기는데, Xcode는 원격 패키지의 unsafeFlags를 막습니다(버전으로 걸어도, 커밋으로 걸어도 막힘). 그래서 공식 Package.swift에서 Vision에 필요한 부분만 남긴 **로컬 패키지 `iosApp/MediaPipeVision`**을 씁니다. 바이너리는 SPM이 Google 서버에서 체크섬을 확인하며 받습니다. 버전을 올릴 때는 공식 Package.swift의 URL과 체크섬을 옮기면 됩니다.
- `-all_load`가 정적 Kotlin 프레임워크(Compose의 Skiko 포함)까지 끌어와 심볼이 중복되므로, Kotlin 프레임워크는 **동적(dynamic)**으로 만듭니다(`shared/build.gradle.kts`의 `isStatic = false`).

## 실행 방법

### Android (갤럭시 탭)

1. Android Studio에서 프로젝트를 열거나 터미널에서 빌드합니다.
   ```sh
   ./gradlew :androidApp:installDebug
   ```
2. 처음 실행하면 카메라와 근처 기기(블루투스) 권한을 묻습니다. Android 11 이하는 위치 권한을 묻습니다(BLE 스캔에 필요).
3. 앱은 가로로 고정되고 화면이 꺼지지 않습니다.

### iPad

1. `iosApp/iosApp.xcodeproj`를 Xcode로 엽니다. 처음 열면 MediaPipe 바이너리를 받느라 시간이 조금 걸립니다.
2. Signing & Capabilities에서 Team을 고릅니다(또는 `iosApp/Configuration/Config.xcconfig`의 `TEAM_ID`를 채웁니다).
3. iPad를 연결하고 실행합니다. Kotlin 프레임워크는 빌드 단계에서 Gradle이 자동으로 만듭니다.
4. 처음 실행하면 카메라와 블루투스 권한을 묻습니다.

> **무료 Apple ID 서명은 7일 뒤 만료됩니다.** 만료되면 앱이 열리지 않으니 **발표 직전에 다시 설치**하세요.

시뮬레이터에는 카메라가 없습니다. 시뮬레이터 빌드에서는 촬영 대신 시험용 그림을 쓰므로, Mock 모드 + "인식 없이 자동 성공"으로 흐름과 출력 이미지까지 확인할 수 있습니다. Android 에뮬레이터의 가상 카메라는 정지 사진 촬영이 10초 넘게 걸려서 사진 전송이 늦을 수 있습니다(실제 기기는 문제없음).

### 테스트

```sh
./gradlew :shared:testAndroidHostTest      # JVM
./gradlew :shared:iosSimulatorArm64Test    # iOS 시뮬레이터
```

## 운영

- **설정 화면**: 화면 **오른쪽 위 모서리를 길게 누르면** 열립니다. 손님은 버튼 없이 손동작과 리모컨으로 진행하고, 설정 화면은 운영자만 씁니다.
- 설정 화면에서 바꿀 수 있는 것: 실제/Mock 전환, 실험 조건(CONFIG: 1초 유지 규칙, 설 자리 안내, LED, 미션 고정, N/K), 디더링 방식(오차 확산/순서 디더링), 밝기·대비·감마, 출력 좌우 반전, 판정 문턱값, 디버그 오버레이, 로그, 시행 기록(시행 시작/성공/실패).
- 설정은 문서 폴더의 `settings.properties`에 저장돼 다음 실행에도 유지됩니다.
- **iPad 고정**: 설정 > 손쉬운 사용 > 사용법 유도(Guided Access)를 켜고, 앱에서 측면 버튼을 세 번 눌러 시작하면 다른 앱으로 나갈 수 없습니다.

### Mock 모드 (ESP32 없이 개발)

`MockBoothLink`가 ESP32 상태 머신을 흉내 냅니다. 첫 실행 기본값이 Mock 모드입니다.

- 3초 뒤 사람이 온 것으로 보고 GUIDE → 설 자리 OK가 유지되면 MISSION(만세/하트/브이 중 무작위) → 최근 N개 중 K개 성공이면 COUNTDOWN 3·2·1 → CAPTURE → REVIEW에서 엄지 업이면 SEND_PHOTO(실제로 프레임을 만들고 CRC를 확인) → PRINT_DONE → 5초 뒤 IDLE.
- REVIEW에서 손바닥이면 새 미션으로 돌아갑니다.
- 1단계에는 웃음 인식이 없어 무작위 미션에서 "활짝 웃기"는 빠집니다(미션 고정으로는 고를 수 있음).
- "Mock: 인식 없이 자동 성공"을 켜면 카메라 없이도 흐름이 끝까지 돕니다. "Mock 리모컨 RESET"은 리모컨 초기화 버튼을 흉내 냅니다.

### ESP32 없이 BLE 시험하기

ESP32 펌웨어가 준비되기 전에는 **다른 안드로이드 폰의 nRF Connect** 앱으로 GATT 서버를 만들어 실제 모드를 시험할 수 있습니다.

1. nRF Connect > Configure GATT server에서 서비스 `7dcf431a-8d39-4953-81bd-9b8bf1b34a6e`를 만들고 아래 특성을 넣습니다.

   | 이름 | UUID | 속성 |
   |---|---|---|
   | RESULT | `1827062a-d803-4d55-8c01-555d4d99b20e` | Write Without Response |
   | COMMAND | `56d3cdc8-21ea-48d0-8b16-47a857351308` | Notify (+ CCCD 디스크립터) |
   | PHOTO | `fcce1807-016a-4a7b-86e8-20953f0f6025` | Write |
   | CONFIG | `ccfe66cd-b13e-4fd6-a00c-9a9464833159` | Write |

2. Advertiser에서 광고 데이터에 **서비스 UUID를 넣어** 광고합니다(이름은 `POSEBOOTH-9`). 패드는 서비스 UUID로 거르기 때문에 UUID가 광고에 없으면 찾지 못합니다.
3. 패드 설정에서 Mock 모드를 끕니다. 상단 상태 바가 "BLE · 연결됨"이 되면 RESULT 쓰기가 초당 10번 들어오는지 nRF Connect 로그로 확인합니다.
4. COMMAND 특성 값으로 `01 01`(STATE GUIDE), `02 01`(MISSION 만세), `04`(CAPTURE), `05 01`(SEND_PHOTO job 1) 등을 Notify로 보내 화면이 바뀌는지 봅니다.

규약 전체는 `shared/src/commonMain/kotlin/com/yongho/posephotobooth/ble/Protocol.kt`에 있습니다. ESP32 쪽 PHOTO 수신 확인 로직은 `PhotoReceiver.kt`를 참고하세요.

## 실험 로그

- CSV 한 줄에 사건 하나. 세션마다 파일 하나: `logs/posebooth_<yyyyMMdd-HHmmss>.csv` (시각은 UTC).
- 열: `timestamp, sessionId, trialNo, event, state, missionId, match, score, gesture, smile, guide, people, holdRule, guideOn, ledOn, dither, extra`
- RESULT는 값이 바뀔 때만 기록하고, "RESULT 10Hz 전부 기록"을 켜면 모두 기록합니다.
- PHOTO_END의 `extra`에 바이트 수와 전송 시간(ms), PRINT_DONE의 `extra`에 촬영부터 출력까지 걸린 시간이 들어갑니다.
- **iPad**: 파일 앱 > 나의 iPad > 포즈부스 > logs. 설정 화면의 "로그 내보내기"로 공유 시트를 열 수도 있습니다.
- **Android**: `Android/data/com.yongho.posephotobooth/files/logs/` (USB로 꺼내거나 "로그 내보내기"로 공유).

## 좌표와 좌우 규칙

- 인식 좌표(`VisionFrame`)는 항상 **카메라 원본 기준**(좌우 반전 안 함, 회전은 반영해 똑바로 세움)입니다. 프리뷰만 거울처럼 반전되고, 관절 오버레이는 그릴 때 반전합니다.
- 설 자리 안내의 LEFT/RIGHT는 **사용자가 움직일 방향**입니다. 원본 영상에서 어깨 중심 x < 0.40이면 사용자는 자기 오른쪽에 치우쳐 서 있으므로(반전 화면에서는 오른쪽에 보임) "왼쪽으로 조금"을 띄웁니다.
- 출력 사진은 기본으로 좌우 반전해서 프리뷰와 같게(사용자가 본 그대로) 나옵니다. 설정에서 끌 수 있습니다.

## 2단계 이후 (자리만 있음)

- 웃음 인식: `VisionMode.FACE`와 `VisionFrame.smile`, 판정(`Mission.SMILE`, 문턱값 0.8)은 준비돼 있고 인식 구현이 `TODO`입니다. ML Kit Face Detection(`smilingProbability`)이 기본안이고, iOS 연동이 어려우면 MediaPipe Face Landmarker blendshape로 대체합니다.
- 컬러 원본 클라우드 업로드와 QR: `CloudUploader` 인터페이스와 스텁(`NoopCloudUploader`)만 있습니다. 저장소 후보는 **Supabase Storage**(서명 URL에 만료 시간 지정 가능)와 **Firebase Storage**입니다. 개인 정보는 받지 않습니다.
- 사람 위치 기준 자르기, 사진 아래 미션 이름·날짜 비트맵(START 프레임의 height만 바꾸면 됨), 포즈 모델 lite/full 선택, 분석 프레임 간격 조정.

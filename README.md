# 포즈부스 (AI 포즈 미션 미니 포토부스, 피지컬미디어 9조)

사람이 다가오면 설 자리를 안내하고, 인원수(혼자·둘이·여럿이)에 맞는 포즈 미션을 냅니다. 미션을 1초 유지하면(또는 10초가 지나면) 3·2·1 카운트다운 뒤 자동으로 찍습니다. 이렇게 **4컷**을 찍은 뒤 네 장이 담긴 미리보기에서 "출력하기"(또는 엄지 업)를 하면 흑백 네컷 스트립이 감열 프린터로 나옵니다. 사진과 찍는 모습 타임랩스는 QR로 받을 수 있습니다.

ESP32가 컷 명령(`CUT`)을 보내지 않으면 예전처럼 한 장 모드(찍고 → 엄지 업 출력 / 손바닥 다시 찍기)로 동작합니다. 펌웨어 작업은 [`docs/firmware-8cuts.md`](docs/firmware-8cuts.md)에 있습니다.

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
│     │  ├─ recommend/              # 포즈 추천: PoseContext, MissionFit, LiveRecommender (+ 언어 모델 시험: 프롬프트, LlmBench)
│     │  ├─ photo/                  # PrintImageEncoder(자르기·축소·흑백·보정·디더링·패킹), Bmp
│     │  ├─ log/                    # ExperimentLogger (CSV)
│     │  ├─ platform/               # AppStorage, SettingsStore
│     │  ├─ cloud/                  # CloudUploader, SupabaseUploader (사진·타임랩스 올리기)
│     │  ├─ qr/                     # QrCode (QR 인코더)
│     │  └─ ui/                     # 상태별 화면, 디버그 오버레이, 설정 화면
│     ├─ commonTest/                # Protocol, PrintImageEncoder, MissionJudge, PositionGuide, Mock 전체 흐름 테스트
│     ├─ androidMain/               # CameraX + MediaPipe, 파일 저장, BLE MTU 설정
│     └─ iosMain/                   # Swift 구현을 받는 연결부(NSData ↔ ByteArray), UIKitView 프리뷰
├─ androidApp/                      # Android 앱(MainActivity, 권한 요청, 매니페스트)
├─ iosApp/                          # Xcode 프로젝트. Swift: CameraService(AVFoundation + MediaPipe)
├─ firmware/posebooth_main/         # ESP32 펌웨어(Arduino 스케치). 설명은 docs/firmware-main.md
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
| Ktor client (Supabase 업로드) | 3.2.3 |
| CameraX | 1.7.0 |
| MediaPipe tasks-vision (Android) | 1.2.3 |
| MediaPipeTasksVision (iOS, Swift Package Manager, 로컬 래퍼 `iosApp/MediaPipeVision`) | 1.2.3 |
| MediaPipe 모델 | `pose_landmarker_lite.task`, `gesture_recognizer.task` (float16/latest) |
| LiteRT-LM (iOS, 로컬 패키지 `iosApp/LiteRTLM`, 언어 모델 시험용) | 0.21.0 |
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

1. 저장소를 새로 받은 컴퓨터라면 먼저 `sh iosApp/LiteRTLM/fetch-xcframework.sh`를 한 번 실행합니다(약 100MB). 이 바이너리는 git에 올리지 않아서, 없으면 빌드가 되지 않습니다.
2. `iosApp/iosApp.xcodeproj`를 Xcode로 엽니다. 처음 열면 MediaPipe 바이너리를 받느라 시간이 조금 걸립니다.
3. Signing & Capabilities에서 Team을 고릅니다(또는 `iosApp/Configuration/Config.xcconfig`의 `TEAM_ID`를 채웁니다).
4. iPad를 연결하고 실행합니다. Kotlin 프레임워크는 빌드 단계에서 Gradle이 자동으로 만듭니다.
5. 처음 실행하면 카메라와 블루투스 권한을 묻습니다.

> **무료 Apple ID 서명은 7일 뒤 만료됩니다.** 만료되면 앱이 열리지 않으니 **발표 직전에 다시 설치**하세요.

시뮬레이터에는 카메라가 없습니다. 시뮬레이터 빌드에서는 촬영 대신 시험용 그림을 쓰므로, Mock 모드 + "인식 없이 자동 성공"으로 흐름과 출력 이미지까지 확인할 수 있습니다. Android 에뮬레이터의 가상 카메라는 정지 사진 촬영이 10초 넘게 걸려서 사진 전송이 늦을 수 있습니다(실제 기기는 문제없음).

### 테스트

```sh
./gradlew :shared:testAndroidHostTest      # JVM
./gradlew :shared:iosSimulatorArm64Test    # iOS 시뮬레이터
```

## 운영

- **설정 화면**: 화면 **오른쪽 위 모서리를 길게 누르면** 열립니다. 손님은 버튼 없이 손동작과 리모컨으로 진행하고, 설정 화면은 운영자만 씁니다.
- 설정 화면에서 바꿀 수 있는 것: 실제/Mock 전환, 실험 조건(CONFIG: 1초 유지 규칙, 설 자리 안내, LED, 미션 고정, N/K), 포즈 고르기(무작위/상황 추천)와 부스 기록 지우기, 디더링 방식(오차 확산/순서 디더링), 밝기·대비·감마, 출력 좌우 반전, 판정 문턱값, 디버그 오버레이, 로그, 시행 기록(시행 시작/성공/실패).
- 설정은 문서 폴더의 `settings.properties`에 저장돼 다음 실행에도 유지됩니다.
- **iPad 고정**: 설정 > 손쉬운 사용 > 사용법 유도(Guided Access)를 켜고, 앱에서 측면 버튼을 세 번 눌러 시작하면 다른 앱으로 나갈 수 없습니다.

### Mock 모드 (ESP32 없이 개발)

`MockBoothLink`가 ESP32 상태 머신을 흉내 냅니다. 첫 실행 기본값이 Mock 모드입니다.

- 3초 뒤 사람이 온 것으로 보고 GUIDE → 설 자리 OK가 유지되면 [CUT n/4 → MISSION(최근 인원수로 혼자·둘이·여럿이 묶음을 정하고 그 안에서 한 판에 겹치지 않게 무작위) → 최근 N개 중 K개 성공 또는 10초 지남 → COUNTDOWN 3·2·1 → CAPTURE] × 4 → REVIEW(패드가 네 장을 찍은 순서대로 골라 둠, 엄지 업 또는 "출력하기") → SEND_PHOTO(네컷 스트립 384×1216, 실제로 프레임을 만들고 CRC를 확인) → 5%마다 PRINT_PROGRESS → PRINT_DONE → 5초 뒤 IDLE.
- **손님 진행 순서(패드 화면)**: ① 프레임 고르기 → ② 촬영 → ③ 사진 고르기 → ④ 필터 고르기 → ⑤ 출력·QR. ①은 ESP32가 GUIDE로 넘어온 뒤 패드가 먼저 보여 주는 화면이고, "다음"을 누르거나 30초가 지날 때까지 패드가 자리 안내 결과를 보내지 않아 촬영이 시작되지 않습니다(펌웨어는 그대로). ③④는 REVIEW 안에서 패드가 혼자 합니다. 필터와 프레임은 QR로 받는 컬러 네컷에 들어가고 인쇄는 흑백입니다. 실험 조건에서 "설 자리 안내"를 끄면 ESP32가 GUIDE를 건너뛰므로 ①도 건너뜁니다. PNG 프레임은 [`docs/custom-frame.md`](docs/custom-frame.md).
- 화면은 가로·세로 모두 됩니다(iPad). 세로로 두면 안내판이 카메라 아래로 가고 고르기·출력·완료 화면이 위아래로 쌓입니다.
- REVIEW에서 손바닥이면 새 미션으로 돌아갑니다.
- 설정의 **포즈 고르기**가 `상황 추천`(기본)이면 패드가 고른 미션을 CONFIG의 `missionMode`로 알려 주고, Mock과 ESP32는 그 번호로 미션을 냅니다([실시간 포즈 추천](#실시간-포즈-추천)). 카메라에 사람이 안 보이거나 `무작위`로 두면 위의 무작위 규칙 그대로입니다.
- 웃음 인식이 아직 없어 무작위 미션에서 "활짝 웃기"는 빠집니다(미션 고정으로는 고를 수 있음).
- 미션 목록과 번호, 인원수로 고르는 규칙은 [`docs/firmware-missions.md`](docs/firmware-missions.md)에 있습니다. 2인·단체 포즈의 거리 기준은 설정 화면의 "포즈 판정 여유" 하나로 함께 조정합니다.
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
4. COMMAND 특성 값으로 `01 01`(STATE GUIDE), `02 01`(MISSION 만세), `04`(CAPTURE), `05 01`(SEND_PHOTO job 1), `0B 01 32`(PRINT_PROGRESS job 1, 50%) 등을 Notify로 보내 화면이 바뀌는지 봅니다.

규약 전체는 `shared/src/commonMain/kotlin/com/yongho/posephotobooth/ble/Protocol.kt`에 있습니다(v0.5). v0.5의 리모컨 키(KEY 명령)는 [`docs/firmware-main.md`](docs/firmware-main.md)의 "IR 리모컨", v0.4의 8컷 촬영은 [`docs/firmware-8cuts.md`](docs/firmware-8cuts.md), v0.3의 인원별 미션은 [`docs/firmware-missions.md`](docs/firmware-missions.md)를 보세요. ESP32 쪽 PHOTO 수신 확인 로직은 `PhotoReceiver.kt`를 참고하세요. v0.2에서 추가된 인쇄 진행률 알림의 펌웨어 작업은 [`docs/firmware-print-progress.md`](docs/firmware-print-progress.md)에 있습니다.

## 실험 로그

- CSV 한 줄에 사건 하나. 세션마다 파일 하나: `logs/posebooth_<yyyyMMdd-HHmmss>.csv` (시각은 UTC).
- 열: `timestamp, sessionId, trialNo, event, state, missionId, match, score, gesture, smile, guide, people, holdRule, guideOn, ledOn, dither, extra`
- RESULT는 값이 바뀔 때만 기록하고, "RESULT 10Hz 전부 기록"을 켜면 모두 기록합니다.
- PHOTO_END의 `extra`에 바이트 수와 전송 시간(ms), PRINT_DONE의 `extra`에 촬영부터 출력까지 걸린 시간이 들어갑니다.
- TIMELAPSE의 `extra`에 성공 여부·마무리 시간·파일 경로, UPLOAD의 `extra`에 성공 여부·걸린 시간·파일·바이트 수가 들어갑니다.
- MISSION_END는 미션이 끝날 때마다 남습니다. `extra`에 성공 여부(`ok`), 걸린 시간(`ms`), 누가 골랐는지(`by` = `recommend`·`random`·`fixed`), 그때의 모습(인원·간격·머리 위 여백 등)이 들어가 무작위와 추천을 비교할 수 있습니다. RECOMMEND는 패드가 ESP32에 미션을 알릴 때 남습니다.
- **iPad**: 파일 앱 > 나의 iPad > 포즈부스 > logs. 설정 화면의 "로그 내보내기"로 공유 시트를 열 수도 있습니다.
- **Android**: `Android/data/com.yongho.posephotobooth/files/logs/` (USB로 꺼내거나 "로그 내보내기"로 공유).

## 좌표와 좌우 규칙

- 인식 좌표(`VisionFrame`)는 항상 **카메라 원본 기준**(좌우 반전 안 함, 회전은 반영해 똑바로 세움)입니다. 프리뷰만 거울처럼 반전되고, 관절 오버레이는 그릴 때 반전합니다.
- 설 자리 안내의 LEFT/RIGHT는 **사용자가 움직일 방향**입니다. 원본 영상에서 어깨 중심 x < 0.40이면 사용자는 자기 오른쪽에 치우쳐 서 있으므로(반전 화면에서는 오른쪽에 보임) "왼쪽으로 조금"을 띄웁니다.
- 출력 사진은 기본으로 좌우 반전해서 프리뷰와 같게(사용자가 본 그대로) 나옵니다. 설정에서 끌 수 있습니다.

## 타임랩스와 사진 받기 QR

- **타임랩스**: 첫 미션부터 출력 시작까지 인식용 카메라 프레임을 0.5초마다 한 장씩 골라 15fps MP4로 묶습니다(7.5배속, 긴 변 720px, 출력과 같은 좌우 반전). 다시 찍기는 같은 영상에 이어 담고, 출력 전에 처음 화면으로 돌아가면 버립니다. 파일은 `timelapse/posebooth_<세션>_<n>.mp4`이고 설정 화면의 "마지막 타임랩스 내보내기"로 꺼낼 수 있습니다. 구현은 iPad `TimelapseWriter.swift`(AVAssetWriter), Android `AndroidTimelapse.kt`(MediaCodec)입니다.
- **QR**: 출력하는 동안 컬러 네컷 한 장(`strip.jpg`)과 타임랩스를 Supabase Storage에 올리고, 완료 화면에 다운로드 페이지(`docs/download/index.html`) QR을 띄웁니다. 완료 화면은 손님이 "완료"를 누를 때까지 떠 있습니다. QR 인코더는 직접 구현했습니다(`qr/QrCode.kt`). 설정 방법은 [`docs/cloud-setup.md`](docs/cloud-setup.md)에 있습니다. 설정이 비어 있으면 QR 없이 출력만 합니다.

## 실시간 포즈 추천

패드가 서 있는 모습(인원, 간격, 머리 위 여백, 카메라와의 거리)을 보고 컷마다 미션을 골라 ESP32에 알려 줍니다(CONFIG의 `missionMode`, 펌웨어는 그대로). 자리 잡는 동안 "지금 어울리는 포즈"가 계속 바뀌고 촬영이 시작될 때 정해집니다. 어깨동무와 만세의 조건은 COCO 사진에 이 앱의 판정 코드를 돌려 학습한 식이고, 나머지는 판정 규칙과 부스에서 쌓는 성공 기록을 씁니다. 설정 화면 **포즈 고르기**에서 `무작위`와 `상황 추천`을 바꿀 수 있고, 어느 쪽이든 미션 성공 여부가 로그(`MISSION_END`)에 남아 둘을 비교할 수 있습니다. 조건, 근거 수치, 한계는 [`docs/pose-live-recommender.md`](docs/pose-live-recommender.md)에 있습니다.

## 포즈 추천 모델 (시험 단계)

미션을 무작위로 뽑는 대신 패드 안의 작은 언어 모델(LiteRT-LM + Gemma 3 270M)이 인원·간격·키 차이를 보고 고르게 하려는 작업입니다. 설정 화면의 **포즈 추천 모델 (시험)** 버튼으로 이 iPad에서 시간·메모리·포즈 인식 속도를 재는 것까지 들어 있습니다. 시험 결과 추천 한 번에 2.5초가 걸리고 고른 포즈가 상황과 무관해서 촬영에는 쓰지 않고, 위의 실시간 포즈 추천을 씁니다. 패키지 추가와 모델 파일 넣는 방법, 결과 읽는 법은 [`docs/pose-recommender.md`](docs/pose-recommender.md)에 있습니다.

## 2단계 이후 (자리만 있음)

- 웃음 인식: `VisionMode.FACE`와 `VisionFrame.smile`, 판정(`Mission.SMILE`, 문턱값 0.8)은 준비돼 있고 인식 구현이 `TODO`입니다. ML Kit Face Detection(`smilingProbability`)이 기본안이고, iOS 연동이 어려우면 MediaPipe Face Landmarker blendshape로 대체합니다.
- 출력 스트립에 QR 인쇄: QR id는 첫 미션 때 정해지므로 스트립 아래 칸에 그려 넣을 수 있습니다(`PrintImageEncoder.encodeStrip`).
- 스트립 프레임 B~D(필름·체커·낙서)와 프레임 고르기 화면, 컷 라벨에 미션 이름(한글 비트맵 글꼴 필요).
- 사람 위치 기준 자르기, 포즈 모델 lite/full 선택, 분석 프레임 간격 조정.

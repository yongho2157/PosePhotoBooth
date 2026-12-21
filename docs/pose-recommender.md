# 포즈 추천 모델 시험 (패드 안 언어 모델)

지금 부스는 ESP32가 인원 묶음 안에서 미션을 **무작위**로 고릅니다. 이것을 패드 안에서 도는 작은 언어 모델이 "지금 서 있는 모습"을 보고 고르게 바꾸려는 작업의 **첫 단계**입니다. 이 단계에서는 촬영 흐름은 그대로 두고, 설정 화면에서 **이 iPad가 모델을 감당하는지**만 잽니다.

```
카메라 → MediaPipe(관절) → PoseContext(인원·간격·키 차이·거리·머리 위 여백)
       → RecommendPrompt(영어 글 + 후보 미션 번호) → 언어 모델(LiteRT-LM) → 미션 번호
                                                     └ 실패·엉뚱한 답이면 후보 중 무작위
```

- 영상과 관절 좌표는 모델에 넣지 않습니다. 숫자 몇 개를 글로 바꾼 상황 요약만 넣습니다.
- 모델은 **판정할 수 있는 미션 번호 중 하나**만 고릅니다(`Mission.randomPool`에서 이번 판에 낸 것을 뺀 후보). 화면 문구는 지금처럼 앱이 띄웁니다.
- 서버도, 인터넷도, 호출 요금도 없습니다.

## 준비 (한 번만)

### 1. Xcode에 LiteRTLM 패키지 추가

1. `iosApp/iosApp.xcodeproj`를 열고 **File › Add Package Dependencies…**
2. 오른쪽 위 검색 칸에 `https://github.com/google-ai-edge/LiteRT-LM.git`
3. **Dependency Rule**은 **Exact Version `0.21.0`** (코드를 이 버전의 API에 맞춰 썼습니다)
4. 제품 목록에서 **LiteRTLM**만 `iosApp` 타깃에 추가합니다(`LiteRTLMFoundationModels`는 필요 없음).

패키지를 추가하기 전에도 앱은 그대로 빌드됩니다(`LlmService.swift`가 `#if canImport(LiteRTLM)`으로 감싸져 있음). 그때는 시험 버튼이 "모델 실행 라이브러리가 없어요"라고 알려 줍니다.

`no such module LiteRTLM`이 나오면: 프로젝트 › iosApp 타깃 › General › **Frameworks, Libraries, and Embedded Content**의 `+`에서 LiteRTLM을 넣습니다.

### 2. 모델 파일 받기

| 모델 | 파일 | 크기 | 받는 곳 |
|---|---|---|---|
| **Gemma 3 270M** (먼저 이것) | `gemma3-270m-it-q8.litertlm` | 304 MB | <https://huggingface.co/litert-community/gemma-3-270m-it> › Files |

- Hugging Face에 (무료) 로그인하고 Gemma 약관에 동의해야 받을 수 있습니다.
- 이름에 `mediatek`·`qualcomm`이 붙은 파일과 `.task` 파일은 안드로이드 칩·웹용입니다. 받지 마세요.
- FunctionGemma 270M은 크기와 구조가 같아 속도·메모리 결과도 같습니다. 다만 함수 호출 형식으로 미세조정해서 쓰는 모델이라, 글로 묻는 이 시험에는 Gemma 3 270M이 맞습니다.

### 3. 모델 파일을 iPad에 넣기

앱의 문서 폴더 **바로 아래**에 둡니다(로그 폴더 `logs/`와 같은 자리).

- **Mac Finder**: iPad를 케이블로 연결 › Finder 왼쪽의 iPad › **파일** 탭 › **포즈부스**에 `.litertlm` 파일을 끌어 놓기
- 또는 **iPad 파일 앱**: 나의 iPad › 포즈부스에 복사(AirDrop으로 받은 뒤 옮기기)

`.litertlm` 파일이 여러 개면 이름순으로 첫 번째를 씁니다. 모델은 앱 번들에 넣지 않으므로 앱 크기는 늘지 않고, 앱을 다시 설치해도 문서 폴더를 지우지 않는 한 남습니다.

## 시험하기

1. 앱에서 **오른쪽 위 모서리를 길게 눌러** 설정 화면을 엽니다.
2. **포즈 추천 모델 (시험)** › **추천 모델 시험 (CPU)**. 카메라 앞에 사람이 서 있으면 그 상황도 함께 추천시켜 봅니다.
3. 10~30초 뒤 결과가 뜹니다. **GPU로 시험**도 한 번 눌러 비교합니다.

```
모델: gemma3-270m-it-q8.litertlm (CPU)
불러오기 3.1초 · 메모리 410MB → 760MB (최고 790MB)
앱이 더 쓸 수 있는 메모리: 최저 1350MB
추천 한 번: 평균 0.9초 (0.7~1.6초)
모델이 고른 횟수: 6/6 (나머지는 무작위로 대신함)
포즈 인식 FPS: 시험 전 29.7 → 시험 중 최저 22.4
· 혼자·가까이 → 브이 (1.6초)
· 둘이·붙어서 → 하이파이브 (0.8초)
…
판정: 이 패드에서 쓸 수 있어요
```

(위 숫자는 화면 모양을 보여 주는 예시입니다. 실제 값은 기기에서 재야 합니다.)

### 판정 기준 (`LlmBench`)

| 항목 | 기준 | 넘으면 |
|---|---|---|
| 추천 한 번 평균 | 2.0초 이하 | 컷 사이(1.5초)와 자리 안내 시간에 끼워 넣기 어렵다 |
| 시험 중 포즈 인식 FPS | 15 이상 | 1초 유지 판정(초당 10번)이 흔들린다 |
| 앱이 더 쓸 수 있는 메모리 | 300MB 이상 | 촬영·타임랩스 중에 앱이 꺼질 수 있다 |
| 모델이 고른 횟수 | 1번 이상 | 모델 답을 전혀 못 읽으면 무작위와 같다 |

결과는 로그에도 남습니다. `event`가 `LLM_TEST`인 줄의 `extra`:

```
model=…;backend=CPU;ok=1;loadMs=…;memBeforeMb=…;memAfterMb=…;memMaxMb=…;availMinMb=…;avgMs=…;minMs=…;maxMs=…;byModel=6/6;fpsBefore=…;fpsMin=…;picks=3+6+11+14+21+5
```

## 코드

| 파일 | 하는 일 |
|---|---|
| `shared/…/recommend/PoseContext.kt` | 인식 결과를 상황 요약(인원·간격·키 차이·거리·머리 위 여백)으로 바꾸고 후보 미션을 정한다 |
| `shared/…/recommend/MissionRecommender.kt` | `TextGenerator`(모델 인터페이스), 프롬프트 만들기, 답에서 번호 읽기, 실패하면 무작위 |
| `shared/…/recommend/LlmBench.kt` | 시험 실행과 판정 |
| `shared/src/iosMain/…/IosLlm.kt` | Swift 구현을 받는 연결부 |
| `iosApp/iosApp/LlmService.swift` | LiteRT-LM으로 모델 실행, 메모리 측정 |
| `shared/src/commonTest/…/RecommendTest.kt` | 상황 요약·프롬프트·답 읽기·무작위 대체·시험 보고 테스트 |

출력 제한: 모델에 `(10|11|12|13|14)` 같은 정규식을 걸어 후보 번호만 나오게 합니다(LiteRT-LM의 `ResponseFormat.regex`). 모델이 이 기능을 지원하지 않으면 제한 없이 다시 묻고, 답에서 후보에 있는 첫 번호를 찾습니다. 둘 다 안 되면 후보 중 무작위입니다.

## 알아둘 점

- **Swift 쪽은 아직 빌드해 보지 않았습니다.** LiteRT-LM v0.21.0 소스를 보고 맞춰 썼지만 Xcode에서 컴파일·실행한 적은 없습니다. 공유 코드의 추천 로직과 테스트는 Kotlin 2.4.21로 컴파일해 10개 모두 통과를 확인했습니다.
- LiteRT-LM의 Swift API는 문서상 **Early Preview**입니다. 버전을 올리면 API가 바뀔 수 있으니 `0.21.0`에 고정해 두세요.
- 공개된 속도·메모리 수치는 최신 폰 기준입니다. iPad mini 6(A15) 값은 이 시험으로 직접 재야 합니다.
- 270M 모델을 미세조정 없이 쓰면 "모델이 골랐다"는 것은 맞지만 고른 포즈가 무작위보다 낫다는 근거는 약합니다. 발표에 쓰려면 무작위와 추천의 성공 시간·시간 초과율을 비교해야 합니다.
- Android(갤럭시 탭)는 아직 연결하지 않았습니다(`NoTextGenerator`). 시험 버튼을 누르면 라이브러리가 없다고 나옵니다.

## 다음 단계 (시험이 통과하면)

촬영 흐름에 넣는 것은 **펌웨어를 고치지 않고** 할 수 있습니다. ESP32는 CONFIG의 `missionMode`가 0이 아니면 그 번호를 그대로 미션으로 씁니다(`pickMission`).

1. 자리 안내(GUIDE) 동안 `PoseContext`를 만들고 첫 컷의 미션을 추천받아 `missionMode`에 넣어 CONFIG를 보낸다.
2. 컷을 찍을 때마다(CAPTURE 뒤 1.5초 사이) 다음 컷의 미션을 추천받아 다시 CONFIG를 보낸다. 이번 판에 낸 미션은 `PoseContext.used`로 뺀다.
3. 추천이 제때 안 오면 `missionMode = 0`(지금의 무작위)으로 둔다.
4. 실험 조건에 "미션 고르기: 무작위 / 모델 추천"을 넣고 로그에 남겨 두 조건을 비교한다.

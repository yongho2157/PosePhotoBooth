# LiteRTLM (로컬 패키지)

포즈 추천 모델을 iPad에서 돌리는 LiteRT-LM의 Swift API입니다. 공식 저장소 [google-ai-edge/LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM) **v0.21.0**에서 필요한 부분만 가져왔습니다(Apache-2.0, `LICENSE`).

공식 패키지를 Xcode에 바로 넣지 않는 이유: 저장소 전체를 받느라 한 시간 넘게 걸리고, Git LFS가 없으면 "Git LFS is not installed"로 실패하며, 바이너리 내려받기가 "invalid archive"로 실패하기도 했습니다.

| 경로 | 내용 |
|---|---|
| `Sources/LiteRTLM/` | 공식 저장소 `swift/` 폴더의 소스 그대로(테스트와 `apple_fm` 제외). 고치지 않습니다 |
| `CLiteRTLM.xcframework/` | 공식 릴리스의 iOS용 바이너리(기기 + 시뮬레이터 arm64, 약 100MB). **git에 올리지 않습니다** |
| `fetch-xcframework.sh` | 위 바이너리를 받아 체크섬을 확인하고 푸는 스크립트 |

## 저장소를 새로 받았을 때

`CLiteRTLM.xcframework`가 없으면 Xcode가 패키지를 읽지 못합니다. 한 번 받아 둡니다.

```sh
sh iosApp/LiteRTLM/fetch-xcframework.sh
```

## 버전을 올릴 때

1. 공식 저장소의 새 태그에서 `swift/*.swift`(이름이 `Tests.swift`로 끝나는 파일 제외)를 `Sources/LiteRTLM/`에 덮어씁니다.
2. 공식 `Package.swift`의 `CLiteRTLM` 체크섬을 `fetch-xcframework.sh`의 `SHA256`에, 버전을 `VERSION`에 넣고 스크립트를 돌립니다.
3. `iosApp/iosApp/LlmService.swift`가 쓰는 API(`EngineConfig`, `Engine`, `ConversationConfig`, `sendMessage`, `ResponseFormat.regex`)가 그대로인지 확인합니다.

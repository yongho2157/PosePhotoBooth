# 펌웨어: 포즈부스 전체 진행 (BLE 규약 v0.5)

> 스케치 파일은 [`firmware/posebooth_main/posebooth_main.ino`](../firmware/posebooth_main/posebooth_main.ino)에 있습니다. 이 문서 아래쪽의 코드와 같은 내용이니, 고칠 때는 두 곳을 함께 고치세요.

키를 누르지 않아도 손님이 다가오면 한 판이 처음부터 끝까지 돌아가는 ESP32 펌웨어입니다. 앱의 Mock 모드(`MockBoothLink.kt`)가 하던 일을 그대로 ESP32로 옮겼고, 부품 제어는 [`firmware-hardware-test.md`](firmware-hardware-test.md)에서 확인한 코드를 썼습니다.

ESP32 core 3.3.12, 보드 `ESP32 Dev Module`, Adafruit NeoPixel 1.16.0, IRremote 4.7.1로 컴파일을 확인했습니다(플래시 86% 사용). 실제 부스에서 한 판을 끝까지 돌려 보는 것은 아직입니다.

## 흐름

```
IDLE ─(초음파 150cm 안 0.6초, 또는 카메라에 1초 보임)→ GUIDE ─(설 자리 OK N/K)→
  ┌ CUT n/4 → MISSION ─(포즈 N/K 성공 또는 10초)→ COUNTDOWN 3·2·1 → CAPTURE ┐ × 4
  └──────────────────────────── 찰칵 뒤 1.5초 ─────────────────────────────┘
→ REVIEW (앱이 네 장을 골라 둔 화면에서 "출력하기") → PRINTING (사진 받기 → 인쇄) → DONE → 5초 → IDLE
```

- **미션**: 앱이 보내는 참여자 수로 혼자·둘이·여럿이 묶음을 정하고, 한 판 안에서 겹치지 않게 무작위로 고릅니다([`firmware-missions.md`](firmware-missions.md)).
- **CONFIG**: 앱 설정(1초 유지 규칙, 설 자리 안내, LED, 미션 고정, N/K)을 받으면 그대로 따르고 `CONFIG_ACK`로 답합니다. 앱 설정의 "확인 전"이 "확인됨"으로 바뀝니다. 미션 중에 받으면 미션을 다시 뽑습니다.
- **완료 화면**: 앱은 손님이 "완료"를 누를 때까지 QR 화면을 띄워 두고 그동안 인식 결과를 보내지 않습니다. 그래서 다음 손님 판은 "완료"를 누른 뒤에 시작됩니다.

## 이렇게 움직입니다

| 상태 | LED 링 | 부저 |
|---|---|---|
| 앱 연결 전 | 빨강이 천천히 밝아졌다 어두워짐 | |
| IDLE (손님 기다림) | 파랑이 천천히 숨쉬듯 | |
| GUIDE (자리 잡기) | 흰색 약하게 | |
| MISSION | 포즈 유지 게이지만큼 초록이 참 | 성공하면 짧게 "삑" |
| COUNTDOWN | 3·2·1에 맞춰 흰 링이 줄어듦 | 숫자마다 "삑" |
| CAPTURE | 0.4초 동안 흰색 최대 (조명) | "삐-" |
| REVIEW (고르기) | 초록이 숨쉬듯 | |
| PRINTING | 파란 점이 돎 | |
| DONE | 초록 | "삑삑삑" 올라가는 소리 |

앱 설정에서 "LED 링 조명"을 끄면 연결 뒤에는 LED가 꺼집니다.

## IR 리모컨

IR 수신기 1838 단품의 OUT을 IO34에 연결합니다(둥근 면 기준 왼쪽부터 OUT · GND · VCC, VCC는 3.3V). 터치 없이 리모컨만으로 한 판을 끝까지 할 수 있습니다. 누르면 짧게 "삑" 합니다.

| 버튼 (기본값) | 코드 | 키 |
|---|---|---|
| \|<< | `0x44` | 이전 |
| >>\| | `0x40` | 다음 |
| ▶\|\| | `0x43` | 확인 |
| − | `0x07` | 뒤로 |
| 1~9 | 아래 `IR_DIGITS` | 숫자 |
| CH- | `0x45` | 처음으로 (앱도 처음 화면으로, 언제나) |

키의 뜻은 화면마다 다릅니다. ESP32는 키를 `KEY` 명령(`[0x0D, 키]`)으로 앱에 넘기고, 화면에서 고르는 일은 앱이 합니다. ESP32가 직접 하는 것은 ★ 표시 두 가지입니다.

| 화면 | 이전 / 다음 | 확인 | 뒤로 | 숫자 |
|---|---|---|---|---|
| 대기 (IDLE) | | ★ 프레임 고르기로 (사람 감지 건너뛰기) | | |
| 프레임 고르기 | 프레임 바꾸기 | 다음 (자리 안내로) | | |
| 자리 안내 (GUIDE) | | 자리가 안 맞아도 바로 촬영 시작 | | |
| 미션 (MISSION) | ★ 다음 = 미션 건너뛰고 바로 3·2·1 | | | |
| 사진 고르기 | 사진 사이를 옮기기 | 가리킨 사진 고르기/빼기. 다 고르면 "다음" 버튼으로 옮겨 가고 한 번 더 누르면 필터로 | 다시 고르기 | 그 번호 사진 고르기/빼기 |
| 필터 고르기 | 필터 바꾸기 | 출력하기 | 사진 다시 고르기 | |
| 완료 (QR) | | 완료 | | |

4컷이면 네 장이 미리 골라져 있어서 사진 고르기 화면에서 확인을 누르면 바로 필터로 갑니다. 완료 화면에서 누른 확인은 "완료"로만 쓰이고 새 판을 시작하지 않습니다(앱이 인식 결과를 다시 보내기 시작한 뒤부터 대기 화면의 확인을 받습니다). 한 장 모드(`TOTAL_CUTS` 1)의 미리보기에서는 확인이 출력, 뒤로가 다시 찍기입니다.

**버튼 코드는 리모컨마다 다릅니다.** 아무 버튼이나 누르면 시리얼에 아래처럼 찍히니, 쓰고 싶은 버튼의 `command` 값을 코드 위쪽 `IR_BTN_*`와 `IR_DIGITS`에 넣고 다시 업로드하세요. 리모컨만 따로 확인하려면 [`ir_test/ir_test.ino`](ir_test/ir_test.ino)를 씁니다.

```
IR NEC address=0x0 command=0x43
```

기본값은 흔한 21키 리모컨(CH- CH CH+ / |<< >>| ▶|| / - + EQ / 0~9) 기준입니다. 앱 설정의 Mock 모드에 있는 "이전 · 다음 · 확인 · 뒤로" 버튼으로 리모컨 없이도 같은 동작을 시험할 수 있습니다.

## 바꿀 수 있는 값

코드 위쪽 `진행 설정`에 있습니다.

| 이름 | 기본값 | 뜻 |
|---|---|---|
| `TOTAL_CUTS` | 4 | 한 판의 컷 수. 4면 찍은 네 장이 그대로 스트립이 되고, 5 이상이면 앱에서 네 장을 고릅니다. 1이면 한 장 모드(찍고 엄지 업 출력, 손바닥 다시 찍기) |
| `PERSON_CM` | 150 | 초음파가 이보다 가까우면 사람이 있는 것으로 봄 |
| `PERSON_READS` | 3 | 연속 몇 번(0.2초 간격) 가까워야 GUIDE를 시작할지 |
| `CAMERA_FRAMES` | 10 | 또는 카메라에 참여자가 연속 몇 프레임 보이면 GUIDE를 시작할지 |
| `GUIDE_EMPTY_MS` | 10000 | GUIDE에서 이만큼 아무도 없으면 IDLE로 |
| `MISSION_TIMEOUT_MS` | 10000 | 포즈를 못 해도 이만큼 지나면 3·2·1 |
| `REVIEW_TIMEOUT_MS` | 120000 | 고르기 화면에서 2분 동안 출력을 안 누르면 처음으로 |
| `PRINT_WAIT_MS` | 40000 | 사진을 요청하고 이 안에 못 받으면 처음으로 |
| `DONE_TO_IDLE_MS` | 5000 | 출력이 끝나고 처음 화면으로 갈 때까지 |
| `RASTER_CMD` | 0 | 프린터 비트맵 명령. 부품 시험의 `P`가 됐으면 0, `Q`가 됐으면 1 |
| `PRINT_HEAT_TIME` | 80 | 프린터 가열 시간(10µs 단위). 작을수록 옅게. 아래 "인쇄 진하기" 참고 |

## 인쇄 진하기

감열 프린터는 점을 찍거나 안 찍거나 둘 중 하나라 회색 잉크는 없습니다. 회색은 검은 점의 **양**(앱)과 점 하나의 **진하기**(프린터 가열 시간)로 만듭니다. 사진이 너무 까맣게 나오면 둘 다 조절해 보세요.

**1. 프린터 가열 시간 (펌웨어)**: 점 하나를 옅게 찍습니다.

1. 시리얼에 `g`를 보내면 흰색에서 검정까지 17단계 회색 띠와 지금 가열 시간(`heat 80`)이 출력됩니다.
2. `-`를 보낼 때마다 10씩 옅어지고, `+`는 10씩 진해지며 매번 회색 띠를 다시 찍습니다.
3. 띠의 단계가 고르게 구분되는 값을 찾으면 코드의 `PRINT_HEAT_TIME`에 넣고 다시 업로드합니다. `+`/`-`로 바꾼 값은 껐다 켜면 사라집니다.

너무 낮추면 글자와 선이 흐려지고 끊깁니다. 40 아래로는 잘 내려가지 않는 게 좋습니다.

**2. 앱 인쇄 이미지 (업로드 필요 없음)**: 검은 점의 양을 줄입니다. 앱 설정(오른쪽 위 길게 누르기)의 **출력 이미지** 칸에서 바꿉니다.

| 설정 | 기본 | 옅게 하려면 |
|---|---|---|
| 감마 | 1.2 | 1.5~1.8로 올리기. 중간 톤(얼굴, 옷)이 밝아집니다. 가장 먼저 해 볼 것 |
| 밝기 | 0 | 0.1~0.2로 올리기. 전체가 밝아집니다 |
| 대비 | 1.0 | 0.8 정도로 내리기. 검은 부분이 덜 뭉칩니다 |
| 오차 확산 / 순서 디더링 | 오차 확산 | "순서 디더링"을 고르면 점이 규칙적으로 퍼져 회색이 더 고르게 보이기도 합니다 |

설정을 바꾼 뒤 찍은 사진부터 적용됩니다. 가열 시간을 먼저 맞추고, 그래도 어두우면 감마를 올리는 순서를 추천합니다.

## 올리고 돌려 보기

1. 라이브러리 매니저에서 **Adafruit NeoPixel**과 **IRremote**(Armin Joachimsmeyer)를 설치합니다. 아래 코드를 `posebooth_main.ino`로 저장하고 업로드합니다.
2. 시리얼 모니터를 115200으로 엽니다. LED가 빨강으로 숨쉬면 앱을 기다리는 중입니다.
3. 앱을 실행하고 설정에서 **Mock 모드를 끕니다.** `패드 연결됨` → `[IDLE]`이 찍히고 LED가 파랑이 됩니다. 앱 설정의 CONFIG가 "확인됨"으로 바뀌는지도 봅니다.
4. 카메라 앞(센서 150cm 안)에 섭니다. 아무 키도 누르지 않고 아래 순서로 진행되면 성공입니다.

| 확인 | 시리얼 | 앱 |
|---|---|---|
| 다가가면 자리 잡기 | `[GUIDE]` | 자리 잡기 화면 |
| 자리가 맞으면 첫 컷 | `컷 1/4`, `[MISSION]`, `미션 5 (인원 1)` | 컷 1/4, 미션 화면 |
| 포즈를 1초 유지 | `[COUNTDOWN]` | 3·2·1 |
| 찰칵 → 다음 컷 | `[CAPTURE]` → `컷 2/4` | 사진 찍고 다음 미션 |
| 4컷 끝 | `[REVIEW]` | 네 장이 골라진 확인 화면 |
| "출력하기" | `[PRINTING]`, `SEND_PHOTO job=1`, `PHOTO_RESULT job=1 code=0 384x1216` | 보내기 → 인쇄 진행률 |
| 인쇄 | `인쇄 시작 384x1216, 58368바이트 (9600 baud면 약 60초)` → 약 1분 뒤 `인쇄 데이터 다 보냄 (… ms)` | 인쇄 진행률 |
| 인쇄 끝 | `[DONE]` → 5초 뒤 `[IDLE]` | 완료(QR) 화면 |

## 시리얼 키 (운영·디버그용)

| 키 | 하는 일 |
|---|---|
| `s` | 사람 감지를 건너뛰고 한 판 바로 시작 |
| `r` | 처음으로 (앱도 처음 화면으로) |
| `i` | 지금 상태, 컷, 미션, 거리, 인원, CONFIG 보기 |
| `p` | 프린터 글자 시험. 시리얼에 `프린터 글자 시험: TX=IO17, …`과 `보내기 끝`이 찍힌다 |
| `P` | 프린터 종합 시험. 초기화 → 글자 3줄 → 체크무늬(384×64) → 상태 묻기를 하고, 단계마다 보낸 바이트 수와 걸린 시간을 시리얼에 찍는다. 대문자다 |
| `q` | 프린터 상태 묻기(DLE EOT 1~4). 프린터 TX → IO16가 이어져 있어야 `0x..`로 답이 온다 |
| `b` | 보레이트 9600·19200·38400·57600·115200으로 차례로 `BAUD 숫자 OK`를 찍는다. 바르게 찍힌 숫자를 `PRINTER_BAUD`에 넣는다 |
| `x` | 프린터 TX/RX 핀을 맞바꾸고 글자 시험과 상태 묻기를 한다. 이때 종이가 나오면 선이 거꾸로 꽂힌 것이니 `PIN_PRN_TX`/`PIN_PRN_RX`를 맞바꾼다. 다시 `x`를 보내면 원래대로 |
| `g` | 회색 띠 출력 (진하기 확인) |
| `+` / `-` | 가열 시간 ±10 하고 회색 띠 출력 |

## 안 될 때

| 증상 | 확인할 것 |
|---|---|
| 서 있어도 `[GUIDE]`가 안 됨 | `i`로 거리를 봅니다. `-1`이거나 150보다 크면 센서 방향을 손님 쪽으로 돌리거나 `PERSON_CM`을 늘립니다. 카메라에 1초 보여도 시작되니 앱 디버그 창의 `people`도 확인합니다 |
| 아무도 없는데 자꾸 `[GUIDE]` | 센서 앞 150cm 안에 벽이나 물건이 있는 것입니다. `PERSON_CM`을 줄이거나 센서 방향을 바꿉니다 |
| GUIDE에서 안 넘어감 | 앱의 자리 안내가 "좋아요!"가 돼야 넘어갑니다. 급하면 앱 설정에서 "설 자리 안내"를 끄면 바로 시작합니다 |
| 미션이 계속 10초 지나서야 넘어감 | 포즈 판정이 안 되는 것입니다. 앱 디버그 창의 judge 값과 설정의 "포즈 판정 여유"를 봅니다 |
| "출력하기"를 눌러도 인쇄가 안 됨 | 시리얼에 `[REVIEW]`가 찍혔는지 봅니다. 찍히기 전(마지막 찰칵 뒤 2초 안)에는 받지 않습니다 |
| 리모컨을 눌러도 시리얼에 아무것도 안 찍힘 | 수신기 핀 순서(둥근 면 기준 OUT · GND · VCC), VCC가 3.3V인지, 리모컨 배터리를 봅니다. 수신기 앞 가림막이나 형광등 바로 밑은 피합니다 |
| `IR NEC ...`은 찍히는데 아무 일도 없음 | `IR NEC ... command=0x..` 값이 코드의 `IR_BTN_*`, `IR_DIGITS`와 같은지 봅니다. 화면마다 받는 키가 정해져 있습니다(위 표). 앱이 규약 v0.5(KEY 명령)보다 옛 버전이면 키를 무시합니다 |
| `PHOTO_RESULT code=1` 또는 `2` | 사진 전송 중 데이터가 깨졌습니다. 앱이 한 번 다시 보냅니다. 계속되면 ESP32와 패드 거리를 줄여 봅니다 |
| `PHOTO_RESULT code=0` 뒤 `[DONE]`이 안 나옴 | 9600 baud로 스트립 한 장은 약 1분 걸립니다. `인쇄 시작`만 찍히고 1분이 지나도 `인쇄 데이터 다 보냄`이 안 나오면 재부팅 로그가 있는지 봅니다 |
| `p`를 보내도 시리얼에 아무것도 안 찍힘 | 인쇄 중이면 끝날 때까지 키를 받지 않습니다. `h`로 메뉴가 나오는지 먼저 봅니다 |
| `보내기 끝`은 찍히는데 종이가 안 나옴 | ESP32는 정상입니다. FEED 버튼을 누른 채 전원을 넣어 자체 시험 페이지가 나오는지(안 나오면 9V 전원 문제) 보고, `x`(선이 거꾸로인지)와 `b`(보레이트)를 시험합니다. 그래도 안 되면 프린터 RX 선이 IO17인지, GND가 이어졌는지 봅니다 |
| `q`가 모두 `답 없음` | 프린터 TX 선이 IO16에 없거나 보레이트가 다릅니다. TX 선을 안 쓰면 원래 답이 없습니다 |
| 인쇄가 중국어 글자로 나옴 | `RASTER_CMD`를 반대로(0 ↔ 1) 바꿉니다 |
| `+`/`-`를 눌러도 진하기가 그대로 | 이 프린터가 가열 설정 명령(`ESC 7`)을 모르는 것입니다. 앱의 감마·밝기로 조절하세요 |
| 회색 띠 위에 이상한 글자가 몇 개 찍힘 | 위와 같은 이유입니다. 앱 쪽으로 조절하고 알려 주세요 |

## 아직 안 된 것

- **오류 상태(ERROR)**: 프린터 용지 없음 같은 오류는 감지하지 않습니다. 프린터 TX(IO16)를 연결하면 상태를 읽을 수 있습니다.

## 코드

```cpp
// 포즈부스 ESP32 펌웨어 (BLE 규약 v0.5, 9조 회로도 Rev 1.0)
// 진행: IDLE → GUIDE → [CUT n/4 → MISSION → 3·2·1 → CAPTURE] × 4 → REVIEW → PRINTING → DONE → IDLE
// 앱의 MockBoothLink.kt와 같은 순서로 움직인다.

#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLE2902.h>
#include <Adafruit_NeoPixel.h>
#define NO_LED_FEEDBACK_CODE  // 보드 LED로 IR 수신을 표시하지 않는다
#include <IRremote.hpp>
// ===== 핀 =====
#define PIN_IR       34   // IR 수신기 1838 OUT (입력 전용 핀)
#define PIN_BUZZER   25   // LOW일 때 소리, 쉴 때는 HIGH
#define PIN_US_TRIG  26
#define PIN_US_ECHO  27
#define PIN_LED      13
#define PIN_PRN_TX   17   // ESP32 TX → 프린터 RX
#define PIN_PRN_RX   16   // 프린터 TX → ESP32 RX (선택, 프린터 TX가 5V면 잇지 않는다)

// ===== 장치 설정 =====
#define LED_COUNT      24
#define LED_BRIGHTNESS 76    // 255의 30%
#define PRINTER_BAUD   115200  // 프린터 자체 시험 페이지에 적힌 값
#define RASTER_CMD     0     // 0 = GS v 0, 1 = DC2 * (부품 시험에서 체크무늬가 나온 쪽)
#define BAND_ROWS      48    // 한 번에 보내는 줄 수
#define PRINT_HEAT_TIME 80   // 가열 시간(10µs 단위, 10~250). 작을수록 옅게, 너무 작으면 흐려진다. 시리얼 +/-로 맞춰 본다

// ===== 진행 설정 =====
#define TOTAL_CUTS           4       // 4면 찍은 네 장이 그대로 스트립. 5 이상이면 앱에서 네 장을 고른다
#define PERSON_CM            150     // 초음파가 이보다 가까우면 사람이 있는 것으로 본다
#define PERSON_READS         3       // 연속 3번(0.6초) 가까우면 GUIDE 시작
#define CAMERA_FRAMES        10      // 또는 카메라에 참여자가 연속 10프레임(1초) 보이면 GUIDE 시작
#define GUIDE_EMPTY_MS       10000   // GUIDE에서 이만큼 아무도 없으면 IDLE
#define MISSION_TIMEOUT_MS   10000   // 미션을 못 해도 이만큼 지나면 3·2·1
#define COUNTDOWN_STEP_MS    1000
#define BETWEEN_CUTS_MS      1500    // 찰칵 뒤 다음 컷까지 (앱이 사진을 찍을 시간)
#define CAPTURE_TO_REVIEW_MS 2000
#define REVIEW_TIMEOUT_MS    120000  // 고르기 화면에서 2분 동안 출력을 안 누르면 처음으로
#define PRINT_WAIT_MS        40000   // SEND_PHOTO 뒤 이 안에 사진을 못 받으면 처음으로
#define DONE_TO_IDLE_MS      5000
#define DISTANCE_EVERY_MS    200

// ===== IR 리모컨 버튼 (NEC command 값) =====
// 리모컨마다 다르다. 아무 버튼이나 누르면 시리얼에 "IR NEC address=0x0 command=0x45"처럼 찍히니 그 값으로 바꾼다
// 기본값은 흔한 21키 리모컨(CH- CH CH+ / |<< >>| ▶|| / - + EQ / 0~9) 기준
#define IR_BTN_RESET  0x45  // CH-  처음으로
#define IR_BTN_PREV   0x44  // |<<  이전
#define IR_BTN_NEXT   0x40  // >>|  다음 (미션 중에는 미션 건너뛰고 바로 3·2·1)
#define IR_BTN_OK     0x43  // ▶||  확인 (대기 화면에서는 프레임 고르기로)
#define IR_BTN_BACK   0x07  // −    뒤로
// 숫자 0~9. 사진 고르기 화면에서 그 번호 사진을 고르거나 뺀다
const uint8_t IR_DIGITS[10] = {0x16, 0x0C, 0x18, 0x5E, 0x08, 0x1C, 0x5A, 0x42, 0x52, 0x4A};

// ===== BLE UUID (앱의 Protocol.kt와 같아야 한다) =====
#define SERVICE_UUID "7dcf431a-8d39-4953-81bd-9b8bf1b34a6e"
#define RESULT_UUID  "1827062a-d803-4d55-8c01-555d4d99b20e"
#define COMMAND_UUID "56d3cdc8-21ea-48d0-8b16-47a857351308"
#define PHOTO_UUID   "fcce1807-016a-4a7b-86e8-20953f0f6025"
#define CONFIG_UUID  "ccfe66cd-b13e-4fd6-a00c-9a9464833159"

// ===== 규약 =====
enum : uint8_t {
  CMD_STATE = 0x01, CMD_MISSION = 0x02, CMD_COUNTDOWN = 0x03, CMD_CAPTURE = 0x04,
  CMD_SEND_PHOTO = 0x05, CMD_PHOTO_RESULT = 0x06, CMD_PRINT_DONE = 0x07, CMD_DISTANCE = 0x08,
  CMD_RESET = 0x09, CMD_CONFIG_ACK = 0x0A, CMD_PRINT_PROGRESS = 0x0B, CMD_CUT = 0x0C,
  CMD_KEY = 0x0D,
};

// KEY 명령의 키 값 (앱의 Protocol.kt와 같아야 한다). 숫자 키는 KEY_DIGIT_0 + 숫자
enum : uint8_t { KEY_PREV = 1, KEY_NEXT = 2, KEY_OK = 3, KEY_BACK = 4, KEY_DIGIT_0 = 0x10 };

// id는 STATE 명령 값과 같다
enum BoothState : uint8_t {
  ST_IDLE = 0, ST_GUIDE = 1, ST_MISSION = 2, ST_COUNTDOWN = 3, ST_CAPTURE = 4,
  ST_REVIEW = 5, ST_PRINTING = 6, ST_DONE = 7, ST_ERROR = 8,
};
const char* STATE_NAMES[] = {"IDLE", "GUIDE", "MISSION", "COUNTDOWN", "CAPTURE", "REVIEW", "PRINTING", "DONE", "ERROR"};

const uint8_t GUIDE_OK = 0;
const uint8_t GESTURE_THUMB_UP = 1;
const uint8_t GESTURE_OPEN_PALM = 2;

// 인원수별 무작위 미션 (docs/firmware-missions.md). 4번 활짝 웃기는 고정으로만
const uint8_t SOLO_POOL[]  = {1, 3, 5, 6, 7};
const uint8_t DUO_POOL[]   = {10, 11, 12, 13, 14};
const uint8_t GROUP_POOL[] = {20, 21, 22, 23};

// RESULT 8바이트
struct Result {
  uint8_t seq, missionId, match, score, gesture, smile, guide, people;
};

// CONFIG 6바이트. 기본값은 앱과 같다
struct Config {
  uint8_t holdRule = 1, guideOn = 1, ledOn = 1, missionMode = 0, windowN = 10, needK = 8;
};
Config cfg;

// "최근 N개 중 K개" 규칙. holdRule이 꺼져 있으면 첫 성공에 바로 진행
struct HoldWindow {
  bool v[255];
  int head = 0, len = 0, hits = 0;

  void clear() { head = len = hits = 0; }

  bool push(bool ok) {
    if (!cfg.holdRule) return ok;
    int n = max(1, (int)cfg.windowN);
    while (len >= n) {
      hits -= v[(head - len + 255) % 255];
      len--;
    }
    v[head] = ok;
    head = (head + 1) % 255;
    len++;
    hits += ok;
    return hits >= cfg.needK;
  }

  float progress() { return cfg.holdRule ? min(1.0f, hits / (float)max(1, (int)cfg.needK)) : 0.0f; }
};

// ===== 전역 =====
Adafruit_NeoPixel ring(LED_COUNT, PIN_LED, NEO_GRB + NEO_KHZ800);
HardwareSerial& printer = Serial2;
BLECharacteristic* commandChar;

// BLE 콜백(다른 태스크)에서 받은 것은 큐와 플래그로 loop에 넘긴다. 알림은 loop에서만 보낸다
QueueHandle_t resultQueue;
QueueHandle_t configQueue;
volatile bool connected = false;
volatile bool connectEvent = false;
volatile bool disconnectEvent = false;
unsigned long connectedAt = 0;
bool synced = false;  // 연결 뒤 앱이 알림을 구독할 시간을 주고 IDLE을 한 번 보냈는지

// 진행 상태
BoothState state = ST_IDLE;
unsigned long stateAt = 0;
unsigned long stepAt = 0;
uint8_t cut = 0;
uint8_t mission = 0;
uint8_t countdownN = 0;
uint8_t jobId = 0;
bool usedMission[32];
HoldWindow window, palmWindow;
// 앱이 완료(QR) 화면에 있다. 그동안 앱은 RESULT를 보내지 않으므로 RESULT가 다시 오면 끝난 것으로 본다
bool padOnDone = false;

// 사람 감지
int lastDistance = -1;
int nearReads = 0;
int cameraFrames = 0;
unsigned long lastPresentAt = 0;
unsigned long lastDistanceAt = 0;

// 최근 인원수 (미션 고르기)
const int PEOPLE_WINDOW = 10;
uint8_t peopleSeen[PEOPLE_WINDOW];
int peopleCount = 0, peopleHead = 0;

// PHOTO 수신 (네컷 스트립 384 x 1216까지)
#define PHOTO_MAX 58368
uint8_t photoBuf[PHOTO_MAX];
uint8_t photoJob = 0;
uint16_t photoW = 0, photoH = 0;
uint32_t photoTotal = 0, photoCrc = 0, photoReceived = 0;
uint16_t photoNextIndex = 0;
bool photoBad = false;
volatile int photoResult = -1;  // END에서 정해지는 결과 코드 (0 OK, 1 CRC, 2 길이)

uint8_t heatTime = PRINT_HEAT_TIME;  // 시리얼 +/-로 바꾼다. 다시 켜면 PRINT_HEAT_TIME으로 돌아간다

// 프린터 연결 시험용. 시리얼 b(보레이트 훑기), x(TX/RX 바꾸기)로 바꾼다. 다시 켜면 #define 값으로 돌아간다
uint32_t prnBaud = PRINTER_BAUD;
int prnTx = PIN_PRN_TX, prnRx = PIN_PRN_RX;

// ===== 작은 도구 =====

uint16_t rd16(const uint8_t* p) { return p[0] | (p[1] << 8); }
uint32_t rd32(const uint8_t* p) { return p[0] | (p[1] << 8) | (p[2] << 16) | ((uint32_t)p[3] << 24); }

uint32_t crc32(const uint8_t* data, size_t len) {
  uint32_t crc = 0xFFFFFFFF;
  for (size_t i = 0; i < len; i++) {
    crc ^= data[i];
    for (int k = 0; k < 8; k++) crc = (crc >> 1) ^ (0xEDB88320 & -(crc & 1));
  }
  return ~crc;
}

void beep(int freq, int ms) {
  ledcAttach(PIN_BUZZER, freq, 8);
  ledcWrite(PIN_BUZZER, 128);
  delay(ms);
  ledcDetach(PIN_BUZZER);
  pinMode(PIN_BUZZER, OUTPUT);
  digitalWrite(PIN_BUZZER, HIGH);  // 소리 끄기
}

// 못 재면 -1
int readDistanceCm() {
  digitalWrite(PIN_US_TRIG, LOW);
  delayMicroseconds(2);
  digitalWrite(PIN_US_TRIG, HIGH);
  delayMicroseconds(10);
  digitalWrite(PIN_US_TRIG, LOW);
  unsigned long us = pulseIn(PIN_US_ECHO, HIGH, 30000);  // 30ms ≈ 5m
  if (us == 0) return -1;
  return us / 58;
}

// ===== BLE =====

class ServerCb : public BLEServerCallbacks {
  void onConnect(BLEServer*) override {
    connected = true;
    connectEvent = true;
  }
  void onDisconnect(BLEServer* s) override {
    connected = false;
    disconnectEvent = true;
    s->startAdvertising();
  }
};

class ResultCb : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic* c) override {
    auto v = c->getValue();
    if (v.length() == sizeof(Result)) xQueueSend(resultQueue, v.c_str(), 0);  // 꽉 차면 버린다
  }
};

class ConfigCb : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic* c) override {
    auto v = c->getValue();
    if (v.length() == sizeof(Config)) xQueueSend(configQueue, v.c_str(), 0);
  }
};

// 출력 이미지 조각: START → DATA… → END. 앱의 ble/PhotoReceiver.kt와 같은 확인을 한다
class PhotoCb : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic* c) override {
    auto v = c->getValue();
    const uint8_t* b = (const uint8_t*)v.c_str();
    size_t n = v.length();
    if (n < 2) return;
    switch (b[0]) {
      case 0x01:  // START [01, job, w(2), h(2), total(4), crc(4)]
        if (n < 14) return;
        photoJob = b[1];
        photoW = rd16(b + 2);
        photoH = rd16(b + 4);
        photoTotal = rd32(b + 6);
        photoCrc = rd32(b + 10);
        photoReceived = 0;
        photoNextIndex = 0;
        photoBad = photoTotal > PHOTO_MAX || photoW % 8 != 0;
        break;
      case 0x02: {  // DATA [02, job, index(2), payload…]
        if (n < 4 || b[1] != photoJob || photoBad) return;
        size_t len = n - 4;
        if (rd16(b + 2) != photoNextIndex || photoReceived + len > photoTotal) {
          photoBad = true;
          return;
        }
        memcpy(photoBuf + photoReceived, b + 4, len);
        photoReceived += len;
        photoNextIndex++;
        break;
      }
      case 0x03:  // END [03, job]
        if (b[1] != photoJob || photoBad || photoReceived != photoTotal) photoResult = 2;
        else photoResult = (crc32(photoBuf, photoTotal) == photoCrc) ? 0 : 1;
        break;
    }
  }
};

void notify(const uint8_t* data, size_t len) {
  if (!connected) return;
  commandChar->setValue((uint8_t*)data, len);
  commandChar->notify();
}

void send1(uint8_t cmd) { notify(&cmd, 1); }
void send2(uint8_t cmd, uint8_t a) { uint8_t m[] = {cmd, a}; notify(m, 2); }
void send3(uint8_t cmd, uint8_t a, uint8_t b) { uint8_t m[] = {cmd, a, b}; notify(m, 3); }

void setupBle() {
  BLEDevice::init("POSEBOOTH-9");
  BLEDevice::setMTU(247);  // PHOTO 조각이 최대 244바이트

  BLEServer* server = BLEDevice::createServer();
  server->setCallbacks(new ServerCb());
  BLEService* svc = server->createService(SERVICE_UUID);

  svc->createCharacteristic(RESULT_UUID, BLECharacteristic::PROPERTY_WRITE_NR)
     ->setCallbacks(new ResultCb());
  commandChar = svc->createCharacteristic(COMMAND_UUID, BLECharacteristic::PROPERTY_NOTIFY);
  commandChar->addDescriptor(new BLE2902());
  svc->createCharacteristic(PHOTO_UUID, BLECharacteristic::PROPERTY_WRITE)
     ->setCallbacks(new PhotoCb());
  svc->createCharacteristic(CONFIG_UUID, BLECharacteristic::PROPERTY_WRITE)
     ->setCallbacks(new ConfigCb());
  svc->start();

  BLEAdvertising* adv = BLEDevice::getAdvertising();
  adv->addServiceUUID(SERVICE_UUID);
  adv->setScanResponse(true);  // 이름은 스캔 응답으로 보내서 광고 31바이트에 UUID 자리를 남긴다
  BLEDevice::startAdvertising();
}

// ===== 미션 고르기 =====

void rememberPeople(uint8_t people) {
  peopleSeen[peopleHead] = people;
  peopleHead = (peopleHead + 1) % PEOPLE_WINDOW;
  if (peopleCount < PEOPLE_WINDOW) peopleCount++;
}

// 최근 값 중 가장 많이 나온 인원수(같으면 큰 값)
uint8_t recentPeople() {
  int counts[5] = {0};
  for (int i = 0; i < peopleCount; i++) counts[min(peopleSeen[i], (uint8_t)4)]++;
  int best = 0;
  for (int n = 1; n <= 4; n++) if (counts[n] >= counts[best]) best = n;
  return best;
}

// 한 판 안에서 이미 낸 미션은 묶음을 다 쓸 때까지 다시 내지 않는다
uint8_t pickFrom(const uint8_t* pool, int n) {
  int fresh = 0;
  for (int i = 0; i < n; i++) if (!usedMission[pool[i]]) fresh++;
  if (fresh == 0) {
    for (int i = 0; i < n; i++) usedMission[pool[i]] = false;
    fresh = n;
  }
  int k = random(fresh);
  for (int i = 0; i < n; i++) {
    if (usedMission[pool[i]]) continue;
    if (k-- == 0) {
      usedMission[pool[i]] = true;
      return pool[i];
    }
  }
  return pool[0];
}

uint8_t pickMission() {
  if (cfg.missionMode != 0) return cfg.missionMode;
  uint8_t n = recentPeople();
  if (n >= 3) return pickFrom(GROUP_POOL, sizeof(GROUP_POOL));
  if (n == 2) return pickFrom(DUO_POOL, sizeof(DUO_POOL));
  return pickFrom(SOLO_POOL, sizeof(SOLO_POOL));
}

// ===== 진행 =====

// REVIEW는 앱이 마지막 컷을 찍고 스스로 들어가므로 STATE를 보내지 않는다(보내면 고르던 사진이 초기화된다)
void setState(BoothState s, bool sendToPad = true) {
  state = s;
  stateAt = millis();
  if (sendToPad) send2(CMD_STATE, s);
  Serial.printf("[%s]\n", STATE_NAMES[s]);
}

void enterIdle() {
  window.clear();
  nearReads = 0;
  cameraFrames = 0;
  setState(ST_IDLE);
}

void enterGuide() {
  window.clear();
  lastPresentAt = millis();
  setState(ST_GUIDE);
}

void startMission() {
  mission = pickMission();
  window.clear();
  palmWindow.clear();
  send2(CMD_MISSION, mission);
  setState(ST_MISSION);
  Serial.printf("  미션 %u (인원 %u)\n", mission, recentPeople());
}

// 한 판을 첫 컷부터. CUT 1을 받으면 앱은 앞 판의 사진을 버린다
void startRound() {
  cut = 1;
  memset(usedMission, 0, sizeof(usedMission));
  send3(CMD_CUT, cut, TOTAL_CUTS);
  Serial.printf("  컷 %u/%u\n", cut, TOTAL_CUTS);
  startMission();
}

void startCountdown() {
  setState(ST_COUNTDOWN);
  countdownN = 3;
  stepAt = millis();
  send2(CMD_COUNTDOWN, countdownN);
  beep(1500, 120);
}

void startPrinting() {
  jobId++;
  setState(ST_PRINTING);
  send2(CMD_SEND_PHOTO, jobId);
  Serial.printf("  SEND_PHOTO job=%u\n", jobId);
}

// ===== 인쇄 =====

// ESC @ 초기화 뒤 ESC 7(가열 점 수, 가열 시간, 가열 간격). 초기화가 가열 설정도 되돌리므로 매번 같이 보낸다
void printerInit() {
  const uint8_t init[] = {0x1B, 0x40, 0x1B, 0x37, 11, heatTime, 40};
  printer.write(init, sizeof(init));
}

void rasterHeader(int cmd, int bytesPerRow, int rows) {
  if (cmd == 0) {
    const uint8_t h[] = {0x1D, 0x76, 0x30, 0x00,
                         (uint8_t)bytesPerRow, (uint8_t)(bytesPerRow >> 8),
                         (uint8_t)rows, (uint8_t)(rows >> 8)};
    printer.write(h, sizeof(h));
  } else {
    const uint8_t h[] = {0x12, 0x2A, (uint8_t)rows, (uint8_t)bytesPerRow};
    printer.write(h, sizeof(h));
  }
}

// 받은 사진을 BAND_ROWS줄씩 인쇄하면서 PRINT_PROGRESS를 5%마다 보낸다
// 한 줄 photoW/8 바이트, 왼쪽 점이 최상위 비트, 1 = 검은 점
void printPhoto() {
  const int bytesPerRow = photoW / 8;
  unsigned long startedAt = millis();
  Serial.printf("  인쇄 시작 %ux%u, %u바이트 (%lu baud면 약 %lu초)\n",
                photoW, photoH, photoTotal, prnBaud, photoTotal * 10UL / prnBaud);
  printerInit();
  int lastPct = 0;
  for (int y = 0; y < photoH; y += BAND_ROWS) {
    int rows = min(BAND_ROWS, photoH - y);
    rasterHeader(RASTER_CMD, bytesPerRow, rows);
    for (int r = 0; r < rows; r++) {
      printer.write(photoBuf + (y + r) * bytesPerRow, bytesPerRow);
      int pct = (y + r + 1) * 100 / photoH;
      if (pct / 5 != lastPct / 5) {
        lastPct = pct;
        send3(CMD_PRINT_PROGRESS, photoJob, pct);
      }
    }
  }
  printer.print("\n\n\n");
  printer.flush();
  Serial.printf("  인쇄 데이터 다 보냄 (%lu ms)\n", millis() - startedAt);
}

// 프린터 UART를 지금 prnBaud, prnTx, prnRx로 다시 연다. 쓰지 않게 된 핀은 입력으로 돌려 놓는다
void beginPrinter() {
  printer.end();
  pinMode(PIN_PRN_TX, INPUT);
  pinMode(PIN_PRN_RX, INPUT);
  printer.begin(prnBaud, SERIAL_8N1, prnRx, prnTx);
}

void printTestText() {
  Serial.printf("프린터 글자 시험: TX=IO%d, RX=IO%d, %lu baud로 보냄\n", prnTx, prnRx, prnBaud);
  printerInit();
  printer.println("POSE BOOTH 9");
  printer.println("printer test OK");
  printer.print("\n\n\n");
  printer.flush();
  Serial.println("  보내기 끝. 종이가 안 나오면 배선·전원·보레이트를 본다");
}

// DLE EOT 1~4로 프린터 상태를 묻는다. 프린터 TX → PIN_PRN_RX가 이어져 있어야 답이 온다
void queryPrinterStatus() {
  Serial.printf("프린터 상태 묻기 (답은 IO%d로 받음)\n", prnRx);
  while (printer.available()) printer.read();
  for (uint8_t n = 1; n <= 4; n++) {
    const uint8_t q[] = {0x10, 0x04, n};
    printer.write(q, sizeof(q));
    printer.flush();
    unsigned long t = millis();
    while (!printer.available() && millis() - t < 500) delay(1);
    if (printer.available()) Serial.printf("  DLE EOT %u → 0x%02X\n", n, printer.read());
    else Serial.printf("  DLE EOT %u → 답 없음\n", n);
  }
}

// 프린터 종합 시험(시리얼 P). 초기화 → 글자 → 체크무늬 비트맵 → 상태 묻기를 차례로 하고 단계마다 시리얼에 남긴다
// 종이에 글자와 체크무늬가 다 나오면 배선·보레이트·RASTER_CMD가 모두 맞는 것이다
void printerFullTest() {
  unsigned long startedAt = millis();
  Serial.println();
  Serial.println("== 프린터 시험 (P) ==");
  Serial.printf("  설정: ESP32 TX=IO%d → 프린터 RX, ESP32 RX=IO%d ← 프린터 TX(선택), %lu baud\n", prnTx, prnRx, prnBaud);
  Serial.printf("  가열 시간 %u, RASTER_CMD %d (%s)\n", heatTime, RASTER_CMD, RASTER_CMD == 0 ? "GS v 0" : "DC2 *");

  unsigned long t = millis();
  printerInit();
  printer.flush();
  Serial.printf("  [1/4] 초기화 ESC @ + ESC 7 (7바이트) 보냄, %lu ms\n", millis() - t);

  t = millis();
  size_t sent = printer.println("POSE BOOTH 9");
  sent += printer.printf("TX=IO%d RX=IO%d\n", prnTx, prnRx);
  sent += printer.printf("%lu baud heat %u\n", prnBaud, heatTime);
  printer.flush();
  Serial.printf("  [2/4] 글자 3줄 (%u바이트) 보냄, %lu ms\n", (unsigned)sent, millis() - t);

  // 8점짜리 체크무늬 384 x 64. 깨진 글자가 나오면 RASTER_CMD를 반대로 바꾼다
  const int bytesPerRow = 48, rows = 64;
  t = millis();
  rasterHeader(RASTER_CMD, bytesPerRow, rows);
  for (int y = 0; y < rows; y++) {
    uint8_t b = (y / 8) % 2 ? 0x00 : 0xFF;
    for (int bx = 0; bx < bytesPerRow; bx++) {
      printer.write(b);
      b = ~b;
    }
  }
  printer.print("\n\n\n");
  printer.flush();
  Serial.printf("  [3/4] 체크무늬 %dx%d (%d바이트) 보냄, %lu ms\n", bytesPerRow * 8, rows, bytesPerRow * rows, millis() - t);

  Serial.println("  [4/4] 상태 묻기");
  queryPrinterStatus();

  Serial.printf("== 프린터 시험 끝 (%lu ms) ==\n", millis() - startedAt);
  Serial.println("  종이가 안 나옴 → 9V 전원, 프린터 RX 선이 IO17인지, GND, 보레이트(b), 선 방향(x)");
  Serial.println("  글자는 나오는데 체크무늬 자리에 깨진 글자 → RASTER_CMD를 반대로");
}

// 보레이트를 바꿔 가며 "BAUD 숫자"를 찍는다. 종이에 바르게 찍힌 줄의 숫자를 PRINTER_BAUD에 넣는다
void scanBaud() {
  static const uint32_t BAUDS[] = {9600, 19200, 38400, 57600, 115200};
  uint32_t keep = prnBaud;
  Serial.printf("보레이트 훑기 (TX=IO%d)\n", prnTx);
  for (uint32_t b : BAUDS) {
    prnBaud = b;
    beginPrinter();
    Serial.printf("  %lu baud로 보냄\n", b);
    printerInit();
    printer.printf("BAUD %lu OK\n\n", b);
    printer.flush();
    delay(1500);  // 프린터가 앞 줄을 다 찍을 시간
  }
  prnBaud = keep;
  beginPrinter();
  Serial.printf("  %lu baud로 되돌림. 종이에 바르게 찍힌 숫자가 맞는 보레이트\n", keep);
}

// 선이 거꾸로 꽂혔는지 보려고 TX와 RX 핀을 맞바꾼 뒤 글자 시험과 상태 묻기를 한다
void swapPrinterPins() {
  int t = prnTx;
  prnTx = prnRx;
  prnRx = t;
  beginPrinter();
  Serial.printf("TX/RX 바꿈: 이제 TX=IO%d, RX=IO%d (종이가 나오면 #define 두 값을 맞바꾼다)\n", prnTx, prnRx);
  printTestText();
  queryPrinterStatus();
}

// 흰색 → 검정 17단계 회색 띠. 가열 시간을 맞출 때 본다
void printGraySample() {
  static const uint8_t BAYER[4][4] = {{0, 8, 2, 10}, {12, 4, 14, 6}, {3, 11, 1, 9}, {15, 7, 13, 5}};
  const int bytesPerRow = 48, rows = 48;
  printerInit();
  printer.printf("heat %u\n", heatTime);
  rasterHeader(RASTER_CMD, bytesPerRow, rows);
  for (int y = 0; y < rows; y++) {
    for (int bx = 0; bx < bytesPerRow; bx++) {
      uint8_t b = 0;
      for (int bit = 0; bit < 8; bit++) {
        int x = bx * 8 + bit;
        int level = x * 17 / 384;  // 0(흰색) ~ 16(검정)
        if (BAYER[y % 4][x % 4] < level) b |= 0x80 >> bit;
      }
      printer.write(b);
    }
  }
  printer.print("\n\n\n");
}

// ===== RESULT 처리 =====

void onResult(const Result& r) {
  padOnDone = false;
  rememberPeople(r.people);
  cameraFrames = r.people >= 1 ? cameraFrames + 1 : 0;

  switch (state) {
    case ST_GUIDE:
      if (!cfg.guideOn || window.push(r.guide == GUIDE_OK)) startRound();
      break;
    case ST_MISSION:
      if (window.push(r.missionId == mission && r.match)) {
        beep(2500, 60);
        startCountdown();
      }
      break;
    case ST_REVIEW: {
      // 여러 컷 모드: 앱은 "출력하기"를 누르면 gesture를 계속 엄지 업으로 보낸다
      bool thumb = window.push(r.gesture == GESTURE_THUMB_UP);
      bool palm = palmWindow.push(r.gesture == GESTURE_OPEN_PALM);  // 한 장 모드에서만 온다
      if (thumb) startPrinting();
      else if (palm) startRound();
      break;
    }
    default:
      break;
  }
}

void onConfig(const uint8_t* b) {
  cfg.holdRule = b[0];
  cfg.guideOn = b[1];
  cfg.ledOn = b[2];
  cfg.missionMode = b[3];
  cfg.windowN = max((uint8_t)1, b[4]);
  cfg.needK = max((uint8_t)1, b[5]);
  uint8_t ack[1 + sizeof(Config)] = {CMD_CONFIG_ACK, cfg.holdRule, cfg.guideOn, cfg.ledOn, cfg.missionMode, cfg.windowN, cfg.needK};
  notify(ack, sizeof(ack));
  Serial.printf("CONFIG hold=%u guide=%u led=%u mission=%u N=%u K=%u\n",
                cfg.holdRule, cfg.guideOn, cfg.ledOn, cfg.missionMode, cfg.windowN, cfg.needK);
  // 운영자 "미션 다시 뽑기": 미션 중에 받으면 새 설정으로 다시 고른다
  if (state == ST_MISSION) startMission();
}

// ===== 시간으로 넘어가는 것 =====

void tick() {
  unsigned long now = millis();
  unsigned long inState = now - stateAt;

  switch (state) {
    case ST_IDLE:
      if (nearReads >= PERSON_READS || cameraFrames >= CAMERA_FRAMES) enterGuide();
      break;
    case ST_GUIDE:
      if (now - lastPresentAt >= GUIDE_EMPTY_MS) enterIdle();
      break;
    case ST_MISSION:
      if (inState >= MISSION_TIMEOUT_MS) startCountdown();
      break;
    case ST_COUNTDOWN:
      if (now - stepAt < COUNTDOWN_STEP_MS) break;
      stepAt = now;
      if (countdownN > 1) {
        countdownN--;
        send2(CMD_COUNTDOWN, countdownN);
        beep(1500, 120);
      } else {
        send1(CMD_CAPTURE);
        setState(ST_CAPTURE, false);
        beep(2500, 250);
      }
      break;
    case ST_CAPTURE:
      if (cut < TOTAL_CUTS && inState >= BETWEEN_CUTS_MS) {
        cut++;
        send3(CMD_CUT, cut, TOTAL_CUTS);
        Serial.printf("  컷 %u/%u\n", cut, TOTAL_CUTS);
        startMission();
      } else if (cut >= TOTAL_CUTS && inState >= CAPTURE_TO_REVIEW_MS) {
        window.clear();
        palmWindow.clear();
        setState(ST_REVIEW, false);
      }
      break;
    case ST_REVIEW:
      if (inState >= REVIEW_TIMEOUT_MS) {
        send1(CMD_RESET);
        enterIdle();
      }
      break;
    case ST_PRINTING:
      if (inState >= PRINT_WAIT_MS) {
        Serial.println("  사진을 받지 못함");
        enterIdle();
      }
      break;
    case ST_DONE:
      if (inState >= DONE_TO_IDLE_MS) enterIdle();
      break;
    default:
      break;
  }
}

// ===== LED =====

void fillRing(uint32_t color, int lit = LED_COUNT, uint32_t rest = 0) {
  for (int i = 0; i < LED_COUNT; i++) ring.setPixelColor(i, i < lit ? color : rest);
  ring.show();
}

// 0~255를 오르내리는 값 (period ms)
uint8_t breathe(int period) {
  int t = millis() % period;
  int half = period / 2;
  return (t < half ? t : period - t) * 255 / half;
}

void updateLed() {
  if (!connected) {  // 앱을 기다리는 중: 빨강 천천히
    fillRing(ring.Color(breathe(3000) / 4, 0, 0));
    return;
  }
  if (!cfg.ledOn) {
    fillRing(0);
    return;
  }
  switch (state) {
    case ST_IDLE:
      fillRing(ring.Color(0, 0, 20 + breathe(4000) / 4));
      break;
    case ST_GUIDE:
      fillRing(ring.Color(40, 40, 40));
      break;
    case ST_MISSION:  // 유지 게이지만큼 초록
      fillRing(ring.Color(0, 200, 0), round(window.progress() * LED_COUNT), ring.Color(15, 15, 15));
      break;
    case ST_COUNTDOWN:  // 3·2·1에 맞춰 줄어드는 흰 링
      fillRing(ring.Color(120, 120, 120), countdownN * LED_COUNT / 3);
      break;
    case ST_CAPTURE:  // 찰칵 순간 조명
      fillRing(millis() - stateAt < 400 ? ring.Color(255, 255, 255) : ring.Color(30, 30, 30));
      break;
    case ST_REVIEW:
      fillRing(ring.Color(0, 20 + breathe(2000) / 3, 0));
      break;
    case ST_PRINTING: {  // 도는 파란 점
      int pos = (millis() / 60) % LED_COUNT;
      for (int i = 0; i < LED_COUNT; i++) ring.setPixelColor(i, i == pos ? ring.Color(0, 0, 200) : ring.Color(0, 0, 10));
      ring.show();
      break;
    }
    case ST_DONE:
      fillRing(ring.Color(0, 200, 0));
      break;
    default:
      fillRing(ring.Color(200, 0, 0));
      break;
  }
}

// ===== IR 리모컨 =====

// 리모컨 버튼을 KEY 명령의 키 값으로. 안 쓰는 버튼은 0
uint8_t irKey(uint16_t command) {
  if (command == IR_BTN_PREV) return KEY_PREV;
  if (command == IR_BTN_NEXT) return KEY_NEXT;
  if (command == IR_BTN_OK) return KEY_OK;
  if (command == IR_BTN_BACK) return KEY_BACK;
  for (uint8_t n = 0; n < 10; n++) if (command == IR_DIGITS[n]) return KEY_DIGIT_0 + n;
  return 0;
}

// 터치 대신 쓴다. 화면에서 고르는 일(프레임, 사진, 필터, 완료)은 앱이 KEY를 받아서 한다
void handleIr() {
  if (!IrReceiver.decode()) return;
  IRData d = IrReceiver.decodedIRData;  // resume 뒤에는 덮어써지므로 복사해 둔다
  IrReceiver.resume();
  if ((d.flags & IRDATA_FLAGS_IS_REPEAT) || d.protocol == UNKNOWN) return;  // 누르고 있는 반복 신호와 잡음은 무시
  Serial.printf("IR %s address=0x%X command=0x%X\n", getProtocolString(d.protocol), d.address, d.command);

  if (d.command == IR_BTN_RESET) {
    beep(3000, 40);
    send1(CMD_RESET);
    enterIdle();
    return;
  }
  uint8_t key = irKey(d.command);
  if (key == 0 || !connected || !synced) return;
  beep(3000, 40);
  send2(CMD_KEY, key);
  if (key == KEY_OK && state == ST_IDLE && !padOnDone) {
    enterGuide();  // 사람 감지를 건너뛰고 프레임 고르기부터. 완료 화면의 확인은 앱의 "완료"로만 쓴다
  } else if (key == KEY_NEXT && state == ST_MISSION) {
    startCountdown();  // 미션 건너뛰고 바로 3·2·1
  }
}

// ===== 시리얼 (운영·디버그용) =====

void printMenu() {
  Serial.println();
  Serial.println("== POSEBOOTH-9 ==");
  Serial.println(" s  한 판 바로 시작 (사람 감지 건너뛰기)");
  Serial.println(" r  처음으로 (RESET)");
  Serial.println(" i  지금 상태");
  Serial.println(" p  프린터 글자 시험");
  Serial.println(" P  프린터 종합 시험 (글자 + 체크무늬 + 상태, 단계별 로그)");
  Serial.println(" q  프린터 상태 묻기 (프린터 TX 선이 있어야 답이 옴)");
  Serial.println(" b  보레이트 9600~115200을 돌아가며 글자 시험");
  Serial.println(" x  프린터 TX/RX 핀 맞바꾸고 글자 시험 (선이 거꾸로인지 확인)");
  Serial.println(" g  회색 띠 출력 (진하기 확인)");
  Serial.println(" +  진하게 (가열 시간 +10) 후 회색 띠");
  Serial.println(" -  옅게 (가열 시간 -10) 후 회색 띠");
  Serial.println(" h  이 메뉴");
}

void handleKey(char ch) {
  switch (ch) {
    case 's':
      if (connected && (state == ST_IDLE || state == ST_GUIDE)) startRound();
      break;
    case 'r':
      send1(CMD_RESET);
      enterIdle();
      break;
    case 'i':
      Serial.printf("상태 %s, 컷 %u/%u, 미션 %u, 거리 %d cm, 인원 %u, 연결 %s\n",
                    STATE_NAMES[state], cut, TOTAL_CUTS, mission, lastDistance, recentPeople(), connected ? "됨" : "안 됨");
      Serial.printf("CONFIG hold=%u guide=%u led=%u mission=%u N=%u K=%u\n",
                    cfg.holdRule, cfg.guideOn, cfg.ledOn, cfg.missionMode, cfg.windowN, cfg.needK);
      Serial.printf("가열 시간 %u, 프린터 TX=IO%d RX=IO%d %lu baud\n", heatTime, prnTx, prnRx, prnBaud);
      break;
    case 'p':
      printTestText();
      break;
    case 'P':
      printerFullTest();
      break;
    case 'q':
      queryPrinterStatus();
      break;
    case 'b':
      scanBaud();
      break;
    case 'x':
      swapPrinterPins();
      break;
    case 'g':
      printGraySample();
      break;
    case '+':
    case '-':
      heatTime = constrain(heatTime + (ch == '+' ? 10 : -10), 10, 250);
      Serial.printf("가열 시간 %u (코드에 넣으려면 PRINT_HEAT_TIME %u)\n", heatTime, heatTime);
      printGraySample();
      break;
    case 'h':
      printMenu();
      break;
    case '\r':
    case '\n':
    case ' ':
      break;
    default:
      Serial.printf("모르는 키 '%c' (0x%02X). h로 메뉴\n", ch, ch);
      break;
  }
}

// ===== setup / loop =====

void setup() {
  Serial.begin(115200);

  pinMode(PIN_BUZZER, OUTPUT);
  digitalWrite(PIN_BUZZER, HIGH);  // 켜자마자 소리 나지 않게
  pinMode(PIN_US_TRIG, OUTPUT);
  pinMode(PIN_US_ECHO, INPUT);

  ring.begin();
  ring.setBrightness(LED_BRIGHTNESS);
  fillRing(0);

  printer.begin(prnBaud, SERIAL_8N1, prnRx, prnTx);
  IrReceiver.begin(PIN_IR, DISABLE_LED_FEEDBACK);

  resultQueue = xQueueCreate(32, sizeof(Result));
  configQueue = xQueueCreate(4, sizeof(Config));
  setupBle();

  Serial.println("광고 시작: POSEBOOTH-9");
  printMenu();
  beep(2000, 80);
}

void loop() {
  unsigned long now = millis();

  if (Serial.available()) handleKey(Serial.read());

  // 연결과 끊김
  if (connectEvent) {
    connectEvent = false;
    connectedAt = now;
    synced = false;
    padOnDone = false;
    Serial.println("패드 연결됨");
  }
  if (disconnectEvent) {
    disconnectEvent = false;
    state = ST_IDLE;
    Serial.println("패드 연결 끊김, 다시 광고");
  }
  // 앱이 COMMAND 알림을 구독할 시간을 1초 준 뒤 IDLE부터 맞춘다
  if (connected && !synced && now - connectedAt >= 1000) {
    synced = true;
    enterIdle();
  }

  handleIr();

  uint8_t cfgBytes[sizeof(Config)];
  while (xQueueReceive(configQueue, cfgBytes, 0) == pdTRUE) onConfig(cfgBytes);

  // 거리: 0.2초마다 재서 앱으로 보내고 사람 감지에 쓴다
  if (now - lastDistanceAt >= DISTANCE_EVERY_MS) {
    lastDistanceAt = now;
    lastDistance = readDistanceCm();
    bool near = lastDistance > 0 && lastDistance < PERSON_CM;
    nearReads = near ? nearReads + 1 : 0;
    if (near) lastPresentAt = now;
    if (lastDistance > 0) send3(CMD_DISTANCE, lastDistance & 0xFF, lastDistance >> 8);
  }

  if (connected && synced) {
    Result r;
    while (xQueueReceive(resultQueue, &r, 0) == pdTRUE) {
      if (r.people >= 1) lastPresentAt = now;
      onResult(r);
    }

    // 사진을 다 받았으면 결과를 먼저 답하고(앱은 12초 기다린다) 인쇄한다. 실패면 앱이 한 번 다시 보낸다
    if (photoResult >= 0) {
      int code = photoResult;
      photoResult = -1;
      send3(CMD_PHOTO_RESULT, photoJob, code);
      Serial.printf("  PHOTO_RESULT job=%u code=%d %ux%u\n", photoJob, code, photoW, photoH);
      if (code == 0 && state == ST_PRINTING) {
        updateLed();
        printPhoto();
        send2(CMD_PRINT_DONE, photoJob);
        setState(ST_DONE);
        beep(2000, 100);
        beep(2500, 100);
        beep(3000, 150);
        xQueueReset(resultQueue);  // 인쇄하는 동안 쌓인 옛 결과는 버린다
        padOnDone = true;
      }
    }

    tick();
  }

  static unsigned long lastLedAt = 0;
  if (now - lastLedAt >= 40) {
    lastLedAt = now;
    updateLed();
  }
}
```

# 펌웨어 작업: 8컷 찍고 4장 고르기 (BLE 규약 v0.4)

> 지금 부스는 **4컷**입니다([`firmware-main.md`](firmware-main.md)의 `TOTAL_CUTS 4`). 4컷이면 패드가 네 장을 찍은 순서대로 골라 두고 바로 "출력하기"를 보여 줍니다. 규약은 이 문서와 같고 컷 수만 다릅니다.

인생네컷처럼 한 판에 **8컷을 찍고, 패드에서 4장을 골라 네컷 스트립으로 출력**합니다. 사진 고르기는 패드가 혼자 하고, ESP32는 컷을 여덟 번 돌린 뒤 지금처럼 REVIEW에서 엄지 업을 기다리면 됩니다.

`CUT` 명령을 보내지 않는 펌웨어면 패드는 예전처럼 한 장 모드로 동작합니다. 그래서 펌웨어를 바꾸는 동안에도 부스는 돌아갑니다.

## 흐름

```
IDLE → GUIDE ─(자리 OK)→ ┌ CUT n/8 → MISSION ─(N/K 성공 또는 10초 지남)→ COUNTDOWN 3·2·1 → CAPTURE ┐ × 8
                         └──────────────────────── 찰칵 뒤 약 1.5초 ────────────────────────────────┘
→ REVIEW (패드가 4장 고르기 → 엄지 업 1초) → SEND_PHOTO → PRINTING → PRINT_DONE → DONE → IDLE
```

## 추가한 명령

| 이름 | 방향 | 특성 | 바이트 |
|---|---|---|---|
| `CUT` | ESP32 → 패드 | COMMAND (Notify) | `[0x0C, 지금 컷(1부터), 전체 컷 수]` (3바이트) |

- 컷마다 `MISSION`보다 **먼저** 보냅니다. 첫 컷(`01 08`)을 받으면 패드는 새 판으로 보고 앞 판의 사진을 버립니다.
- 전체 컷 수는 8을 권장합니다(1~255 가능, 1이면 한 장 모드).

## ESP32가 할 일

1. **GUIDE에서 자리가 맞으면** `cut = 1`, 이번 판에 낸 미션 목록을 비우고 `CUT 1/8` → `MISSION`을 보냅니다.
2. **MISSION**: 지금처럼 RESULT로 N/K를 봅니다. 추가로 **10초 안에 성공하지 못하면 그냥 COUNTDOWN을 시작**합니다. 8컷이 한 미션에서 멈추지 않게 하기 위해서입니다.
3. **COUNTDOWN 3·2·1 → CAPTURE**는 지금과 같습니다.
4. **CAPTURE 뒤**:
   - `cut < 8`이면 약 1.5초 기다린 뒤(패드가 사진을 찍을 시간) `cut++`, `CUT cut/8` → `MISSION`을 보냅니다. REVIEW로 가지 않습니다.
   - `cut == 8`이면 지금처럼 REVIEW로 갑니다. 패드는 마지막 사진을 찍으면 스스로 고르기 화면으로 넘어갑니다.
5. **미션 고르기**: `docs/firmware-missions.md`의 인원수 규칙을 그대로 쓰고, **한 판 안에서는 이미 낸 미션을 피합니다.** 묶음의 미션을 다 쓰면 다시 처음부터 고릅니다.
6. **REVIEW**: 지금처럼 RESULT의 `gesture`가 엄지 업(1)인 프레임으로 N/K를 보고 `SEND_PHOTO`를 보냅니다.
   - 사진 고르기는 패드 화면 **터치**로 합니다. 패드는 **4장을 다 고르기 전에는 gesture를 0으로** 보냅니다. 그래서 고르는 동안 출력이 시작되지 않습니다.
   - 다 고른 뒤 손님이 **"출력하기" 버튼**을 누르면, 패드는 이후 RESULT의 gesture를 계속 엄지 업(1)으로 보냅니다(실제로 엄지 업을 들어도 같습니다). 그래서 펌웨어는 지금의 엄지 업 N/K 판정을 그대로 쓰면 됩니다.
   - 손바닥(2)은 보내지 않습니다. 다시 고르기는 패드 화면 버튼으로 합니다.
7. **사진 크기**: 받는 출력 이미지는 **384 × 1216 (58,368바이트)** 네컷 스트립입니다. PHOTO 수신 버퍼와 `totalBytes` 상한을 이 크기 이상으로 잡아 주세요. 한 줄은 지금처럼 48바이트입니다.

## 예시 코드 (Arduino)

```cpp
const uint8_t CMD_CUT = 0x0C;
const uint8_t TOTAL_CUTS = 8;
const uint32_t MISSION_TIMEOUT_MS = 10000;
const uint32_t BETWEEN_CUTS_MS = 1500;

uint8_t cut = 0;
uint32_t missionStartedAt = 0;

void sendCut() {
  uint8_t msg[3] = {CMD_CUT, cut, TOTAL_CUTS};
  notifyCommand(msg, 3);
}

void startRound() {          // GUIDE에서 자리가 맞았을 때
  cut = 1;
  clearUsedMissions();
  sendCut();
  startMission();
}

void startMission() {
  currentMission = pickMissionAvoidingUsed();   // firmware-missions.md 규칙 + 이번 판에 낸 것 피하기
  clearHoldWindow();
  sendMission(currentMission);
  sendState(STATE_MISSION);
  missionStartedAt = millis();
}

void loopMission() {          // MISSION 상태에서 RESULT를 받을 때마다
  if (holdSucceeded() || millis() - missionStartedAt > MISSION_TIMEOUT_MS) startCountdown();
}

void afterCapture() {         // CAPTURE를 보낸 뒤
  if (cut < TOTAL_CUTS) {
    delay(BETWEEN_CUTS_MS);   // 실제로는 타이머로
    cut++;
    sendCut();
    startMission();
  } else {
    enterReview();            // 지금처럼 엄지 업 N/K를 기다린다
  }
}
```

## 패드 화면 (참고)

- 미션·카운트다운·찰칵 화면에 `3/8`처럼 컷 번호가 보입니다.
- 고르기 화면: 8장을 4장씩 두 줄로 보여 줍니다. **사진을 누르면 고르고, 다시 누르면 뺍니다.** 누른 순서가 스트립의 위에서 아래 순서입니다. "다시 고르기"는 모두 뺍니다.
- 4장을 다 고르면 오른쪽에 출력될 스트립 미리보기가 뜨고 **"출력하기"** 버튼이 나옵니다. 엄지 업 1초로도 출력됩니다.
- QR 다운로드에는 고른 네 장을 인쇄와 같은 배치로 이어 붙인 컬러 네컷 한 장(`strip.jpg`, 1152×3648)이 올라갑니다.

## 시간

한 판에 대략 GUIDE 3초 + 컷당 5~14초 × 8 + 고르기 10~20초 + 전송·인쇄입니다. 미션을 바로바로 하면 1분 남짓, 시간 초과가 많으면 2분 정도 걸립니다. 줄을 줄이려면 `TOTAL_CUTS`나 `MISSION_TIMEOUT_MS`를 줄여 보세요.

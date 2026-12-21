# 펌웨어 작업: 인원수에 맞춰 미션 고르기 (BLE 규약 v0.3)

카메라에 보이는 인원수에 따라 미션을 고릅니다. 1명이면 혼자 포즈, 2명이면 2인 포즈, 3명 이상이면 단체 포즈입니다. 판정은 지금처럼 패드가 하고, **ESP32는 인원수를 보고 미션 번호만 고르면 됩니다.**

## 바뀐 점 요약

| 항목 | v0.2까지 | v0.3 |
|---|---|---|
| RESULT `people` (8번째 바이트) | 인식된 사람 수 전부 | **사진에 함께 찍히는 참여자 수**. 멀리 지나가는 사람(가장 크게 보이는 사람보다 어깨너비가 절반 미만)은 빼고 셉니다. 0~4 |
| MISSION 번호 | 1, 3, 4 | 아래 표 (1~23, 2와 8은 비움) |
| CONFIG `missionMode` (4번째 바이트) | 0~4 | 0 = 인원수에 맞춰 무작위, 그 밖의 값 = 그 번호로 고정 (0~255) |

RESULT 크기(8바이트)와 순서, 나머지 명령은 그대로입니다.

## 미션 번호

| 묶음 | 번호 | 미션 | 무작위로 고름 |
|---|---|---|---|
| 혼자 (참여자 0~1명) | 1 | 만세 | O |
| | 3 | 브이 | O |
| | 4 | 활짝 웃기 | X (웃음 인식이 아직 없음, 고정으로만) |
| | 5 | 엄지 척 | O |
| | 6 | 손 인사 | O |
| | 7 | 입 가리기 | O |
| | 8 | (비움: 팔짱은 인식이 불안정해 뺐음) | - |
| 둘이 (2명) | 10 | 같이 만세 | O |
| | 11 | 하이파이브 | O |
| | 12 | 어깨동무 | O |
| | 13 | 앉고 서고 | O |
| | 14 | 거울 포즈 | O |
| 여럿이 (3~4명) | 20 | 다같이 만세 | O |
| | 21 | 한 명만 만세 | O |
| | 22 | 파도 타기 | O |
| | 23 | 가운데 가리키기 | O |

번호 규칙은 혼자 1~9, 둘이 10~19, 여럿이 20~29입니다. 앞으로 포즈를 더해도 이 범위 안에서 늘립니다.

5·6·11·13번은 친구끼리 하기 부담스러운 포즈(꽃받침, 주먹 볼콕, 반쪽 하트 합체, 볼 맞대기)를 간단한 포즈로 바꾼 것입니다. 번호와 "무작위로 고름"은 그대로라 펌웨어는 고칠 것이 없습니다. 다만 이전 실험 로그의 이 번호들은 예전 포즈입니다.

## 고르는 방법

1. **인원수 세기**: RESULT를 받을 때마다 `people`을 최근 10개(약 1초)까지 기억합니다.
2. **미션을 낼 때**(GUIDE → MISSION, 그리고 REVIEW에서 손바닥으로 다시 찍을 때) 최근 10개 중 **가장 많이 나온 값**을 인원수로 씁니다. 같은 횟수면 큰 값입니다. 한두 프레임 튀는 값은 무시됩니다.
3. 인원수로 묶음을 정합니다: `0 또는 1 → 혼자`, `2 → 둘이`, `3 이상 → 여럿이`.
4. 그 묶음에서 "무작위로 고름"이 O인 미션 중 하나를 무작위로 골라 `MISSION` 명령으로 보냅니다.
5. `missionMode`가 0이 아니면 인원수와 상관없이 그 번호를 씁니다.

N/K 유지 판정은 지금과 같습니다. RESULT의 `missionId`가 보낸 번호와 같고 `match`가 1인 프레임을 셉니다.

## CONFIG를 받으면: 미션 다시 뽑기

패드 운영자 설정의 **"미션 다시 뽑기"** 버튼은 CONFIG를 다시 보냅니다. ESP32가 **MISSION 상태에서 CONFIG를 받으면**, 새 설정으로 위 방법대로 미션을 다시 골라 `MISSION` 명령을 보내 주세요. N/K 창도 비웁니다. 다른 상태에서는 지금처럼 설정만 바꾸면 됩니다.

```cpp
void onConfig(const uint8_t* cfg) {
  applyConfig(cfg);           // 지금 하던 대로
  sendConfigAck(cfg);
  if (state == STATE_MISSION) {
    currentMission = pickMission(config.missionMode);
    clearHoldWindow();
    sendMission(currentMission);
  }
}
```

현장에서 특정 포즈만 반복해 시험할 때(미션 고정 → 다시 뽑기) 처음부터 다시 돌지 않아도 됩니다.

## 예시 코드 (Arduino)

```cpp
const uint8_t SOLO_POOL[]  = {1, 3, 5, 6, 7};   // 2·8은 비운 번호
const uint8_t DUO_POOL[]   = {10, 11, 12, 13, 14};
const uint8_t GROUP_POOL[] = {20, 21, 22, 23};

const int PEOPLE_WINDOW = 10;
uint8_t peopleSeen[PEOPLE_WINDOW];
int peopleCount = 0, peopleHead = 0;

// RESULT를 받을 때마다
void rememberPeople(uint8_t people) {
  peopleSeen[peopleHead] = people;
  peopleHead = (peopleHead + 1) % PEOPLE_WINDOW;
  if (peopleCount < PEOPLE_WINDOW) peopleCount++;
}

// 최근 값 중 가장 많이 나온 인원수(같으면 큰 값)
uint8_t recentPeople() {
  int counts[5] = {0};  // 0~4명
  for (int i = 0; i < peopleCount; i++) counts[min(peopleSeen[i], (uint8_t)4)]++;
  int best = 0;
  for (int n = 1; n <= 4; n++) if (counts[n] >= counts[best]) best = n;
  return best;
}

uint8_t pickMission(uint8_t missionMode) {
  if (missionMode != 0) return missionMode;
  uint8_t n = recentPeople();
  if (n >= 3) return GROUP_POOL[random(sizeof(GROUP_POOL))];
  if (n == 2) return DUO_POOL[random(sizeof(DUO_POOL))];
  return SOLO_POOL[random(sizeof(SOLO_POOL))];
}
```

## 알아둘 점

- **판정이 안 되는 프레임**: 2인 미션인데 한 명이 화면에서 빠지면 패드는 그 프레임을 판정하지 않고 `match = 0`을 보냅니다. 유지 게이지가 차지 않을 뿐 실패 처리는 하지 않으니, 펌웨어도 지금처럼 N/K만 보면 됩니다.
- **자리 안내는 아직 한 사람 기준**: GUIDE의 앞뒤·좌우 안내는 가장 크게 보이는 사람을 기준으로 합니다. 여럿이 찍을 때도 가운데 사람이 맞으면 대개 다 들어오지만, 무리 전체 기준 안내는 다음 작업입니다.
- **최대 4명**: 패드의 포즈 인식이 4명까지라 `people`도 최대 4입니다.
- **Mock 모드**: 펌웨어 없이도 `MockBoothLink`가 위와 같은 방법으로 고릅니다.

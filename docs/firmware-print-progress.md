# 펌웨어 작업: 인쇄 진행률 알림 (BLE 규약 v0.2)

패드 앱은 출력 화면을 두 단계로 보여줍니다.

1. **1/2 보내기**: 패드가 PHOTO 특성으로 사진을 보내는 진행률 (앱이 직접 계산, 펌웨어 작업 없음)
2. **2/2 인쇄**: ESP32가 프린터로 넘긴 진행률 ← **이 문서의 작업**

ESP32가 진행률을 알려주지 않으면 앱은 2단계에서 퍼센트 없이 "종이가 나오는 중이에요"와 움직이는 막대만 보여줍니다. 그러니 펌웨어를 바꾸기 전에도 앱은 정상 동작합니다.

## 추가할 명령

| 이름 | 방향 | 특성 | 바이트 |
|---|---|---|---|
| `PRINT_PROGRESS` | ESP32 → 패드 | COMMAND (Notify) | `[0x0B, jobId, percent]` (3바이트) |

- `jobId`: 이번 출력의 `SEND_PHOTO`에 넣었던 값을 그대로 씁니다. 다르면 앱이 무시합니다.
- `percent`: 0~100. **프린터로 넘긴 줄 수 ÷ 이미지 높이 × 100** 입니다. 100보다 큰 값은 앱이 100으로 봅니다.
- 다른 명령과 같은 COMMAND 특성으로 Notify 합니다(`PRINT_DONE`을 보내는 그 함수).

## 보내는 시점

```
패드                              ESP32                         프린터
 | <---- SEND_PHOTO(job) -------- |                               |
 | ----- PHOTO START/DATA/END --> |                               |
 | <---- PHOTO_RESULT(job, OK) -- |                               |
 |                                | ---- 래스터 줄 쓰기 (UART) --> |
 | <---- PRINT_PROGRESS(job, 5) - |                               |
 | <---- PRINT_PROGRESS(job, 10)- |                               |
 |            ...                 |            ...                |
 | <---- PRINT_PROGRESS(job,100)- |                               |
 |                                | (용지 이송·마무리)             |
 | <---- PRINT_DONE(job) -------- |                               |
```

- `PHOTO_RESULT(OK)`를 보낸 **뒤**, 프린터로 줄을 쓰기 시작하면서 보냅니다.
- **5%가 오를 때마다 한 번**, 그리고 마지막 줄에서 100을 한 번 보냅니다. 한 번 출력에 약 20번입니다.
- 값은 **줄어들지 않게** 보냅니다(같은 값 반복은 괜찮음).
- `PRINT_DONE`은 지금처럼 프린터가 실제로 끝났을 때 보냅니다. 앱은 100%를 받아도 `PRINT_DONE`이 와야 완료 화면으로 넘어갑니다.

## 예시 코드 (Arduino)

지금 펌웨어의 함수 이름에 맞춰 바꿔 주세요. `notifyCommand()`는 COMMAND 특성으로 Notify 하는 함수, `printerWriteRow()`는 한 줄(48바이트)을 프린터 UART로 쓰는 부분을 가리킵니다.

```cpp
const uint8_t CMD_PRINT_PROGRESS = 0x0B;

void sendPrintProgress(uint8_t jobId, uint8_t percent) {
  uint8_t msg[3] = {CMD_PRINT_PROGRESS, jobId, percent};
  notifyCommand(msg, sizeof(msg));
}

// image: 받은 1비트 래스터, 한 줄 = width / 8 바이트, 1 = 검은 점
void printImage(uint8_t jobId, const uint8_t* image, uint16_t width, uint16_t height) {
  const uint16_t bytesPerRow = width / 8;
  int lastPercent = 0;

  for (uint16_t row = 0; row < height; row++) {
    printerWriteRow(image + row * bytesPerRow, bytesPerRow);

    int percent = (row + 1) * 100 / height;
    if (percent >= lastPercent + 5 || row == height - 1) {
      sendPrintProgress(jobId, (uint8_t)percent);
      lastPercent = percent;
    }
  }

  // 지금처럼 프린터가 끝나면 PRINT_DONE
}
```

## 주의할 점

- **실제 종이보다 조금 앞설 수 있음**: 퍼센트는 "UART로 넘긴 줄 수" 기준입니다. 프린터 안에 버퍼가 있어서 종이가 실제로 나오는 위치보다 약간 빠를 수 있습니다. 앱이 `PRINT_DONE`으로 완료를 판단하므로 문제는 없습니다.
- **Notify 때문에 인쇄가 끊기지 않게**: 알림은 3바이트, 출력당 약 20번이라 부담이 작습니다. 그래도 줄 쓰기 반복문 안에서 BLE 호출이 오래 막히면 인쇄 줄무늬가 생길 수 있으니, 막히면 알림을 건너뛰고 다음 5%에서 보내도 됩니다.
- **인쇄가 실패하면**: 진행률을 더 보내지 않으면 됩니다. 지금의 오류 처리(`STATE ERROR` 등)는 그대로입니다.

## 같이 준비할 것: 네컷 스트립 크기

리디자인에서 출력 이미지가 한 장(384×480)에서 네컷 스트립으로 커질 예정입니다. 앱 쪽은 아직 384×480 그대로입니다.

| | 크기 | 바이트(1비트) |
|---|---|---|
| 지금 | 384 × 480 | 23,040 |
| 네컷 스트립 (예정) | 384 × 1216 | 58,368 |

PHOTO 수신 버퍼나 `totalBytes` 상한이 23,040에 맞춰져 있다면 58,368 이상을 받을 수 있게 늘려 주세요. 폭은 384 그대로라 한 줄 크기(48바이트)는 같습니다.

## 같이 준비할 것: 완료 화면 시간 (QR)

완료(`DONE`) 화면에 사진·타임랩스 받기 QR이 뜹니다(`docs/cloud-setup.md`). 손님이 폰을 꺼내 QR을 찍을 시간이 필요해서, 앱은 손님이 **"완료" 버튼을 누를 때까지** 완료 화면을 띄워 둡니다.

- 펌웨어는 지금처럼 `PRINT_DONE` 뒤 원하는 때에 `STATE IDLE`을 보내면 됩니다. 완료 화면 동안 받은 `STATE`는 앱이 기억해 두었다가 "완료"를 누르면 따라갑니다(IDLE 뒤 GUIDE까지 갔으면 GUIDE로).
- 완료 화면 동안 앱은 RESULT를 보내지 않습니다. QR을 찍는 손님을 보고 새 판(자리 안내 통과·미션)을 시작하지 않게 하려는 것이니, RESULT가 몇 분 끊겨도 연결을 끊거나 오류로 보지 말아 주세요.
- 그래도 펌웨어가 `CUT`·`MISSION` 등으로 새 판을 시작하면 앱은 그쪽을 따라갑니다. `RESET`도 바로 처음 화면으로 돌아갑니다.
- 앱은 인쇄하는 동안 올리기를 시작하므로, 보통 완료 화면이 뜰 때쯤 QR이 준비됩니다. 늦으면 "QR을 만드는 중이에요"가 먼저 보입니다.

## 시험 방법

- **펌웨어 없이 앱만**: 설정에서 Mock 모드를 켜면 `MockBoothLink`가 인쇄 중 5%마다 `PRINT_PROGRESS`를 보냅니다.
- **nRF Connect로**: README의 "ESP32 없이 BLE 시험하기"처럼 GATT 서버를 만들고, 출력 화면에서 COMMAND 특성으로 `0B 01 32`(job 1, 50%)를 Notify 하면 2단계 막대가 50%가 됩니다. job 번호는 앞서 보낸 `05 01`(SEND_PHOTO job 1)과 같아야 합니다.

## 앱 쪽 구현 위치

- 규약: `shared/src/commonMain/kotlin/com/yongho/posephotobooth/ble/Protocol.kt` (`CMD_PRINT_PROGRESS`, `BoothCommand.PrintProgress`)
- 처리: `booth/BoothViewModel.kt` (`photoSent`, `paperProgress`)
- 화면: `ui/StateOverlay.kt` (`PrintingOverlay`)
- Mock: `ble/MockBoothLink.kt`

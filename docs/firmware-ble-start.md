# 펌웨어 작업: ESP32 BLE 연결 시작하기

패드 앱과 ESP32가 BLE로 연결되는지 확인하는 최소 스케치입니다. 진행 상태 머신, PHOTO 조립, 프린터 출력은 아직 없고 **연결과 양방향 통신 확인**까지만 합니다.

ESP32 core 3.3.12, 보드 `ESP32 Dev Module`로 컴파일을 확인했습니다(플래시 83% 사용).

## UUID

UUID는 ESP32에서 찾는 값이 아니라 **펌웨어에 적어 넣는 값**입니다. 앱의 `shared/src/commonMain/kotlin/com/yongho/posephotobooth/ble/Protocol.kt`와 같은 값을 쓰면 됩니다. 한쪽만 바꾸면 연결이 안 됩니다.

| 이름 | UUID | 방향 | 속성 |
|---|---|---|---|
| 서비스 | `7dcf431a-8d39-4953-81bd-9b8bf1b34a6e` | | |
| RESULT | `1827062a-d803-4d55-8c01-555d4d99b20e` | 패드 → ESP32 | Write Without Response |
| COMMAND | `56d3cdc8-21ea-48d0-8b16-47a857351308` | ESP32 → 패드 | Notify |
| PHOTO | `fcce1807-016a-4a7b-86e8-20953f0f6025` | 패드 → ESP32 | Write |
| CONFIG | `ccfe66cd-b13e-4fd6-a00c-9a9464833159` | 패드 → ESP32 | Write |

패드는 MAC 주소가 아니라 **광고에 들어 있는 서비스 UUID**로 ESP32를 찾습니다. iOS는 앱에 MAC 주소를 알려 주지 않습니다.

## 올리는 방법

1. Arduino IDE > 보드 매니저에서 `esp32` (Espressif Systems)를 설치합니다. 라이브러리는 따로 설치할 필요가 없습니다.
2. 보드: `ESP32 Dev Module`, 포트: ESP32가 꽂힌 USB 포트를 고릅니다.
3. 아래 코드를 `posebooth_ble.ino`로 저장하고 업로드합니다.
4. 시리얼 모니터를 **115200**으로 열면 `광고 시작: POSEBOOTH-9`가 보입니다.

## 코드

```cpp
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLE2902.h>

// 앱의 Protocol.kt와 같은 값이어야 한다
#define SERVICE_UUID "7dcf431a-8d39-4953-81bd-9b8bf1b34a6e"
#define RESULT_UUID  "1827062a-d803-4d55-8c01-555d4d99b20e"
#define COMMAND_UUID "56d3cdc8-21ea-48d0-8b16-47a857351308"
#define PHOTO_UUID   "fcce1807-016a-4a7b-86e8-20953f0f6025"
#define CONFIG_UUID  "ccfe66cd-b13e-4fd6-a00c-9a9464833159"

BLECharacteristic* commandChar;
bool connected = false;

class ServerCb : public BLEServerCallbacks {
  void onConnect(BLEServer*) override {
    connected = true;
    Serial.println("패드 연결됨");
  }
  void onDisconnect(BLEServer* s) override {
    connected = false;
    Serial.println("패드 연결 끊김, 다시 광고");
    s->startAdvertising();
  }
};

// 패드가 초당 10번 보내는 인식 결과 8바이트
// [seq, missionId, match, score, gesture, smile, guide, people]
class ResultCb : public BLECharacteristicCallbacks {
  void onWrite(BLECharacteristic* c) override {
    auto v = c->getValue();
    if (v.length() != 8) return;
    const uint8_t* b = (const uint8_t*)v.c_str();
    Serial.printf("RESULT mission=%u match=%u score=%u gesture=%u people=%u\n",
                  b[1], b[2], b[3], b[4], b[7]);
  }
};

// PHOTO, CONFIG는 일단 받은 길이만 찍는다
class LogCb : public BLECharacteristicCallbacks {
  const char* name;
public:
  LogCb(const char* n) : name(n) {}
  void onWrite(BLECharacteristic* c) override {
    Serial.printf("%s %u bytes\n", name, (unsigned)c->getValue().length());
  }
};

void sendCommand(const uint8_t* data, size_t len) {
  if (!connected) return;
  commandChar->setValue((uint8_t*)data, len);
  commandChar->notify();
}

void setup() {
  Serial.begin(115200);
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
     ->setCallbacks(new LogCb("PHOTO"));
  svc->createCharacteristic(CONFIG_UUID, BLECharacteristic::PROPERTY_WRITE)
     ->setCallbacks(new LogCb("CONFIG"));
  svc->start();

  BLEAdvertising* adv = BLEDevice::getAdvertising();
  adv->addServiceUUID(SERVICE_UUID);
  adv->setScanResponse(true);  // 이름은 스캔 응답으로 보내서 광고 31바이트에 UUID 자리를 남긴다
  BLEDevice::startAdvertising();
  Serial.println("광고 시작: POSEBOOTH-9");
}

void loop() {
  // 시리얼 모니터에서 글자를 보내 명령을 시험한다
  if (Serial.available()) {
    char ch = Serial.read();
    if (ch == 'g') { uint8_t m[] = {0x01, 0x01}; sendCommand(m, 2); Serial.println("> STATE GUIDE"); }
    if (ch == 'm') { uint8_t m[] = {0x02, 0x01}; sendCommand(m, 2); Serial.println("> MISSION 1"); }
    if (ch == '3') { uint8_t m[] = {0x03, 0x03}; sendCommand(m, 2); Serial.println("> COUNTDOWN 3"); }
    if (ch == 'c') { uint8_t m[] = {0x04};       sendCommand(m, 1); Serial.println("> CAPTURE"); }
    if (ch == 'r') { uint8_t m[] = {0x09};       sendCommand(m, 1); Serial.println("> RESET"); }
  }
}
```

`setScanResponse(true)`는 지우지 마세요. 128비트 UUID(18바이트)와 이름 `POSEBOOTH-9`(13바이트)를 광고 하나에 넣으면 31바이트를 넘어 UUID가 빠질 수 있고, 그러면 패드가 ESP32를 찾지 못합니다.

## 시험 순서

1. **광고 확인**: 휴대폰에 nRF Connect(iPhone은 LightBlue도 됨)를 설치하고 Scan을 누릅니다. `POSEBOOTH-9`의 광고 정보에 서비스 UUID `7dcf431a-...`가 보이면 됩니다. 확인한 뒤 휴대폰 연결은 끊어 두세요. 한 번에 한 기기만 연결됩니다.
2. **패드 연결**: 패드 앱 화면 오른쪽 위를 길게 눌러 설정을 열고 **Mock 모드를 끕니다**. 상단 상태 바가 "BLE · 연결됨"이 되고 시리얼에 `패드 연결됨`이 찍혀야 합니다.
3. **패드 → ESP32**: 시리얼에 `RESULT mission=... score=...`가 초당 10번 찍히면 됩니다. 연결 직후 `CONFIG 6 bytes`도 한 번 찍힙니다.
4. **ESP32 → 패드**: 시리얼 모니터 입력창에 아래 글자를 보내고 패드 화면이 바뀌는지 봅니다.

   | 글자 | 보내는 명령 | 바이트 |
   |---|---|---|
   | `g` | STATE GUIDE | `01 01` |
   | `m` | MISSION 1 (만세) | `02 01` |
   | `3` | COUNTDOWN 3 | `03 03` |
   | `c` | CAPTURE | `04` |
   | `r` | RESET | `09` |

## 안 될 때

| 증상 | 확인할 것 |
|---|---|
| 패드가 계속 "찾는 중" | nRF Connect로 광고에 서비스 UUID가 있는지, 휴대폰이 ESP32에 연결된 채로 남아 있지 않은지 |
| 연결은 되는데 RESULT가 안 찍힘 | RESULT 특성이 `PROPERTY_WRITE_NR`인지, UUID 오타가 없는지 |
| 글자를 보내도 화면이 안 바뀜 | COMMAND에 `BLE2902` 디스크립터가 있는지, 시리얼 모니터 줄 끝 설정과 상관없이 첫 글자가 맞는지 |
| HC-05 / HC-06을 쓰는 경우 | BLE가 아닌 일반 블루투스라서 iPad와 연결되지 않습니다. ESP32를 쓰세요 |

## 다음 단계

- 9조 회로도대로 배선했으면 부품 시험: [`firmware-hardware-test.md`](firmware-hardware-test.md)
- 진행 상태 머신과 미션 고르기: [`firmware-missions.md`](firmware-missions.md), [`firmware-8cuts.md`](firmware-8cuts.md)
- PHOTO 조각 모으기와 CRC 확인: 앱의 `ble/PhotoReceiver.kt`가 참고 구현입니다
- 인쇄 진행률 알림: [`firmware-print-progress.md`](firmware-print-progress.md)
- 프린터 코드까지 넣어 플래시가 모자라면 Arduino IDE > 도구 > Partition Scheme을 `Huge APP`으로 바꿉니다.

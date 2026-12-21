# 펌웨어 작업: 부품 시험 (9조 회로도 Rev 1.0)

`9조_회로도_빵판배선도.pdf`대로 배선한 뒤, 부품이 하나씩 동작하는지와 패드 BLE 연결을 함께 확인하는 스케치입니다. [`firmware-ble-start.md`](firmware-ble-start.md)의 BLE 코드에 부품 시험을 더했습니다.

ESP32 core 3.3.12, 보드 `ESP32 Dev Module`, Adafruit NeoPixel 1.16.0으로 컴파일을 확인했습니다. 실제 보드에서는 아직 돌려 보지 않았습니다.

**IR 리모컨 코드는 지금 주석 처리돼 있습니다.** 다시 쓸 때는 IRremote(Armin Joachimsmeyer, 4.7.1에서 확인)를 설치하고 `// IR 보류` 표시가 있는 세 곳의 주석을 풀면 됩니다. 리모컨 버튼 코드 확인과 버튼 기능은 전체 펌웨어 [`firmware-main.md`](firmware-main.md)에 들어 있습니다.

## 핀

| 부품 | 부품 핀 | ESP32 | 비고 |
|---|---|---|---|
| IR 수신기 1838 (단품) | OUT | IO34 | 둥근 면 기준 왼쪽부터 OUT · GND · VCC |
| 부저 (패시브, LOW 트리거) | I/O | IO25 | LOW일 때 소리, 쉴 때 HIGH |
| 초음파 (HC-SR04P) | Trig / Echo | IO26 / IO27 | 3.3V 전원 |
| LED 링 (WS2812 24구) | D | IO13 | +5V, 밝기 30% |
| 감열 프린터 (QR701) | RX / TX | IO17 / IO16 | TX는 선택, 전원 9V 따로 |

## 전원 넣기 전에 확인

- [ ] JP1 점퍼가 **1-2(3.3V)** 쪽인지 (빨간 V 핀 = 3.3V)
- [ ] 9V 어댑터가 **프린터에만** 가는지. ESP32나 빵판에 9V가 닿으면 부품이 탑니다
- [ ] 프린터 GND, 빵판 − 줄, 쉴드 GND가 모두 이어져 있는지
- [ ] 프린터 TX(→ IO16)는 3.3V일 때만 연결. 5V면 빼 두세요

시험할 때는 **Mac USB를 ESP32 보드에 꽂고 보조배터리는 빼 두세요.** USB 전원이 두 군데서 들어가지 않게 하려는 것이고, 시리얼 모니터도 이 USB로 봅니다. Mac USB 전류는 넉넉하지 않아서 LED 시험은 흰색 없이 한 색씩만 켭니다.

## 준비

1. Arduino IDE > 라이브러리 매니저에서 **Adafruit NeoPixel**을 설치합니다(이미 설치돼 있음). IR 코드는 지금 주석 처리돼 있어서 IRremote는 필요 없습니다.
2. 보드 `ESP32 Dev Module`로 아래 코드를 `posebooth_hwtest.ino`로 저장하고 업로드합니다.
3. 시리얼 모니터를 **115200**으로 엽니다. 켜질 때 부저가 짧게 "삑" 하고 메뉴가 찍히면 됩니다.

## 코드

```cpp
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLE2902.h>
#include <Adafruit_NeoPixel.h>
// #include <IRremote.hpp>  // IR 보류. 다시 쓸 때 IRremote 라이브러리 설치 후 주석 해제

// 핀 (9조 회로도 Rev 1.0)
#define PIN_IR       34   // IR 수신 S (입력 전용 핀)
#define PIN_BUZZER   25   // LOW일 때 소리, 쉴 때는 HIGH
#define PIN_US_TRIG  26
#define PIN_US_ECHO  27
#define PIN_LED      13
#define PIN_PRN_TX   17   // ESP32 TX → 프린터 RX
#define PIN_PRN_RX   16   // 프린터 TX → ESP32 RX (선택)

#define LED_COUNT      24
#define LED_BRIGHTNESS 76    // 255의 30%
#define PRINTER_BAUD   9600  // 프린터 셀프 테스트 종이에 적힌 값으로 바꾼다
// 비트맵 명령: 0 = GS v 0 (ESC/POS 표준), 1 = DC2 * (Adafruit 계열)
// 사진이 중국어 글자로 찍히면 프린터가 그 명령을 모르는 것이다. 다른 쪽으로 바꾼다
#define RASTER_CMD     0
#define BAND_ROWS      48    // 한 번에 보내는 줄 수. 프린터 버퍼가 작아도 넘치지 않게

// 앱의 Protocol.kt와 같은 값이어야 한다
#define SERVICE_UUID "7dcf431a-8d39-4953-81bd-9b8bf1b34a6e"
#define RESULT_UUID  "1827062a-d803-4d55-8c01-555d4d99b20e"
#define COMMAND_UUID "56d3cdc8-21ea-48d0-8b16-47a857351308"
#define PHOTO_UUID   "fcce1807-016a-4a7b-86e8-20953f0f6025"
#define CONFIG_UUID  "ccfe66cd-b13e-4fd6-a00c-9a9464833159"

Adafruit_NeoPixel ring(LED_COUNT, PIN_LED, NEO_GRB + NEO_KHZ800);
HardwareSerial& printer = Serial2;

BLECharacteristic* commandChar;
volatile bool connected = false;
volatile int lastMatch = -1;   // RESULT의 match. BLE 콜백에서 쓰고 loop에서 읽는다
bool distanceLog = false;      // 'u'로 켜고 끄는 거리 연속 출력
unsigned long lastDistanceAt = 0;

// PHOTO 수신 (네컷 스트립 384 x 1216까지)
#define PHOTO_MAX 58368
uint8_t photoBuf[PHOTO_MAX];
uint8_t photoJob = 0;
uint16_t photoW = 0, photoH = 0;
uint32_t photoTotal = 0, photoCrc = 0, photoReceived = 0;
uint16_t photoNextIndex = 0;
bool photoBad = false;
volatile int photoResult = -1;  // END에서 정해지는 결과 코드. loop에서 답하고 인쇄한다
uint8_t nextJobId = 1;

// 'a'로 도는 한 판. 실제 부스는 8컷이고, 시험이라 줄였다(앱은 min(4, 컷 수)장을 고른다)
#define ROUND_CUTS     4
#define THUMB_FRAMES   8     // 엄지 업이 연속 8프레임(약 0.8초)이면 출력 시작
volatile bool reviewing = false;  // REVIEW에서 엄지 업을 기다리는 중
volatile int thumbStreak = 0;
unsigned long doneAt = 0;         // PRINT_DONE 보낸 시각. 5초 뒤 IDLE

// ---------- BLE ----------

class ServerCb : public BLEServerCallbacks {
  void onConnect(BLEServer*) override {
    connected = true;
    Serial.println("패드 연결됨");
  }
  void onDisconnect(BLEServer* s) override {
    connected = false;
    lastMatch = -1;
    reviewing = false;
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
    lastMatch = b[2];
    // 앱은 "출력하기"를 누르면 이후 gesture를 계속 엄지 업(1)으로 보낸다
    thumbStreak = (b[4] == 1) ? thumbStreak + 1 : 0;
  }
};

class LogCb : public BLECharacteristicCallbacks {
  const char* name;
public:
  LogCb(const char* n) : name(n) {}
  void onWrite(BLECharacteristic* c) override {
    Serial.printf("%s %u bytes\n", name, (unsigned)c->getValue().length());
  }
};

uint32_t crc32(const uint8_t* data, size_t len) {
  uint32_t crc = 0xFFFFFFFF;
  for (size_t i = 0; i < len; i++) {
    crc ^= data[i];
    for (int k = 0; k < 8; k++) crc = (crc >> 1) ^ (0xEDB88320 & -(crc & 1));
  }
  return ~crc;
}

uint16_t rd16(const uint8_t* p) { return p[0] | (p[1] << 8); }
uint32_t rd32(const uint8_t* p) { return p[0] | (p[1] << 8) | (p[2] << 16) | ((uint32_t)p[3] << 24); }

// 패드가 보내는 출력 이미지 조각: START → DATA… → END. 앱의 ble/PhotoReceiver.kt와 같은 확인을 한다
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
        photoBad = photoTotal > PHOTO_MAX;
        Serial.printf("PHOTO START job=%u %ux%u %u bytes\n", photoJob, photoW, photoH, (unsigned)photoTotal);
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
        if (b[1] != photoJob || photoBad || photoReceived != photoTotal) photoResult = 2;  // LENGTH_ERROR
        else photoResult = (crc32(photoBuf, photoTotal) == photoCrc) ? 0 : 1;              // OK / CRC_ERROR
        break;
    }
  }
};

void sendCommand(const uint8_t* data, size_t len) {
  if (!connected) return;
  commandChar->setValue((uint8_t*)data, len);
  commandChar->notify();
}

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
     ->setCallbacks(new LogCb("CONFIG"));
  svc->start();

  BLEAdvertising* adv = BLEDevice::getAdvertising();
  adv->addServiceUUID(SERVICE_UUID);
  adv->setScanResponse(true);  // 이름은 스캔 응답으로 보내서 광고 31바이트에 UUID 자리를 남긴다
  BLEDevice::startAdvertising();
}

// ---------- 부저 (패시브, LOW 트리거) ----------

void beep(int freq, int ms) {
  ledcAttach(PIN_BUZZER, freq, 8);
  ledcWrite(PIN_BUZZER, 128);
  delay(ms);
  ledcDetach(PIN_BUZZER);
  pinMode(PIN_BUZZER, OUTPUT);
  digitalWrite(PIN_BUZZER, HIGH);  // 소리 끄기
}

// ---------- 초음파 ----------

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

// ---------- LED 링 ----------

void fillRing(uint8_t r, uint8_t g, uint8_t b) {
  ring.fill(ring.Color(r, g, b));
  ring.show();
}

void ledTest() {
  // 흰색은 전류가 커서 빼고 한 색씩
  const uint8_t colors[3][3] = {{255, 0, 0}, {0, 255, 0}, {0, 0, 255}};
  for (auto& c : colors) {
    for (int i = 0; i < LED_COUNT; i++) {
      ring.setPixelColor(i, ring.Color(c[0], c[1], c[2]));
      ring.show();
      delay(20);
    }
  }
  delay(300);
  fillRing(0, 0, 0);
}

// ---------- 프린터 ----------

void printText() {
  const uint8_t init[] = {0x1B, 0x40};  // ESC @ 초기화
  printer.write(init, sizeof(init));
  printer.println("POSE BOOTH 9");
  printer.println("printer test OK");
  printer.print("\n\n\n");
}

// 비트맵 rows줄의 머리. 뒤에 bytesPerRow * rows 바이트가 온다
// 한 줄 bytesPerRow 바이트, 왼쪽 점이 최상위 비트, 1 = 검은 점 (두 명령 모두 같은 순서)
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

// 384 x 64 체크무늬
void printPattern(int cmd) {
  const int bytesPerRow = 48;  // 384px / 8
  const int rows = 64;
  rasterHeader(cmd, bytesPerRow, rows);
  for (int y = 0; y < rows; y++) {
    for (int x = 0; x < bytesPerRow; x++) {
      printer.write(((x + y / 8) % 2) ? 0xFF : 0x00);
    }
  }
  printer.print("\n\n\n");
}

// 받은 사진을 인쇄하면서 PRINT_PROGRESS(5%마다)를 보내고, 끝나면 PRINT_DONE
// BAND_ROWS줄씩 나눠 RASTER_CMD로 보낸다
void printPhoto() {
  const int bytesPerRow = photoW / 8;
  const uint8_t init[] = {0x1B, 0x40};
  printer.write(init, sizeof(init));
  int lastPct = 0;
  for (int y = 0; y < photoH; y += BAND_ROWS) {
    int rows = min(BAND_ROWS, photoH - y);
    rasterHeader(RASTER_CMD, bytesPerRow, rows);
    for (int r = 0; r < rows; r++) {
      printer.write(photoBuf + (y + r) * bytesPerRow, bytesPerRow);
      int pct = (y + r + 1) * 100 / photoH;
      if (pct / 5 != lastPct / 5) {
        lastPct = pct;
        uint8_t m[] = {0x0B, photoJob, (uint8_t)pct};
        sendCommand(m, 3);
      }
    }
  }
  printer.print("\n\n\n");
  printer.flush();
  uint8_t m[] = {0x07, photoJob};
  sendCommand(m, 2);
  sendState(7);  // DONE
  doneAt = millis();
  Serial.println("PRINT_DONE");
}

// ---------- 한 판 진행 ----------

void sendState(uint8_t id) {
  uint8_t m[] = {0x01, id};
  sendCommand(m, 2);
}

void countdownAndCapture() {
  sendState(3);  // COUNTDOWN
  for (uint8_t n = 3; n >= 1; n--) {
    uint8_t m[] = {0x03, n};
    sendCommand(m, 2);
    beep(1500, 120);
    delay(880);
  }
  uint8_t m[] = {0x04};  // CAPTURE
  sendCommand(m, 1);
  beep(2500, 300);
}

// CUT n/ROUND_CUTS → MISSION 1(만세) → 2초 → 3·2·1 → CAPTURE 를 반복하고 REVIEW에서 엄지 업을 기다린다
// 판정 없이 시간으로만 넘어가는 시험용. 실제 펌웨어는 RESULT로 N/K를 본다
void runRound() {
  reviewing = false;
  for (uint8_t cut = 1; cut <= ROUND_CUTS; cut++) {
    uint8_t c[] = {0x0C, cut, ROUND_CUTS};
    sendCommand(c, 3);
    uint8_t m[] = {0x02, 0x01};
    sendCommand(m, 2);
    sendState(2);  // MISSION
    Serial.printf("> CUT %u/%u\n", cut, ROUND_CUTS);
    delay(2000);
    countdownAndCapture();
    delay(cut < ROUND_CUTS ? 1500 : 2000);  // 앱이 사진을 찍을 시간
  }
  thumbStreak = 0;
  reviewing = true;
  Serial.println("> REVIEW: 앱에서 4장 고르고 \"출력하기\"를 누르세요");
}

void startPrinting() {
  reviewing = false;
  sendState(6);  // PRINTING
  uint8_t m[] = {0x05, nextJobId};
  sendCommand(m, 2);
  Serial.printf("> 엄지 업 → SEND_PHOTO job=%u\n", nextJobId);
  nextJobId++;
}

// baud를 모를 때: 여러 속도로 한 줄씩 보낸다. 글자가 제대로 찍힌 줄의 값이 맞는 baud
void printBaudScan() {
  const long bauds[] = {9600, 19200, 38400, 57600, 115200};
  const uint8_t init[] = {0x1B, 0x40};
  for (long b : bauds) {
    Serial.printf("  %ld baud로 보내는 중\n", b);
    printer.updateBaudRate(b);
    delay(50);
    printer.write(init, sizeof(init));
    printer.printf("baud %ld\n\n", b);
    printer.flush();
    delay(1500);
  }
  printer.updateBaudRate(PRINTER_BAUD);
}

// ---------- 메뉴 ----------

void printMenu() {
  Serial.println();
  Serial.println("== 부품 시험 ==");
  Serial.println(" b  부저 삑");
  Serial.println(" d  거리 한 번 재기");
  Serial.println(" u  거리 연속 출력 켜기/끄기");
  Serial.println(" l  LED 링 빨강/초록/파랑");
  Serial.println(" o  LED 끄기");
  Serial.println(" p  프린터 글자 출력");
  Serial.println(" P  프린터 체크무늬 (GS v 0)");
  Serial.println(" Q  프린터 체크무늬 (DC2 *)");
  Serial.println(" B  프린터 baud 찾기");
  Serial.println("== 패드로 보내기 ==");
  Serial.println(" g  STATE GUIDE");
  Serial.println(" m  MISSION 1 (만세)");
  Serial.println(" 3  COUNTDOWN 3-2-1 (부저 포함)");
  Serial.println(" c  CAPTURE");
  Serial.println(" s  SEND_PHOTO (앱이 찍은 사진 받아서 인쇄)");
  Serial.println(" a  한 판 자동 진행 → 앱에서 \"출력하기\" 누르면 인쇄");
  Serial.println(" r  RESET");
  Serial.println(" h  이 메뉴");
}

void handleKey(char ch) {
  switch (ch) {
    case 'b': beep(2000, 150); Serial.println("> 부저"); break;
    case 'd': Serial.printf("> 거리 %d cm\n", readDistanceCm()); break;
    case 'u': distanceLog = !distanceLog; Serial.printf("> 거리 연속 출력 %s\n", distanceLog ? "켬" : "끔"); break;
    case 'l': Serial.println("> LED 시험"); ledTest(); break;
    case 'o': fillRing(0, 0, 0); Serial.println("> LED 끔"); break;
    case 'p': printText(); Serial.println("> 프린터 글자"); break;
    case 'P': printPattern(0); Serial.println("> 프린터 체크무늬 GS v 0"); break;
    case 'Q': printPattern(1); Serial.println("> 프린터 체크무늬 DC2 *"); break;
    case 'B': Serial.println("> 프린터 baud 찾기"); printBaudScan(); break;
    case 'g': { uint8_t m[] = {0x01, 0x01}; sendCommand(m, 2); Serial.println("> STATE GUIDE"); break; }
    case 'm': { uint8_t m[] = {0x02, 0x01}; sendCommand(m, 2); Serial.println("> MISSION 1"); break; }
    case '3':
      for (uint8_t n = 3; n >= 1; n--) {
        uint8_t m[] = {0x03, n};
        sendCommand(m, 2);
        Serial.printf("> COUNTDOWN %u\n", n);
        beep(1500, 120);
        delay(880);
      }
      break;
    case 'c': {
      uint8_t m[] = {0x04};
      sendCommand(m, 1);
      beep(2500, 300);
      thumbStreak = 0;
      reviewing = true;  // 한 장 모드: 찍은 뒤 엄지 업을 들면 출력
      Serial.println("> CAPTURE (엄지 업 들면 출력)");
      break;
    }
    case 'a': Serial.println("> 한 판 시작"); runRound(); break;
    case 's': {
      uint8_t m[] = {0x05, nextJobId};
      sendCommand(m, 2);
      Serial.printf("> SEND_PHOTO job=%u\n", nextJobId);
      nextJobId++;
      break;
    }
    case 'r': { uint8_t m[] = {0x09}; sendCommand(m, 1); reviewing = false; Serial.println("> RESET"); break; }
    case 'h': printMenu(); break;
  }
}

// ---------- setup / loop ----------

void setup() {
  Serial.begin(115200);

  pinMode(PIN_BUZZER, OUTPUT);
  digitalWrite(PIN_BUZZER, HIGH);  // 켜자마자 소리 나지 않게
  pinMode(PIN_US_TRIG, OUTPUT);
  pinMode(PIN_US_ECHO, INPUT);

  ring.begin();
  ring.setBrightness(LED_BRIGHTNESS);
  fillRing(0, 0, 0);

  printer.begin(PRINTER_BAUD, SERIAL_8N1, PIN_PRN_RX, PIN_PRN_TX);
  // IrReceiver.begin(PIN_IR, DISABLE_LED_FEEDBACK);  // IR 보류
  setupBle();

  Serial.println("광고 시작: POSEBOOTH-9");
  printMenu();
  beep(2000, 80);
}

void loop() {
  if (Serial.available()) handleKey(Serial.read());

  // IR 리모컨 (보류): 버튼 코드를 찍는다. 나중에 RESET 등에 연결할 때 이 값을 쓴다
  // if (IrReceiver.decode()) {
  //   auto& d = IrReceiver.decodedIRData;
  //   if (!(d.flags & IRDATA_FLAGS_IS_REPEAT) && d.protocol != UNKNOWN) {
  //     Serial.printf("IR %s address=0x%X command=0x%X\n",
  //                   getProtocolString(d.protocol), d.address, d.command);
  //     beep(3000, 40);
  //   }
  //   IrReceiver.resume();
  // }

  // REVIEW에서 엄지 업("출력하기")이 이어지면 출력 시작
  if (reviewing && thumbStreak >= THUMB_FRAMES) startPrinting();

  // 출력이 끝나고 5초 뒤 처음 화면으로
  if (doneAt && millis() - doneAt >= 5000) {
    doneAt = 0;
    sendState(0);  // IDLE
  }

  // 사진을 다 받았으면 결과를 먼저 답하고(앱은 12초 기다린다) 인쇄한다
  if (photoResult >= 0) {
    int code = photoResult;
    photoResult = -1;
    uint8_t m[] = {0x06, photoJob, (uint8_t)code};
    sendCommand(m, 3);
    Serial.printf("PHOTO_RESULT job=%u code=%d (0=OK 1=CRC오류 2=길이오류)\n", photoJob, code);
    if (code == 0) printPhoto();
  }

  // 0.2초마다 거리를 재서 패드로 보낸다: DISTANCE [0x08, cm 하위, cm 상위]
  if (millis() - lastDistanceAt >= 200) {
    lastDistanceAt = millis();
    int cm = readDistanceCm();
    if (distanceLog) Serial.printf("거리 %d cm\n", cm);
    if (cm >= 0) {
      uint8_t m[] = {0x08, (uint8_t)(cm & 0xFF), (uint8_t)(cm >> 8)};
      sendCommand(m, 3);
    }
  }

  // 패드의 판정 결과에 LED를 맞춘다: 성공 초록, 아니면 어둡게
  static int shownMatch = -1;
  int match = lastMatch;
  if (match != shownMatch) {
    shownMatch = match;
    if (match == 1) fillRing(0, 255, 0);
    else if (match == 0) fillRing(0, 0, 40);
    else fillRing(0, 0, 0);
  }
}
```

## 시험 순서

시리얼 모니터 입력창에 글자를 보내면서 하나씩 확인합니다.

### 1. 부품만 (패드 없이)

| 글자 | 시험 | 되면 |
|---|---|---|
| `b` | 부저 | "삑" 소리가 나고 바로 멈춤 |
| `d` | 초음파 한 번 | `> 거리 52 cm`처럼 찍힘. 손을 가까이 대면 값이 줄어듦 |
| `u` | 초음파 연속 | 0.2초마다 거리가 찍힘. 다시 `u`로 끔 |
| `l` | LED 링 | 빨강 → 초록 → 파랑 순서로 한 칸씩 켜지고 꺼짐 |
| `p` | 프린터 글자 | `POSE BOOTH 9 / printer test OK`가 출력됨 |
| `P` | 프린터 비트맵 (GS v 0) | 체크무늬 띠가 출력됨. 앱의 사진 출력도 이 명령(`RASTER_CMD 0`)을 씁니다 |
| `Q` | 프린터 비트맵 (DC2 *) | `P`가 글자로 나올 때 시험. 이게 되면 `RASTER_CMD`를 1로 |
| `B` | 프린터 baud 찾기 | `p`가 안 될 때. 9600~115200으로 한 줄씩 보내므로, `baud 19200`처럼 제대로 찍힌 값을 `PRINTER_BAUD`에 넣습니다 |

거리(`d`, `u`) 결과는 시리얼 모니터 출력 창(입력창 아래)에 찍힙니다. `-1`은 못 쟀다는 뜻입니다.
| (리모컨, 보류) | IR 수신 | 주석을 풀면: 버튼을 누를 때 `IR NEC address=0x0 command=0x45`처럼 찍히고 짧게 "삑" |

### 2. 패드와 함께

패드(또는 Mac) 앱에서 Mock 모드를 끄고 `BLE · 연결됨`이 된 뒤에 합니다.

| 확인 | 되면 |
|---|---|
| 거리 | 앱 디버그 창의 `distance`가 손을 움직이는 대로 바뀜 (0.2초마다 자동 전송) |
| `g`, `m` | 앱 화면이 자리 잡기, 만세 미션으로 바뀜 |
| `m` 보낸 뒤 카메라 앞에서 만세 | LED 링이 **초록**으로 바뀜. 팔을 내리면 어두운 파랑 |
| `3` | 앱에 3-2-1이 뜨고 숫자마다 부저가 울림 |
| `c` | 앱이 촬영하고 부저가 길게 울림 |
| `r` | 앱이 처음 화면으로 |

### 3. 앱에서 "출력하기" 누르면 인쇄

`p`가 먼저 돼야 합니다. 앱은 촬영만으로는 사진을 보내지 않습니다. "출력하기"를 누르면 앱이 RESULT의 gesture를 엄지 업(1)으로 보내고, ESP32가 이걸 보고 `SEND_PHOTO`를 보내야 사진이 옵니다. 이 스케치는 엄지 업이 연속 8프레임(약 0.8초) 들어오면 보냅니다.

1. `r`로 처음 화면에 둡니다.
2. 카메라 앞에 서서 `a`를 보냅니다. 판정 없이 시간으로만 **4컷**을 찍습니다(컷마다 만세 미션 2초 → 3·2·1 → 찰칵). 약 25초 걸리고, 그동안 시리얼 입력은 받지 않습니다.
3. 앱이 고르기 화면으로 바뀌면 사진 4장을 모두 누르고 **"출력하기"**를 누릅니다.
4. 앱이 출력 화면으로 바뀌고 시리얼에 아래처럼 찍히면서 프린터에서 네컷 스트립이 나오면 성공입니다.
   ```
   > REVIEW: 앱에서 4장 고르고 "출력하기"를 누르세요
   > 엄지 업 → SEND_PHOTO job=1
   PHOTO START job=1 384x1216 58368 bytes
   PHOTO_RESULT job=1 code=0 (0=OK 1=CRC오류 2=길이오류)
   PRINT_DONE
   ```
5. 출력이 끝나면 앱이 완료 화면을 보여 주고 5초 뒤 처음 화면으로 돌아갑니다.

9600 baud에서는 네컷 스트립(58,368바이트)을 프린터로 넘기는 데 **약 1분** 걸립니다. 실제 부스는 8컷이고, 코드의 `ROUND_CUTS`를 8로 바꾸면 똑같이 돕니다.

다른 방법도 있습니다.
- **한 장 모드**: `c`로 한 장 찍은 뒤 카메라에 실제로 엄지 업을 들면 출력됩니다(384×480, 약 25초).
- **바로 보내기**: `s`를 보내면 엄지 업 없이 지금 앱에 있는 사진을 받아 인쇄합니다.

앱에 "사진을 보내지 못했어요"가 뜨면 시리얼의 `code` 값을 알려 주세요.

## 안 될 때

| 증상 | 확인할 것 |
|---|---|
| 켜자마자 부저가 계속 울림 | 부저 I/O가 IO25에 꽂혔는지. 업로드 전에는 핀이 떠 있어서 잠깐 울릴 수 있습니다 |
| 거리가 항상 `-1` | Trig/Echo가 바뀌어 꽂히지 않았는지, 센서가 HC-SR04P(3.3V용)인지 |
| LED가 안 켜지거나 엉뚱한 색 | 링의 **IN(D)** 쪽에 꽂았는지(OUT 아님), 5V와 GND가 들어가는지 |
| LED가 깜빡이거나 끝쪽이 이상함 | 데이터 3.3V로 5V 링을 구동하면 가끔 생깁니다. 밝기를 낮추고 GND가 공통인지 확인 |
| 프린터가 반응 없음 | 9V가 들어가는지(전원 LED). 프린터 FEED 버튼을 누른 채 전원을 켜면 셀프 테스트 종이가 나오는데, 거기 적힌 baud 값으로 코드의 `PRINTER_BAUD`를 바꾸세요(보통 9600, 가끔 19200) |
| 프린터에서 깨진 글자가 나옴 | baud가 안 맞는 것입니다. 위와 같이 확인 |
| 체크무늬나 사진 대신 중국어·특수기호 글자가 나옴 | 프린터가 그 비트맵 명령을 몰라서 이미지 바이트를 글자로 찍는 것입니다. `P`(GS v 0)와 `Q`(DC2 *) 중 체크무늬가 제대로 나오는 쪽을 코드의 `RASTER_CMD`에 넣으세요(GS v 0 = 0, DC2 * = 1). 둘 다 안 되면 프린터 모델명을 알려 주세요 |
| IR이 안 찍힘 (주석 푼 뒤) | 수신기 핀 순서(둥근 면 기준 OUT · GND · VCC), 리모컨 배터리, 형광등 바로 밑은 피하기 |
| 업로드가 안 됨 | 보드의 BOOT 버튼을 누른 채 업로드 시작, `Connecting...`이 뜨면 뗍니다 |

## 다음 단계

부품이 모두 되면 전체 진행 펌웨어 [`firmware-main.md`](firmware-main.md)를 올립니다. 아래는 그 펌웨어에 들어간 것들입니다.

- 진행 상태 머신과 미션 고르기: [`firmware-missions.md`](firmware-missions.md), [`firmware-8cuts.md`](firmware-8cuts.md)
- CONFIG를 받고 CONFIG_ACK로 답하기 (앱 설정의 "확인 전"이 "확인됨"으로 바뀜)
- PHOTO 수신과 인쇄는 이 스케치의 `PhotoCb`, `printPhoto()`를 그대로 옮겨 쓰면 됩니다. 인쇄 진행률 규약은 [`firmware-print-progress.md`](firmware-print-progress.md)
- 리모컨 버튼을 RESET 등에 연결

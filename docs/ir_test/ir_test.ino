// IR 리모컨 단독 시험 · ESP32-DevKitC
// 배선: IR 수신기 1838 OUT → IO34, GND → GND, VCC → 3.3V (둥근 면 기준 왼쪽부터 OUT · GND · VCC)
// 라이브러리: IRremote (Armin Joachimsmeyer). 시리얼 모니터를 115200으로 열고 리모컨을 누른다

#include <IRremote.hpp>

#define PIN_IR 34  // IR 수신 S (입력 전용 핀)

// posebooth_main.ino와 같은 값. 다르게 찍히면 본 펌웨어의 IR_BTN_*와 IR_DIGITS를 찍힌 값으로 바꾼다
#define IR_BTN_RESET  0x45  // CH-  처음으로
#define IR_BTN_PREV   0x44  // |<<  이전
#define IR_BTN_NEXT   0x40  // >>|  다음 (미션 중에는 미션 건너뛰고 바로 3·2·1)
#define IR_BTN_OK     0x43  // ▶||  확인 (대기 화면에서는 프레임 고르기로)
#define IR_BTN_BACK   0x07  // −    뒤로
const uint8_t IR_DIGITS[10] = {0x16, 0x0C, 0x18, 0x5E, 0x08, 0x1C, 0x5A, 0x42, 0x52, 0x4A};
const char* DIGIT_NAMES[10] = {"숫자 0", "숫자 1", "숫자 2", "숫자 3", "숫자 4", "숫자 5", "숫자 6", "숫자 7", "숫자 8", "숫자 9"};

const char* buttonName(uint16_t command) {
  if (command == IR_BTN_RESET) return "RESET (처음으로)";
  if (command == IR_BTN_PREV) return "이전";
  if (command == IR_BTN_NEXT) return "다음";
  if (command == IR_BTN_OK) return "확인";
  if (command == IR_BTN_BACK) return "뒤로";
  for (int n = 0; n < 10; n++) if (command == IR_DIGITS[n]) return DIGIT_NAMES[n];
  return "지정 안 된 버튼";
}

void setup() {
  Serial.begin(115200);
  delay(300);
  IrReceiver.begin(PIN_IR, DISABLE_LED_FEEDBACK);
  Serial.println();
  Serial.println("==== IR 리모컨 단독 시험 ====");
  Serial.println(" 리모컨 버튼을 누르면 코드가 찍힌다");
  Serial.println(" 아무것도 안 찍히면 수신기 핀 순서, VCC 3.3V, 리모컨 배터리를 본다");
}

void loop() {
  if (!IrReceiver.decode()) return;
  IRData d = IrReceiver.decodedIRData;  // resume 뒤에는 덮어써지므로 복사해 둔다
  IrReceiver.resume();
  if (d.flags & IRDATA_FLAGS_IS_REPEAT) return;  // 누르고 있는 반복 신호는 무시
  if (d.protocol == UNKNOWN) {
    Serial.println("IR 신호는 들어왔지만 해석 못 함 (잡음이거나 리모컨이 너무 멀다)");
    return;
  }
  Serial.printf("IR %s address=0x%X command=0x%X → %s\n",
                getProtocolString(d.protocol), d.address, d.command, buttonName(d.command));
}

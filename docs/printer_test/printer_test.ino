// 감열 프린터(QR701 계열, TTL) 단독 시험 · ESP32-DevKitC
// 배선: 프린터 RX ← IO17, 프린터 GND ↔ ESP32 GND, 프린터 전원 9V는 따로 (wiring.svg)
// 시리얼 모니터를 115200으로 열고 글자 하나를 보낸다. ? 를 보내면 메뉴가 나온다

#define PIN_PRN_TX      17      // ESP32 TX → 프린터 RX
#define PIN_PRN_RX      16      // ESP32 RX ← 프린터 TX (선택, 안 이어도 인쇄는 된다)
#define PRINTER_BAUD    115200  // 프린터 자체 시험 페이지에 적힌 값
#define PRINT_HEAT_TIME 80      // 가열 시간(10µs 단위). 작을수록 옅게

HardwareSerial& printer = Serial2;

uint32_t prnBaud = PRINTER_BAUD;
int prnTx = PIN_PRN_TX;
int prnRx = PIN_PRN_RX;

// 프린터 UART를 지금 prnBaud, prnTx, prnRx로 다시 연다
void openPrinter() {
  printer.end();
  pinMode(PIN_PRN_TX, INPUT);
  pinMode(PIN_PRN_RX, INPUT);
  printer.begin(prnBaud, SERIAL_8N1, prnRx, prnTx);
  delay(50);
}

// ESC @ 초기화 뒤 ESC 7(가열 점 수, 가열 시간, 가열 간격)
void initPrinter() {
  const uint8_t init[] = {0x1B, 0x40, 0x1B, 0x37, 11, PRINT_HEAT_TIME, 40};
  printer.write(init, sizeof(init));
  delay(50);
}

void printSettings() {
  Serial.printf("  설정: ESP32 TX=IO%d → 프린터 RX, ESP32 RX=IO%d ← 프린터 TX(선택), %lu baud\n",
                prnTx, prnRx, prnBaud);
}

// 명령 없이 줄바꿈만 보낸다. 데이터가 프린터까지 가기만 하면 종이가 움직인다
void feedTest() {
  printSettings();
  for (int i = 0; i < 5; i++) printer.write('\n');
  printer.flush();
  Serial.println("  줄바꿈 5개 보냄. 종이가 조금 나오면 선과 baud는 맞다");
}

void textTest() {
  printSettings();
  initPrinter();
  printer.println("PRINTER TEST OK");
  printer.printf("TX=IO%d %lu baud\n", prnTx, prnBaud);
  printer.println("0123456789 ABCDEFGHIJ");
  printer.print("\n\n\n");
  printer.flush();
  Serial.println("  보내기 끝. 종이에 PRINTER TEST OK가 찍히면 정상");
  Serial.println("  종이가 안 나옴 → b(baud 찾기), x(선 방향 바꾸기) / 깨진 글자 → b");
}

// 384x96 체크무늬를 GS v 0으로 보낸다. 글자는 되는데 이게 흐리거나 멈추면 9V 전원이 약한 것
void patternTest() {
  const uint16_t widthBytes = 48, rows = 96;
  printSettings();
  initPrinter();
  const uint8_t head[] = {0x1D, 0x76, 0x30, 0x00,
                          (uint8_t)(widthBytes & 0xFF), (uint8_t)(widthBytes >> 8),
                          (uint8_t)(rows & 0xFF), (uint8_t)(rows >> 8)};
  printer.write(head, sizeof(head));
  uint8_t line[widthBytes];
  for (uint16_t y = 0; y < rows; y++) {
    for (uint16_t x = 0; x < widthBytes; x++) line[x] = ((x / 2 + y / 16) & 1) ? 0xFF : 0x00;
    printer.write(line, widthBytes);
    printer.flush();
    delay(5);  // 프린터 버퍼가 넘치지 않게 줄마다 쉰다
  }
  printer.print("\n\n\n");
  printer.flush();
  Serial.println("  체크무늬 보냄. 중국어·특수기호가 찍히면 이 프린터는 GS v 0을 모르는 것");
}

// baud를 바꿔 가며 한 줄씩 찍는다. 종이에 바르게 찍힌 줄의 숫자가 맞는 baud
void scanBaud() {
  static const uint32_t BAUDS[] = {9600, 19200, 38400, 57600, 115200};
  uint32_t keep = prnBaud;
  for (uint32_t b : BAUDS) {
    prnBaud = b;
    openPrinter();
    Serial.printf("  %lu baud로 보냄\n", b);
    initPrinter();
    printer.printf("BAUD %lu OK\n\n", b);
    printer.flush();
    delay(1500);
  }
  prnBaud = keep;
  openPrinter();
  Serial.printf("  %lu baud로 되돌림. 바르게 찍힌 숫자를 1~5로 고른 뒤 t로 다시 시험\n", keep);
}

void setBaud(uint32_t b) {
  prnBaud = b;
  openPrinter();
  Serial.printf("  baud를 %lu로 바꿈\n", prnBaud);
}

// 프린터 RX/TX 선을 거꾸로 꽂았을 때: ESP32 쪽 TX/RX 핀을 서로 바꾼다
void swapPins() {
  int t = prnTx;
  prnTx = prnRx;
  prnRx = t;
  openPrinter();
  printSettings();
  Serial.println("  핀을 바꿈. t로 다시 시험. 이 상태에서 되면 프린터 RX/TX 선이 거꾸로 꽂힌 것");
}

// DLE EOT 1~4로 상태를 묻는다. 프린터 TX가 ESP32 RX에 이어져 있어야 답이 온다
void queryStatus() {
  printSettings();
  while (printer.available()) printer.read();
  for (uint8_t n = 1; n <= 4; n++) {
    const uint8_t cmd[] = {0x10, 0x04, n};
    printer.write(cmd, sizeof(cmd));
    printer.flush();
    uint32_t start = millis();
    while (!printer.available() && millis() - start < 300) delay(5);
    if (printer.available()) Serial.printf("  DLE EOT %u → 0x%02X\n", n, printer.read());
    else Serial.printf("  DLE EOT %u → 답 없음\n", n);
  }
  Serial.println("  모두 답 없음이면 프린터 TX 선이 없거나 baud가 다른 것 (TX 선을 안 쓰면 정상)");
}

void printMenu() {
  Serial.println();
  Serial.println("==== 감열 프린터 단독 시험 ====");
  printSettings();
  Serial.println(" f  종이 올리기 (줄바꿈만 보냄, 가장 단순한 시험)");
  Serial.println(" t  글자 시험 (PRINTER TEST OK)");
  Serial.println(" p  체크무늬 비트맵 (GS v 0)");
  Serial.println(" b  baud 찾기 (9600~115200을 돌아가며 한 줄씩)");
  Serial.println(" 1~5  baud 고르기: 1=9600 2=19200 3=38400 4=57600 5=115200");
  Serial.println(" x  TX/RX 핀 서로 바꾸기 (선을 거꾸로 꽂았는지 확인)");
  Serial.println(" q  프린터 상태 묻기 (프린터 TX 선이 있을 때만)");
  Serial.println(" ?  이 메뉴");
}

void handleKey(char ch) {
  switch (ch) {
    case 'f': Serial.println("> 종이 올리기"); feedTest(); break;
    case 't': Serial.println("> 글자 시험"); textTest(); break;
    case 'p': Serial.println("> 체크무늬"); patternTest(); break;
    case 'b': Serial.println("> baud 찾기"); scanBaud(); break;
    case '1': setBaud(9600); break;
    case '2': setBaud(19200); break;
    case '3': setBaud(38400); break;
    case '4': setBaud(57600); break;
    case '5': setBaud(115200); break;
    case 'x': Serial.println("> TX/RX 핀 바꾸기"); swapPins(); break;
    case 'q': Serial.println("> 상태 묻기"); queryStatus(); break;
    case '?': printMenu(); break;
    default: break;  // 줄바꿈 등은 무시
  }
}

void setup() {
  Serial.begin(115200);
  delay(300);
  openPrinter();
  printMenu();
}

void loop() {
  while (Serial.available()) handleKey((char)Serial.read());
}

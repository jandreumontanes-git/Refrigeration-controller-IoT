#include <Arduino.h>
#include <Wire.h>
#include <Adafruit_GFX.h>
#include <Adafruit_SSD1306.h>
#include <DallasTemperature.h>
#include <OneWire.h>
#include <WiFi.h>
#include <PubSubClient.h>
#include <Preferences.h>

// LIBRERÍAS BLE (Nativas para ESP32-S3)
#include <BLEDevice.h>
#include <BLEServer.h>
#include <BLEUtils.h>
#include <BLE2902.h>

// Credenciales WiFi y MQTT
const char* ssid = "iPhone de Jorge";
const char* password = "Jorgepiru7"; 
const char* mqtt_server = "172.20.10.2";  // IP FIJA

// Definición de Pines
#define PWM_PIN 3       // Azul
#define TACH_PIN 2      // Amarillo
#define DS18B20_PIN 4
#define SDA_PIN 42      // Pines OLED
#define SCL_PIN 41

// Configuración BLE (Nordic UART Service)
#define SERVICE_UUID           "6E400001-B5A3-F393-E0A9-E50E24DCCA9E" 
#define CHARACTERISTIC_UUID_RX "6E400002-B5A3-F393-E0A9-E50E24DCCA9E" // Móvil escribe aquí
#define CHARACTERISTIC_UUID_TX "6E400003-B5A3-F393-E0A9-E50E24DCCA9E" // ESP32 notifica aquí

BLEServer* pServer = NULL;
BLECharacteristic* pTxCharacteristic = NULL;
bool deviceConnected = false;
bool oldDeviceConnected = false;

// Hardware Setup
#define SCREEN_WIDTH 128
#define SCREEN_HEIGHT 64
Adafruit_SSD1306 display(SCREEN_WIDTH, SCREEN_HEIGHT, &Wire, -1);
OneWire oneWire(DS18B20_PIN);
DallasTemperature sensors(&oneWire);
WiFiClient espClient;
PubSubClient client(espClient);
Preferences preferences;

// Variables Globales y Sincronización
portMUX_TYPE mux = portMUX_INITIALIZER_UNLOCKED; 

enum ModoOperacion {
  MODO_AUTO,
  MODO_MANUAL,
  MODO_OFF
};

volatile ModoOperacion estadoActual = MODO_AUTO; // Por defecto AUTO
volatile int velocidadManual = 0; // Valor recibido del Slider

volatile float currentTemp = 0.0;
volatile int currentFanPercent = 0;
volatile int currentRPM = 0;

// Configuración default de la Curva (6 Puntos)
const int tempPoints[6] = {0, 20, 40, 60, 80, 100};
int fanCurve[6] = {0, 0, 0, 30, 80, 100}; 

const float TEMP_UMBRAL = 75.0; // Temperatura de alerta

// Variables Tachometer
volatile unsigned long tachCount = 0;
unsigned long lastTachTime = 0;

// ISR para contar revoluciones
void IRAM_ATTR tachISR() {
  static unsigned long lastTachMicros = 0;
  unsigned long now = micros();
  if (now - lastTachMicros > 100) { 
    portENTER_CRITICAL_ISR(&mux);
    tachCount++;
    portEXIT_CRITICAL_ISR(&mux);
    lastTachMicros = now;
  }
}

// Inicialización NVS y carga/guardado curva
void initNVS() {
  preferences.begin("fan_config", false);
  if (!preferences.isKey("p0")) { 
    Serial.println("NVS vacia, guardando defaults...");
    for (int i = 0; i < 6; i++) {
      char key[4]; sprintf(key, "p%d", i);
      preferences.putInt(key, fanCurve[i]);
    }
  } else {
    Serial.println("Cargando curva NVS...");
    for (int i = 0; i < 6; i++) {
      char key[4]; sprintf(key, "p%d", i);
      fanCurve[i] = preferences.getInt(key, 0);
    }
  }
}

// Cálculo del PWM basado en la curva
int calculatePWM(float temp) {
  if (temp <= tempPoints[0]) return fanCurve[0];
  if (temp >= tempPoints[5]) return fanCurve[5];
  for (int i = 0; i < 5; i++) {
    if (temp >= tempPoints[i] && temp < tempPoints[i+1]) {
      return map((long)(temp * 100), tempPoints[i] * 100, tempPoints[i+1] * 100, fanCurve[i], fanCurve[i+1]);
    }
  }
  return 0;
}

// Configuración WiFi
void setupWifiMqtt() {
  // 1. Gestión del WiFi
  if (WiFi.status() != WL_CONNECTED) {
    Serial.print("Conectando a WiFi: ");
    Serial.println(ssid);
    
    WiFi.mode(WIFI_STA); // Asegurar modo estación
    WiFi.begin(ssid, password);

    // Bucle de espera bloqueante (dentro de la tarea) para dar tiempo a conectar
    // Esperamos hasta 5 segundos (10 intentos de 500ms)
    int intentos = 0;
    while (WiFi.status() != WL_CONNECTED && intentos < 10) {
      delay(500);
      Serial.print(".");
      intentos++;
    }
    Serial.println(""); // Salto de línea

    if (WiFi.status() == WL_CONNECTED) {
       Serial.println("WiFi Conectado!");
       Serial.print("IP: ");
       Serial.println(WiFi.localIP());
    } else {
       Serial.println("Fallo al conectar WiFi. Reintentando en siguiente ciclo...");
       return; // Si falla WiFi, no intentamos MQTT aún
    }
  }

  // 2. Gestión del MQTT (Solo si hay WiFi)
  if (WiFi.status() == WL_CONNECTED && !client.connected()) {
    Serial.println("Conectando a MQTT...");
    client.setServer(mqtt_server, 1883);
    // Intentamos conectar con un ID único
    if (client.connect("ESP32FanController_ID_Unico")) {
      Serial.println("MQTT Conectado");
    } else {
      Serial.print("Fallo MQTT, rc=");
      Serial.println(client.state());
    }
  }
}

// CALLBACKS BLE 
class MyServerCallbacks: public BLEServerCallbacks {
    void onConnect(BLEServer* pServer) {
      deviceConnected = true;
      Serial.println("BLE Conectado");
    };
    void onDisconnect(BLEServer* pServer) {
      deviceConnected = false;
      Serial.println("BLE Desconectado");
    }
};

// Lógica de recepción de datos (Móvil -> ESP32)
class MyCallbacks: public BLECharacteristicCallbacks {
    void onWrite(BLECharacteristic *pCharacteristic) {
      String rxValue = pCharacteristic->getValue().c_str(); 
      
      if (rxValue.length() > 0) {
        rxValue.trim();
        Serial.print("BLE Recibido: ");
        Serial.println(rxValue);

        // 1. COMANDOS DE MODO
        if (rxValue == "MOD:AUTO") {
            estadoActual = MODO_AUTO;
            Serial.println("Modo cambiado a: AUTO");
        } 
        else if (rxValue == "MOD:OFF") {
            estadoActual = MODO_OFF;
            Serial.println("Modo cambiado a: OFF");
        } 
        else if (rxValue.startsWith("MOD:MAN:")) {
            estadoActual = MODO_MANUAL;
            // Extraer valor despues de "MOD:MAN:" (8 caracteres)
            int val = rxValue.substring(8).toInt();
            if (val < 0) val = 0; 
            if (val > 100) val = 100;
            velocidadManual = val;
            Serial.printf("Modo Manual: %d%%\n", val);
        }

        // 2. COMANDO GET (Sincronización Curva)
        else if (rxValue == "GET") {
           String msg = "SY:";
           for (int i = 0; i < 6; i++) {
             msg += String(fanCurve[i]);
             if (i < 6) msg += ",";
           }
           pTxCharacteristic->setValue((uint8_t*)msg.c_str(), msg.length());
           pTxCharacteristic->notify();
        }
        
        // 3. COMANDO SET (Edición Curva)
        else if (rxValue.startsWith("SET:P")) {
            int firstColon = rxValue.indexOf(':');
            int secondColon = rxValue.indexOf(':', firstColon + 1);
            if (firstColon > 0 && secondColon > 0) {
                int pIndex = rxValue.substring(firstColon + 2, secondColon).toInt();
                int pValue = rxValue.substring(secondColon + 1).toInt();
                if (pIndex >= 0 && pIndex < 7 && pValue >= 0 && pValue <= 100) {
                    fanCurve[pIndex] = pValue;
                    char key[4]; sprintf(key, "p%d", pIndex);
                    preferences.putInt(key, pValue);
                }
            }
        }
      }
    }
};

// TAREAS FREERTOS

// Tarea Control Ventilador (High Priority)
void TaskControl(void *pvParameters) {
  const int PWM_CHANNEL = 0;
  ledcSetup(PWM_CHANNEL, 25000, 8);
  ledcAttachPin(PWM_PIN, PWM_CHANNEL);
  
  for (;;) {
    sensors.requestTemperatures();
    float t = sensors.getTempCByIndex(0);
    
    // Filtro básico para errores de lectura (-127)
    if (t > -50 && t < 150) { 
      currentTemp = t;
    }

    // MÁQUINA DE ESTADOS/MODOS PARA EL VENTILADOR
    int targetSpeed = 0;

    switch (estadoActual) {
      case MODO_AUTO:
        targetSpeed = calculatePWM(currentTemp);
        break;
      
      case MODO_MANUAL:
        targetSpeed = velocidadManual;
        break;
        
      case MODO_OFF:
        targetSpeed = 0;
        break;
    }

    // Aplicar al PWM (Global para visualización)
    currentFanPercent = targetSpeed;

    // Convertir porcentaje (0-100) a Ciclo de trabajo (0-255)
    int duty = map(currentFanPercent, 0, 100, 0, 255);
    ledcWrite(PWM_CHANNEL, duty);

    // Cálculo RPM
    unsigned long now = millis();
    if (now - lastTachTime >= 1000) {
      portENTER_CRITICAL(&mux);
      unsigned long count = tachCount;
      tachCount = 0;
      portEXIT_CRITICAL(&mux);
      
      // Fórmula estándar ventilador PC (2 pulsos/rev) en ventana de 1 seg
      currentRPM = count * 30; 
      lastTachTime = now;
    }
    vTaskDelay(pdMS_TO_TICKS(50));
  }
}

// Tarea Comunicación MQTT y BLE (Medium Priority)
void TaskComms(void *pvParameters) {
  for (;;) {
    setupWifiMqtt();
    if (client.connected()) {
      client.loop();
      char msg[10];
      dtostrf(currentTemp, 4, 1, msg);
      client.publish("sensor/temperaturaP", msg);
      sprintf(msg, "%d", currentRPM);
      client.publish("sensor/rpm", msg);
      
      if (currentTemp > 75.0) client.publish("sensor/umbral", "1");
      else client.publish("sensor/umbral", "0");
    }

    // Gestión reconexión BLE (estabilidad)
    if (!deviceConnected && oldDeviceConnected) {
        delay(500);
        pServer->startAdvertising(); 
        Serial.println("Reiniciando BLE...");
        oldDeviceConnected = deviceConnected;
    }
    if (deviceConnected && !oldDeviceConnected) {
        oldDeviceConnected = deviceConnected;
    }

    vTaskDelay(pdMS_TO_TICKS(500));
  }
}

// Tarea Actualización Pantalla OLED (Low Priority)
void TaskDisplay(void *pvParameters) {
  display.setTextColor(WHITE);
  for (;;) {
    display.clearDisplay();
    
    // CABECERA
    display.fillRect(0, 0, 128, 14, WHITE); // Fondo blanco
    display.setTextColor(BLACK);            // Texto negro
    display.setTextSize(1);
    display.setCursor(2, 3);
    
    display.print("TempOS :");
    // 1. Estado WiFi
    if(WiFi.status() == WL_CONNECTED) display.print("Wifi:OK ");
    else display.print("W:-- ");

    // 2. Estado Bluetooth
    if(deviceConnected) display.print("BT:OK");
    else display.print("BT:--");

    // CUERPO
    display.setTextColor(WHITE); // Volvemos a blanco
    
    // Temperatura y RPM
    display.setTextSize(2);
    display.setCursor(10, 25); 
    display.print(currentTemp, 1); display.print(" C");
    
    display.setTextSize(1);
    display.setCursor(90, 25); display.print(currentRPM);
    display.setCursor(90, 35); display.print("RPM");

    if (currentTemp > TEMP_UMBRAL) {
        // Círculo Relleno : ALERTA (como si fuera un LED encendido)
        display.fillCircle(118, 20, 5, WHITE); 
        
        display.setTextColor(BLACK); 
        display.setCursor(116, 17);
        display.setTextSize(1);
        display.print("!");
        display.setTextColor(WHITE); // Devolver color a blanco para el resto
    } else {
        // NORMAL: Círculo Vacío (solo borde)
        display.drawCircle(118, 20, 5, WHITE);
    }

    // Barra de Ventilación
    display.drawRect(10, 50, 108, 10, WHITE);
    // Relleno proporcional
    display.fillRect(12, 52, map(currentFanPercent, 0, 100, 0, 104), 6, WHITE);
    display.setCursor(55, 62);
    display.display();
    vTaskDelay(pdMS_TO_TICKS(1000));
  }
}

void setup() {
  Serial.begin(115200);
  Serial.println("Iniciando...");

  // 1. Inicializar OLED I2C con los pines CORRECTOS antes que nada
  Wire.begin(SDA_PIN, SCL_PIN); 

  // 2. Inicializar Pantalla
  if(!display.begin(SSD1306_SWITCHCAPVCC, 0x3C)) {
    // ANIMACIÓN DE INICIO
    display.clearDisplay();
    display.setTextSize(2);
    display.setTextColor(WHITE);
    display.setCursor(10, 20);
    display.println("CARGANDO");
    display.setTextSize(1);
    display.setCursor(10, 40);
    display.println("TempOS...");
    display.display();
    delay(2000); // Pausa para ver que es el código nuevo
  
  }

  // 3. Hardware restante
  pinMode(TACH_PIN, INPUT_PULLUP);
  attachInterrupt(digitalPinToInterrupt(TACH_PIN), tachISR, RISING);
  sensors.begin();
  initNVS();

  // INICIO BLE
  BLEDevice::init("ESP32_Fan_Control");
  pServer = BLEDevice::createServer();
  pServer->setCallbacks(new MyServerCallbacks());

  BLEService *pService = pServer->createService(SERVICE_UUID);

  pTxCharacteristic = pService->createCharacteristic(
                      CHARACTERISTIC_UUID_TX,
                      BLECharacteristic::PROPERTY_NOTIFY);
  pTxCharacteristic->addDescriptor(new BLE2902());

  BLECharacteristic *pRxCharacteristic = pService->createCharacteristic(
                       CHARACTERISTIC_UUID_RX,
                       BLECharacteristic::PROPERTY_WRITE);
  pRxCharacteristic->setCallbacks(new MyCallbacks());

  pService->start();
  pServer->getAdvertising()->start();
  Serial.println("BLE Listo, esperando cliente...");

  // 4. Crear Tareas
  xTaskCreate(TaskControl, "Control", 4096, NULL, 3, NULL); 
  xTaskCreate(TaskComms,   "Mqtt",    4096, NULL, 2, NULL);
  xTaskCreate(TaskDisplay, "Display", 4096, NULL, 1, NULL); 
}

void loop() {
  vTaskDelete(NULL);
}
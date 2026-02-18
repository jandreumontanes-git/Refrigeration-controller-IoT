# Refrigeration Controller IoT

A smart temperature control and monitoring system for refrigeration applications. This IoT solution enables automatic fan speed control based on temperature readings, with remote monitoring via mobile app and web dashboard.

![Project Status](https://img.shields.io/badge/status-active-success)
![Platform](https://img.shields.io/badge/platform-ESP32--S3-blue)
![Platform](https://img.shields.io/badge/platform-Android-green)
![License](https://img.shields.io/badge/license-MIT-blue)

## 🌟 Features

- **Intelligent Temperature Control**: Automatic fan speed adjustment based on configurable temperature curves
- **Dual Communication**: BLE for mobile control + MQTT for web dashboard integration
- **Real-time Monitoring**: Live temperature and RPM data visualization
- **Multiple Operation Modes**: AUTO, MANUAL, and OFF modes for flexible control
- **Cross-platform Interface**: Android mobile app + Node-RED web dashboard
- **Persistent Configuration**: Fan curve settings saved across power cycles
- **Temperature Alerts**: Visual warnings when threshold is exceeded
- **OLED Display**: On-device status monitoring

## 📋 Table of Contents

- [System Architecture](#system-architecture)
- [Hardware Requirements](#hardware-requirements)
- [Software Components](#software-components)
- [Installation](#installation)
- [Usage](#usage)
- [Configuration](#configuration)
- [Communication Protocols](#communication-protocols)
- [Project Structure](#project-structure)

## 🏗️ System Architecture

```
┌─────────────────┐         BLE          ┌──────────┐
│  Android App    │◄─────────────────────►│  ESP32   │
│  (Control)      │                       │ Controller│
└─────────────────┘                       └────┬─────┘
                                                 │
                                                 │ MQTT
                                                 ▼
┌─────────────────┐                       ┌──────────┐
│ Node-RED        │◄─────────────────────►│ Mosquitto│
│ Dashboard       │        WebSocket      │  Broker  │
└─────────────────┘                       └──────────┘
```

### Data Flow

1. **Temperature Sensing**: DS18B20 sensor reads temperature → ESP32
2. **Fan Control**: ESP32 adjusts PWM based on mode and temperature
3. **Data Publishing**: ESP32 publishes temperature/RPM via MQTT
4. **Visualization**: Node-RED displays real-time data
5. **User Control**: Android app sends commands via BLE

## 🛠️ Hardware Requirements

### ESP32 Controller
- **Microcontroller**: ESP32-S3
- **Temperature Sensor**: Dallas DS18B20 (1-Wire)
- **Display**: SSD1306 OLED 128x64 (I2C)
- **Fan**: 4-wire PWM fan (2 pulses/revolution)
- **Resistor**: 4.7kΩ for DS18B20 pull-up

### Pin Connections

| Component | ESP32 Pin | Description |
|-----------|-----------|-------------|
| PWM Fan Control | GPIO 3 | Fan speed control output |
| Tachometer | GPIO 2 | RPM feedback input |
| DS18B20 Data | GPIO 4 | Temperature sensor |
| OLED SDA | GPIO 42 | I2C data line |
| OLED SCL | GPIO 41 | I2C clock line |

### Mobile Device
- Android 8.0 (API 26) or higher
- BLE 4.0 support

### Web Dashboard
- Modern web browser
- Network access to Node-RED server

## 💻 Software Components

### 1. Android App (`Android/`)

**Technology Stack**:
- Java
- Android SDK
- BLE (Bluetooth Low Energy)
- MPAndroidChart
- Navigation Component

**Features**:
- **Control Tab**: Configure fan curves, switch modes, manual control
- **Monitoring Tab**: Embedded Node-RED dashboard via WebView
- **Interactive Curve Editor**: Touch-to-edit 6-point temperature curve
- **Real-time Status**: Connection status and mode indicators

**Key Screens**:
- `ControlFragment`: BLE connection and fan control
- `MonitoringFragment`: WebView dashboard (http://192.168.1.200:1880/ui)

### 2. ESP32 Firmware (`ESP32/`)

**Technology Stack**:
- ESP32-S3 with Arduino IDE
- FreeRTOS
- BLE Server (Nordic UART Service)
- MQTT Client
- DS18B20 Library
- SSD1306 OLED Library

**Operation Modes**:
- **AUTO**: Temperature-based control using configurable curve
- **MANUAL**: User-defined fan speed (0-100%)
- **OFF**: System shutdown

**FreeRTOS Tasks**:
- `TaskControl` (Priority 3): Temperature reading, fan control, RPM calculation
- `TaskComms` (Priority 2): MQTT publishing, BLE management
- `TaskDisplay` (Priority 1): OLED display updates

### 3. Node-RED Dashboard (`Docker-NodeRed/`)

**Technology Stack**:
- Docker & Docker Compose
- Node-RED
- Eclipse Mosquitto MQTT Broker

**Dashboard Features**:
- Real-time temperature chart (0-100°C)
- RPM monitoring chart (0-5000 RPM)
- Status indicators (OK/ALERT)
- 60-second data retention
- Dark theme with green accents

## 🚀 Installation

### Prerequisites

- Docker and Docker Compose
- Arduino IDE 2.x with ESP32 board support
- Android Studio (for app modification)

### 1. Clone the Repository

```bash
git clone https://github.com/jandreumontanes-git/Refrigeration-controller-IoT.git
cd Refrigeration-controller-IoT
```

### 2. Setup Node-RED Dashboard

```bash
cd Docker-NodeRed/nodered-mqtt
docker-compose up -d
```

Access the dashboard at: `http://localhost:1880/ui`

### 3. Flash ESP32 Firmware

1. Open `ESP32/Proyecto_ESP32/` in Arduino IDE
2. Install required libraries:
   - `OneWire` (Paul Stoffregen)
   - `DallasTemperature` (Miles Burton)
   - `WiFi` & `WebServer` (ESP32 built-in)
   - `BLEDevice` (ESP32 built-in)
   - `U8g2` (olikraus)
   - `PubSubClient` (Nick O'Leary)
3. Configure WiFi and MQTT settings in `main.cpp`
4. Upload to ESP32-S3

### 4. Install Android App

1. Open `Android/Refrigeration_Controller/` in Android Studio
2. Build and install on Android device
3. Enable location permissions (required for BLE)
4. Connect to ESP32 BLE device

## 📖 Usage

### Android App Control

1. **Connect to ESP32**: Open the app and select your device from the BLE list
2. **Configure Fan Curve**:
   - Tap chart points to edit temperature/fan speed pairs
   - Curve has 6 configurable points
   - Changes sync automatically to ESP32
3. **Select Mode**:
   - **AUTO**: Fan speed follows temperature curve
   - **MANUAL**: Use slider to set fan speed (0-100%)
   - **OFF**: Turn off the fan
4. **Monitor**: Switch to Monitoring tab for real-time graphs

### Node-RED Dashboard

1. Navigate to `http://<your-ip>:1880/ui`
2. View real-time temperature and RPM
3. Monitor status indicators
4. Check alert status when temperature exceeds 75°C

### ESP32 OLED Display

The on-board display shows:
- Current temperature (°C)
- Fan RPM
- Current mode (AUTO/MANUAL/OFF)
- Alert indicator

## ⚙️ Configuration

### Fan Curve

Default temperature points: `[0, 20, 40, 60, 80, 100]` °C
Default fan speeds: `[0, 0, 0, 30, 80, 100]` %

Modify the curve in the Android app for custom control behavior.

### MQTT Settings

Edit in `ESP32/Proyecto_ESP32/src/main.cpp`:

```cpp
const char* mqtt_server = "192.168.1.200";
const int mqtt_port = 1883;
const char* mqtt_topic_temp = "sensor/temperaturaP";
const char* mqtt_topic_rpm = "sensor/rpm";
const char* mqtt_topic_umbral = "sensor/umbral";
```

### Node-RED URL

Edit in `Android/Refrigeration_Controller/app/src/main/java/com/example/refrigeration_controller/MonitoringFragment.java`:

```java
private static final String NODE_RED_URL = "http://192.168.1.200:1880/ui";
```

### Temperature Threshold

Default alert threshold: 75°C
Modify in `ESP32/Proyecto_ESP32/src/main.cpp`:

```cpp
#define TEMPERATURE_THRESHOLD 75.0
```

## 📡 Communication Protocols

### BLE Commands (Android → ESP32)

| Command | Description | Example |
|---------|-------------|---------|
| `MOD:AUTO` | Set AUTO mode | |
| `MOD:MAN:XX` | Set MANUAL mode with XX% speed | `MOD:MAN:50` |
| `MOD:OFF` | Turn OFF | |
| `SET:Pn:XX` | Set curve point n to XX% | `SET:P3:45` |
| `GET` | Request current curve data | |

### MQTT Topics

| Topic | Payload | Description |
|-------|---------|-------------|
| `sensor/temperaturaP` | Float (°C) | Current temperature |
| `sensor/rpm` | Integer | Fan RPM |
| `sensor/umbral` | 0 or 1 | Alert status (1=threshold exceeded) |

### BLE Service UUIDs

- **Service**: `6E400001-B5A3-F393-E0A9-E50E24DCCA9E`
- **Write Characteristic**: `6E400002-B5A3-F393-E0A9-E50E24DCCA9E`
- **Notify Characteristic**: `6E400003-B5A3-F393-E0A9-E50E24DCCA9E`

## 📁 Project Structure

```
Refrigeration-controller-IoT/
├── Android/                           # Android mobile application
│   └── Refrigeration_Controller/
│       ├── app/src/main/
│       │   ├── java/.../               # Java source files
│       │   ├── res/                    # Resources (layouts, drawables)
│       │   └── AndroidManifest.xml     # App permissions and configuration
│       └── build.gradle.kts            # Build configuration
├── ESP32/                              # ESP32 firmware
│   └── Proyecto_ESP32/
│       ├── include/                    # Header files
│       ├── lib/                        # Libraries
│       ├── src/
│       │   └── main.cpp                # Main firmware file
│       └── platformio.ini              # PlatformIO configuration
├── Docker-NodeRed/                     # Node-RED dashboard
│   └── nodered-mqtt/
│       ├── docker-compose.yml          # Docker services configuration
│       ├── mosquitto/                  # MQTT broker configuration
│       └── nodered_data/               # Node-RED flows and data
└── README.md                           # This file
```

## 🔧 Troubleshooting

### BLE Connection Issues
- Ensure location services are enabled on Android
- Check that ESP32 is advertising (check Serial Monitor)
- Verify BLE permissions in AndroidManifest.xml

### MQTT Connection Fails
- Confirm ESP32 and MQTT broker are on the same network
- Check firewall settings (ports 1883, 9001)
- Verify MQTT broker is running: `docker ps`

### Temperature Shows -127°C
- Check DS18B20 wiring (pull-up resistor to 3.3V)
- Verify GPIO 4 connection
- Replace sensor if necessary

### Fan Not Spinning
- Confirm PWM is set above 0%
- Check fan wiring to GPIO 3
- Verify 12V/5V power supply to fan

## 📝 License

This project is open source and available under the MIT License.

## 👥 Contributing

Contributions are welcome! Please feel free to submit a Pull Request.

## 📧 Contact

For questions or support, please open an issue on GitHub.

---

**Built with ❤️ for IoT applications**

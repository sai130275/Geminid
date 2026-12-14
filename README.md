# Geminid 🌌

**A dedicated Android astrophotography application focused on meteor photography.**

Geminid is an experimental astrophotography project designed to capture shooting stars and meteor showers using Android smartphone cameras.

The primary objective is to build a reliable, high-speed meteor capture system that maximizes image quality, minimizes gaps between photographs, and preserves accurate capture metadata.

## 🎯 Project Goals

- Capture as many meteors as possible.
- Maximize image quality and sensor utilization.
- Minimize the time between consecutive captures.
- Support continuous meteor photography sessions.
- Preserve original photographs without destructive processing.
- Record accurate metadata for every captured image.
- Explore genuine long-exposure capabilities where the device supports them.

## 📱 Target Device

Initial development and testing device:

- **Device:** Samsung Galaxy A35 5G
- **Model:** SM-A356E
- **Platform:** Android
- **Camera API:** Camera2

## 🛠️ Technology Stack

- Kotlin
- Jetpack Compose
- Android Camera2 API
- Android SDK
- Gradle
- Android Studio

## 📸 Current Features

The project has implemented the following components:

- Camera2 capability scanner.
- Camera identification and selection.
- Camera preview and performance testing.
- JPEG and YUV output capability inspection.
- Single-photo capture.
- Burst capture.
- Interval capture.
- Pause, resume and stop controls.
- Meteor capture engine.
- Asynchronous image saving.
- Per-image JSON metadata sidecars.
- Session history.
- Storage monitoring.
- Capture lifecycle tracking.
- Camera diagnostics.

### Meteor Capture

The meteor capture engine is designed around continuous acquisition rather than conventional timed photography.

It measures capture timestamps, frame intervals, acquisition performance and image-saving results.

### Image Metadata

Captured photographs can have corresponding JSON sidecars containing available information such as:

- Camera ID
- Capture sequence
- Sensor timestamp
- Exposure time reported by the camera
- ISO sensitivity
- Autofocus state
- Auto-exposure state
- Image dimensions
- Capture interval

Only metadata actually reported by the camera is recorded as actual capture information.

## ⚠️ Device Limitations

The Samsung Galaxy A35 5G has limitations through the standard Android Camera2 interface.

Current investigation findings:

- Manual sensor control is not advertised.
- RAW sensor output is not advertised.
- Standard Camera2 does not expose the required manual exposure-time request key.
- Automatic exposure results have been observed around 120 ms in testing.

Samsung's stock Pro Mode supports longer shutter settings, but this does not mean third-party applications can access the same controls.

Genuine long-exposure integration remains under investigation.

## 🚀 Development Priorities

1. Resolve camera selection and preview reliability.
2. Investigate Samsung-specific long-exposure integration.
3. Improve sustained meteor capture performance.
4. Test Camera 0 and Camera 2 thoroughly.
5. Improve memory and thermal stability.
6. Improve the camera interface.
7. Explore meteor detection and image analysis.
8. Expand support to additional Android devices.

See [IMPROVEMENTS.md](IMPROVEMENTS.md) for the detailed roadmap.

## 🧪 Build Instructions

Clone the repository:

```bash
git clone https://github.com/sai130275/Geminid.git
cd Geminid
```

Build the debug APK:

```bash
./gradlew :app:assembleDebug
```

Run unit tests:

```bash
./gradlew test
```

Install on a connected Android device:

```bash
./gradlew :app:installDebug
```

## 📂 Project Structure

```text
Geminid/
├── app/
├── docs/
├── gradle/
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
├── gradlew
├── README.md
└── IMPROVEMENTS.md
```

## 🔭 Vision

Geminid aims to become a specialized mobile meteor photography platform.

The long-term goal is to combine high-speed acquisition, genuine long exposure where supported, intelligent meteor detection, accurate metadata and professional astrophotography workflows.

**Built to capture the moments that are easy to miss.**

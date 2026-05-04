# Sproutly

<p align="center">
  <img src="app/src/main/res/drawable/applogo.png" alt="Sproutly Logo" width="140" />
</p>

Sproutly is an Android app for monitoring soil moisture and controlling a water pump over Bluetooth (`HC-05/HC-06`).

## Features

- Realtime soil status display (`Moisture`, `Dryness`, `Wet/Dry` state)
- Manual pump controls (`Pump ON`, `Pump OFF`)
- Adjustable cooldown interval from the app
- Live cooldown status/countdown in the UI
- Bluetooth connection flow with connection logs
- Optional sound alerts for dry/wet state changes

## Hardware + Firmware Pairing

Sproutly is designed to work with an Arduino-based watering setup that:

- Sends sensor data over Bluetooth
- Accepts control commands:
  - `1` -> pump ON
  - `0` -> pump OFF
  - `C<number>` -> set cooldown in seconds (example: `C30`)

## Tech Stack

- Kotlin (Android)
- Android Views / XML UI
- Bluetooth Classic (SPP UUID)
- Arduino + `SoftwareSerial` (HC-05/HC-06)

## Android Project Info

- Package: `com.example.moisture`
- Min SDK: `24`
- Target SDK: `33`

## Setup

1. Open the project in Android Studio.
2. Let Gradle sync and install required SDK components.
3. Pair your phone with the Bluetooth module (`HC-05` or `HC-06`) in system Bluetooth settings.
4. Run the app on a physical Android device.
5. Tap `Connect`, then use pump and cooldown controls.

## App Permissions

The app requests Bluetooth permissions (and location on older Android versions) required for module discovery/connection.

## Project Structure

```text
app/src/main/java/com/example/moisture/MainActivity.kt   # Main app logic
app/src/main/res/layout/activity_main.xml                # Main screen layout
app/src/main/res/drawable/                               # UI assets + logo
app/src/main/AndroidManifest.xml                         # Permissions + app config
```

## Troubleshooting

- `src refspec main does not match any` when pushing:
  - Create at least one commit first, then push.
- App not connecting:
  - Confirm module is paired and powered
  - Confirm baud rate matches firmware (`9600`)
  - Ensure the device name matches expected modules (`HC05`, `HC06`, `LINVOR`)
- Pump command seems ignored while wet:
  - Check firmware logic for manual override mode in Arduino code.

## License

Add your preferred license here (MIT, Apache-2.0, etc.).

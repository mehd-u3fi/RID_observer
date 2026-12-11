# RID Observer — Android app

Native Android companion of the **rid-observer** PWA. Same protocols, same UI ideas, same demo fleet — but everything that was fragile in a browser (BLE Remote ID, the live camera, staying connected in the background) runs as first-class Android features here.

## What it does

| Feature | How it works on Android |
| --- | --- |
| **MQTT fleet** | `org.eclipse.paho.client.mqttv3` driven by our own foreground service (`dataSync`) with a persistent notification + watchdog reconnect (backoff 1 s → 30 s). Subscribes to `rid/+/broadcast`, `telemetry/+/sensors`, `telemetry/+/status`, `rid/+/ack`, `tracker/+/position` (QoS 1) and publishes commands to `rid/<id>/cmd`. |
| **Background connection** | Settings ▸ *Keep connection alive in background* starts `MqttService` (foreground). MQTT keeps flowing with the app closed; a 30 s watchdog reconnects after silent drops. |
| **BLE Remote ID scanner** | `BluetoothLeScanner` with a service-data filter on **UUID 0xFFFA**; decodes the 25-byte **ASTM F3411-22a** messages (Location / Basic ID / System / Operator ID, rotating) + the vendor sensor frame (**company 0xFFFF**). Beacons are joined to MQTT devices automatically by UAS ID, with packet-loss counters — byte-identical logic to the PWA. |
| **Camera scan** | CameraX + **ZXing core** (QR, EAN, Code 128/39, UPC, ITF, DataMatrix, Aztec, PDF417). Decoding is 100 % offline — no CDN needed. Result can be copied or sent straight to the commands form ("Use as UAS ID"). |
| **Devices / detail** | Status pills (Undeclared / Ground / Airborne / Emergency / Sys update), battery / CSQ / sats / speed / altitude per card, feed-freshness dots, alert engine (offline, no GNSS, stale broadcast, battery ≤ 20 %, queue growth, dropped records, duplicate UAS ID…). |
| **History** | Per-device time series (battery, cell CSQ, sats used/in view, speed, altitude, HDOP, queue) with 15 m / 1 h / 6 h / 24 h / 7 d / All ranges, touch tooltip, **track-replay map with scrubber + Play**, distance/duration summary, CSV export, per-device or full clear. Stored in SQLite, capped at 3000 points per device, flushed every 15 s and on shutdown. |
| **Map** | osmdroid with OpenStreetMap tiles — live markers colored by status, per-device tracks, fit-all, clear tracks. |
| **Demo fleet** | The same 4 simulated aircraft (identical trajectories, pack encoders, 1 s / 5 s / 30 s cadence) so you can explore without hardware. |
| **Language** | English + فارسی (full RTL), per-app language switching in Settings. |

## Build the APK

### Easiest: GitHub Actions (no local tooling)

1. Push the `android/` folder to a GitHub repo (branch `main` or `master`).
2. The included workflow (`.github/workflows/android.yml`) builds on every push.
3. Open **Actions ▸ Android APK ▸ run ▸ Artifacts** and download `rid-observer-debug-apk`.
4. Copy the APK to your phone and install ("allow from this source").

### Locally (Android Studio)

1. Open the `android/` folder in Android Studio (Hedgehog or newer, JDK 17).
2. Let Gradle sync (Gradle 8.7 + AGP 8.5.2 are pinned).
3. `Run ▶` on a device, or `./gradlew assembleDebug` — APK lands in `app/build/outputs/apk/debug/`.

Requirements on the phone: Android 8.0+ (BLE scanning works from 6.0+, background MQTT needs 8.0+ for the foreground service).

## First-run checklist

1. **Settings ▸ Broker**: enter your MQTT broker (`wss://…/mqtt` over WebSocket or `ssl://…:8883` over TCP/TLS), username/password if your broker enforces them, force TLS if needed → **Connect**.
2. Turn on **Keep connection alive in background** (accept the notification permission).
3. Enable the **Demo fleet** to see all features immediately.
4. **Remote ID tab ▸ Start BLE scan** (accept Bluetooth permissions) with a tracker nearby.
5. **Scan tab ▸ Start camera** (accept camera permission) pointed at the QR on the aircraft.

## Project layout

```
android/
├── .github/workflows/android.yml   # CI APK build
├── app/src/main/
│   ├── AndroidManifest.xml         # permissions, foreground service, per-app locales
│   ├── java/com/ridobserver/app/
│   │   ├── data/                   # Store (state + routing + alerts), Db (SQLite), Json
│   │   ├── net/                    # MqttEngine (Paho), MqttService (foreground), starter
│   │   ├── ble/                    # RidParser (ASTM F3411-22a + vendor), RidScanEngine
│   │   ├── sim/                    # DemoFleet (pack encoders, 4 aircraft)
│   │   └── ui/                     # fragments, DetailActivity, ChartView (custom, no chart lib)
│   └── res/                        # layouts, values (en), values-fa (fa/RTL), drawables, menu
```

## Notes

- The command channel is identical to the PWA: `{cmd: get|set|clear|board}` JSON on `rid/<id>/cmd`, one command in flight per device with a 6 s ack timeout.
- Maps need internet for tiles; markers and tracks still update without it.
- BLE scan uses `SCAN_MODE_LOW_LATENCY` while the Remote ID tab is active; stop the scan when done to save battery.

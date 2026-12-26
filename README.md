# WaveSense RF — Android RF Wave & Fresnel Motion Analyzer

**WaveSense** is a standalone native Android app (Kotlin + Jetpack Compose) that automatically scans nearby Wi-Fi routers, BLE-emitting phones/wearables, cellular context, and inertial motion on-device without any external accessories.

## What It Does Automatically
- **10 Hz Active Link Fresnel Motion Detection** (`WifiLinkMonitor`, `FresnelMotionDetector`): Polls your active Wi-Fi link RSSI at 10 Hz (bypassing Android's background `startScan()` throttle), smooths noise with a 1D Kalman filter (`KalmanRssiFilter`), computes rolling short-term standard deviation ($\sigma$), baseline excursion, and 0.35–2.0 Hz Goertzel spectral energy to detect human motion crossing the 1st Fresnel zone.
- **2D Live Wave Radar & Walk-to-Map Heatmap** (`WaveRadarScreen`, `ImuPathTracker`, `SpatialHeatmapGrid`): Renders concentric RF wavefronts from discovered routers and BLE devices, draws the active Fresnel corridor between your phone and router, and records a 0.5 m × 0.5 m spatial RF attenuation & disturbance heatmap as you walk using on-device IMU dead-reckoning.
- **IEEE 802.11mc Wi-Fi RTT + Log-Distance Ranging** (`WifiEnvironmentScanner`, `PathLossModel`): Uses `WifiRttManager` for meter-level FTM ranging on compatible devices/routers, falling back to band-aware indoor log-distance path loss.
- **BLE Phone & Beacon Scanner** (`BleDeviceScanner`): Scans nearby advertising BLE phones, wearables, and beacons with manufacturer classification and RSSI variance badges.
- **Spectrum & JSON Telemetry Export** (`SpectrumPhysicsScreen`, `TelemetryExporter`): Displays 2.4 / 5 / 6 GHz channel congestion, 4G LTE / 5G NR cellular signal context, and exports session JSON via Android Share Sheet.

## Physical & OS Limits on Stock Smartphones
- Unrooted stock Android/iOS phones do not expose raw Wi-Fi Channel State Information (CSI) or passive SDR spectrum access, and modern phones randomize BLE MAC addresses.
- Accordingly, a single unmodified phone detects **human motion/disturbances across the active RF link** and **nearby actively advertising BLE devices**, rather than pinpointing exact 2D floorplan coordinates of passive, non-emitting people.

## Build & Test
```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```
The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

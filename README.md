# GluMon Wear OS

Native Android Wear OS app built with **Kotlin** and **Jetpack Compose for Wear OS (Material 3)**, configured as a companion to the phone app at `c:\Rich\glumon`.

## Highlights
- **Companion Data Layer Sync (`play-services-wearable`)**:
  - Uses `applicationId = "com.example.glumon"` and sets `com.google.android.wearable.standalone` to `false` in `AndroidManifest.xml`.
  - Listens for companion updates via `GlucoseDataListenerService` (`WearableListenerService`, works even in the background) and a foreground `DataClient.OnDataChangedListener` in `MainActivity`.
  - Persists the latest received current value, 320×200 graph image, and 12-hour readings list locally (`GlucoseSnapshotStore`) so they stay visible across app restarts until the next 5-minute companion update arrives.
  - **11-minute staleness rule**: If no new update is received from the companion app after 11 minutes, the top current reading automatically switches to `--` while the last received 320×200 graph image and 12-hour readings list continue to be displayed.
- **Always-On / Ambient Mode (`AmbientLifecycleObserver`)**:
  - Registers `AmbientLifecycleObserver` in `MainActivity` (with `WAKE_LOCK`) so Wear OS keeps the screen sharp and unblurred in ambient mode, dims elements cleanly for OLED displays with gentle burn-in shifting, and refreshes the 11-minute staleness check on `onUpdateAmbient()`.
- **Wear OS Tile (`GlumonTileService`)**:
  - Displays the current glucose reading (with its timestamp), the 320×200 graph image, and a live age string (e.g. `3 min ago`) below the graph directly in the Wear OS tile carousel, automatically switching the reading to `--` after 11 minutes without a companion update while keeping the graph visible.
  - Refreshes automatically when new companion data arrives, and opens the main app (`MainActivity`) scrolled to the top when tapped.
- **Single-Screen Glanceable Layout**:
  - Displays the **current glucose reading** at the top (color-coded for `Low` / `In Range` / `High`; tap to toggle between `mg/dL` and `mmol/L`).
  - Displays the **320×200 px 12-hour glucose graph image** directly beneath the current reading, sized to fill as much of the watch screen as possible while keeping all four corners completely visible on round and rectangular displays.
  - Displays a scrollable **Last 12 Hours** list of glucose readings (value + hour:minute timestamp) directly beneath the graph, supporting touch and rotary crown/bezel scrolling.

## Companion App Data Layer Contract
Send updates every 5 minutes from the phone companion app using `Wearable.getDataClient(context).putDataItem(request)` with `PutDataMapRequest.create("/glumon/glucose_update")`:

| Key | Type | Description |
| --- | --- | --- |
| `current_value_mg_dl` | `Int` | Current glucose value in `mg/dL` |
| `current_timestamp_millis` | `Long` | Epoch ms of the current glucose reading |
| `sent_timestamp_millis` | `Long` | Epoch ms when sent (ensures every 5-minute update triggers `DATA_CHANGED`) |
| `graph_image` | `Asset` | Encoded 320×200 px graph image bytes (PNG/JPEG/WebP via `Asset.createFromBytes`) |
| `readings` | `ArrayList<DataMap>` | Past 12 hours of readings; each `DataMap` has `value_mg_dl` (`Int`) and `timestamp_millis` (`Long`). *(Alternatively, parallel `readings_values_mg_dl` (`ArrayList<Int>`) + `readings_timestamps_millis` (`LongArray`) are also supported.)* |

## Building & Running
Open `c:\Rich\glumon_wearos` in Android Studio, or build from PowerShell using Android Studio's bundled JDK. Two flavors are configured (matching the phone companion app):
- **`prod`**: `applicationId = "com.example.glumon"` (`GluMon`)
- **`dev`**: `applicationId = "com.example.glumon.dev"` (`GluMon Dev`)

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat assembleDevDebug assembleProdDebug testDevDebugUnitTest testProdDebugUnitTest
```

To install onto a connected Wear OS device or emulator:

```powershell
# Dev flavor
adb install -r app\build\outputs\apk\dev\debug\app-dev-debug.apk

# Prod flavor
adb install -r app\build\outputs\apk\prod\debug\app-prod-debug.apk
```

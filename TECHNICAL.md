# Goodmiles — Technical & Hardware Guide

This document covers the hardware requirements, compatible OBD2 adapters, vehicle protocols, launcher integration contract, data storage, and developer build/test tooling for **Goodmiles `0.7.23-pilot`**.

For end-user setup and everyday usage, see the [README](README.md) and the [User Guide](docs/user-guide/README.md).

---

## Hardware & component requirements

| Component | Requirement / Tested Spec | Notes |
| --- | --- | --- |
| **Android head unit** | Android 10 (API 29) or later | Tuned for 9-inch landscape head units at 1280 × 720, 160 dpi (`1280 × 660 dp` usable). Also verified on API 34. Requires **Display over other apps** (`SYSTEM_ALERT_WINDOW`) for the floating strip. |
| **OBD2 adapter (Recommended)** | ELM327-compatible **Bluetooth Classic (SPP)** | Verified with **OBD2TH BT-015** on 2012 Hyundai H-1 over ISO 15765-4 CAN 11-bit / 500 kbps. Pair in Android Bluetooth settings first. |
| **OBD2 adapter (Alternative)** | Bonded **BLE** ELM327 or **Wi-Fi** ELM327 (`host:port`) | Unbonded BLE adapters that do not pair in Android Bluetooth settings are not discoverable in this build. For Wi-Fi adapters, join the adapter's Wi-Fi network first. |
| **GPS receiver** | Optional (head unit built-in or USB GPS) | Used for optional **GPS speed source** and automatic sunrise/sunset Day/Night theme switching (falls back to Bangkok coordinates if no fix is available). |
| **USB stick / local storage** | Optional (recommended for backups) | Used for **Settings → Maintenance backup** (JSON export/import) and saving drive/readings logs. On head units without Android's document picker (`DocumentsUI`), exports fall back to `/Download` and display the saved filename. |
| **Target vehicle preset** | 2012 Hyundai H-1 2.5 CRDi diesel automatic (A2) | Works on any standard OBD2 vehicle for generic Mode 01 PIDs and Mode 03 DTCs. Fresh installs load the H-1 preset (75 L fuel tank, diesel, automatic, suggested Thailand service schedule); existing installs can apply it from **Settings → Vehicle**. |

### What Goodmiles does *not* connect to

- **Camping batteries, fridges, temperature sensors, and water tanks** are handled by [**Goodmiles Cabin**](https://github.com/thawee/goodmiles-cabin) in its Camp screen. Goodmiles stays strictly dedicated to the vehicle OBD2 adapter, driving alerts, fuel log, and maintenance database.

---

## Vehicle protocols, PIDs & fault codes

- **Transport & bus:** Standard ELM327 AT initialization with automatic protocol detection; proven on **ISO 15765-4 (CAN 11/500)** on the 2012 H-1 (`OBDII` Bluetooth Classic).
- **Generic OBD2 Mode 01 readings:** Vehicle speed (`010D`), RPM (`010C`), coolant temp (`0105`), intake air temp (`010F`), outside air temp (`0146`), barometric pressure (`0133`), intake manifold pressure (`010B`, boost = manifold − baro), engine load (`0104`), ECU supply voltage (`0142`), fuel rail gauge pressure (`0123`), oil temperature (`015C`), fuel level (`012F`), fuel rate (`015E`), airflow (`0110`) and MIL lamp (`0101`). The adapter supplies socket voltage via `ATRV`. See [OBD-II data fields](docs/obd2-data-fields.md) for scan behavior, experimental profiles and Cabin telemetry.
- **Fuel economy & estimated range:** Because the H-1 ECU does not report fuel level (`012F`) or fuel rate (`015E`), economy (`km/L`) is calculated strictly from consecutive full fill-ups entered by hand. Estimated remaining range uses the average `km/L`, vehicle tank size (`10–300 L`, default `75 L` on H-1), and distance driven since the last full fill-up.
- **Stored fault codes (Mode 03) & offline explainer:** Reads stored DTCs at connect and every minute; never clears codes or writes to the ECU. `DtcLookup.kt` provides a built-in offline dictionary of common OBD2 and Hyundai CRDi diesel/turbo/common-rail/transmission fault codes plus SAE prefix fallbacks (`P0/P1/P2/C/B/U`).
- **Hyundai H-1 gearbox (ATF) candidate:** With the H-1 automatic profile on 11-bit CAN, Goodmiles polls `7E1` Mode `21A0` byte 41 and displays it marked **`Unconfirmed`** on screen until validated side-by-side against a Hyundai scan tool. See [H-1 setup and arrival-day checks](docs/h1-first-drive.md).

---

## Goodmiles Cabin launcher integration contract

Goodmiles exposes a local, read-only `ContentProvider` (`TelemetryProvider`) restricted to trusted launcher packages (`io.github.thawee.goodmiles.cabin`, `io.github.thawee.goodmiles.cabin.nightly`, and legacy `io.github.seijikohara.femto`, `io.github.seijikohara.femto.nightly`):

- **Snapshot query:** `content://apincer.android.dashboard.telemetry/v1/snapshot`
  - Returns one row with columns:
    - `connection`: `"inactive"`, `"connecting"`, `"connected"`, or `"lost"`
    - `coolant_c`: nullable integer (°C)
    - `atf_c`: nullable integer (°C — currently `null` until H-1 ATF offset is confirmed)
    - Extended telemetry columns: `rpm`, `speed_kmh`, `battery_v`, `boost_kpa`, `load_pct`, `intake_c`, `mil_on`, `dtc_codes`, `odometer_km`, `range_km`, `next_service`, `next_service_overdue`, `car_name`, `fuel_rail_mpa`, `expiring_paper`, `continuous_drive_min` (elapsed continuous driving minutes since a 15-min rest), and `break_due` (`1` while a coffee break reminder is due, else `0`).
  - Demo readings are excluded. Querying the provider never starts the OBD service.
- **Launcher foreground & coffee-break handoff:**
  - `call("launcher_foreground", "true" | "false", null)` — Goodmiles Cabin notifies Goodmiles in `onStart` / `onStop`. When **Settings → Hide dial over Goodmiles Cabin** is enabled (default), the floating strip hides while Goodmiles Cabin is in front and reappears automatically over navigation maps, video, or other apps.
  - `call("snooze_break", null, null)` / `call("reset_break", null, null)` — lets Goodmiles Cabin's Co-Pilot coffee pill snooze (30 min) or reset Goodmiles's continuous-driving break timer directly.
- **Strip launch intent:** `apincer.android.dashboard.action.SHOW_STRIP` starts only the floating strip (or opens the full dashboard if the strip is already visible or overlay permission is not granted).

---

## Data storage, backup & local sharing

- **Database:** Local Room SQLite database (`ServiceDb`, schema version 7, exported schemas under `app/schemas/`). Stores car profiles (including `TANK_LITRES`), service schedules, service history, fill-ups, and odometer readings.
- **Backup & restore:** **Settings → Maintenance backup** exports/imports a validated JSON file containing all vehicles, schedules, services, odometers, and fill-ups. Restore previews item counts and requires confirmation before replacing data. Uninstalling Goodmiles deletes local records; install updates in place to retain data.
- **Send to phone:** **Connection details → Send to phone** starts a temporary local-network HTTP server (`http://<ip>:<port>/<random-key>/`) with a QR code while the dialog is open, allowing a phone on the same Wi-Fi/hotspot to download the drive log or Hyundai readings test results. Stops immediately when closed.
- **In-app updater:** **Settings → App update** reads `goodmiles-update.txt` from the latest GitHub release (manually or once daily while the service runs). Downloads `Goodmiles.apk` only when requested, verifies file size, SHA-256, application ID, version code, and release signing certificate, then hands off to Android's package installer. Only release-signed builds can self-update.

---

## Build, test & release

### Prerequisites

- **JDK 21** (e.g. Temurin `21.0.12.1`)
- Android SDK (compile/target matching `app/build.gradle`)

### Build & unit tests

```sh
export JAVA_HOME=$HOME/Library/Java/JavaVirtualMachines/temurin-21.0.12.1/Contents/Home
./gradlew testDebugUnitTest assembleDebug
```

- Debug APK: `app/build/outputs/apk/debug/app-debug.apk`
- Release APK: `./gradlew assembleRelease`
- Unit tests cover strip status order, speed/engine warning timing, `--` missing-value rules, fill-up form math, road-trip range calculations, Room backup validation, offline `DtcLookup`, PhoneShare threading, and Hyundai readings test command allowlist/restore.

### GitHub release workflow

Configure these repository secrets under **Settings → Secrets and variables → Actions**:

| Secret | Value |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Base64-encoded release keystore (`base64 -i goodmiles-release.jks` on macOS) |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Signing key alias |
| `ANDROID_KEY_PASSWORD` | Signing key password |

Keep the keystore backed up — Android requires the same signing certificate for in-place updates. To cut a release, raise `versionCode` and `versionName` in `app/build.gradle` and push an annotated tag matching `v<versionName>` (the tag message becomes the release notes in `goodmiles-update.txt`):

```sh
git tag -a v0.7.23-pilot -m "What changed, in a sentence or two."
git push origin main v0.7.23-pilot
```

---

## Development tools: emulators, demos & OBD simulator

### Emulators

Two 1280 × 720 landscape 160 dpi AVDs match the target head unit: `H1_Android10` (API 29) and `H1_HeadUnit` (API 34).

```sh
SDK=$HOME/Library/Android/sdk
$SDK/emulator/emulator -avd H1_Android10 -no-snapshot -no-boot-anim &
$SDK/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk
$SDK/platform-tools/adb shell appops set apincer.android.dashboard SYSTEM_ALERT_WINDOW allow
$SDK/platform-tools/adb shell cmd appops write-settings
```

- Test alternate density: `adb shell wm density 240` (restore with `160`).
- Test missing file picker fallback: `adb shell pm disable-user --user 0 com.android.documentsui` (restore with `enable`).
- Legacy package migration (`com.h1.dashboard`, builds before 2026-11-19): run `tools/move_records.sh` between debug builds before uninstalling the old package.

### Demo scenarios via `adb`

```sh
adb shell am start -n apincer.android.dashboard/.MainActivity --es scenario CheckEngine --es screen Engine
```

- `--es scenario`: `Parked`, `Driving`, `OverSpeed`, `Climbing`, `Connecting`, `ConnectionLost`, `CheckEngine`, `AtfNotReported`, `FuelDataMissing`
- `--es screen`: `Drive`, `Engine`, `Fuel`, `Maint`, `Settings`
- `--es strip`: `top-right`, `top-left`, `bottom-right`, `bottom-left`
- `--es style`: `wing`, `circle`
- `--es limit`: `100` (km/h) or `off`
- `--es theme`: `Automatic`, `Day`, `Night` (set emulator location with `adb emu geo fix 100.5 13.75` for Automatic)

### Python ELM327 network simulator

```sh
python3 tools/elm327_sim.py --h1 --ignition-off 8   # also: --kline, --late 0.1, --intake, --parked, --engine-off
adb shell am start -n apincer.android.dashboard/.MainActivity --es obd 10.0.2.2:35000
adb logcat -s Obd:I
```

- Return to Demo mode: `--es obd "''"`.
- Select a paired Bluetooth adapter directly: `--es obd 'bt:00:1D:A5:68:98:8B\|OBDII'`.
- With `--h1`, the simulator answers Mode 21 `7E1 21A0` with the recorded H-1 54-byte frame (bytes 40 and 41 warming gradually) and rejects Mode 01 requests if header/filter cleanup fails.

### GPS speed testing

```sh
adb emu geo fix 100.5 13.75 10 8 15        # lon lat alt satellites speed(m/s: 15 = 54 km/h)
adb logcat -s Gps:I
```

Requires `hw.gps = yes` in the AVD's `config.ini`. Without GPS emulation, `--es gps 54` injects 54 km/h directly (goes stale after 3 s). Note: Android 11+ restricts background-started location foreground services at boot until the app is opened once; Android 10 permits it at boot.

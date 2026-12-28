# Goodmiles app

**[User guide](docs/user-guide/README.md)** | [Download the latest version](https://github.com/thawee/Goodmiles/releases/latest)

[![What Goodmiles does: live readings, a dial over the map, warnings, fuel use, trips and service reminders](docs/infographic/goodmiles-features.png)](docs/user-guide/README.md)

Goodmiles targets the 2012 Hyundai H-1 2.5 diesel automatic on an Android 10 head unit. It includes the overlay strip, Drive, Engine, Temperatures, Fuel, Maintenance and Settings. Fresh installs start with the H-1 profile; existing profiles and records stay intact. Settings > Vehicle also offers the H-1 preset for existing installs.

Live OBD supports generic engine readings through an ELM327-compatible adapter (paired Bluetooth Classic, bonded BLE, or a network address). Demo stays available and is labelled. The OBD2TH BT-015 connects to the H-1 over Bluetooth Classic on CAN 11/500 (checked 2026-11-21). BLE devices that do not bond are not discoverable in this build. The H-1 reports no fuel level or fuel rate, so fuel economy comes from fill-ups entered by hand, with fuel type and an optional price. ATF is not implemented.

Maintenance is real and local. Install updates over the existing app to retain data. Use Settings > Maintenance backup to export history, schedules, odometers, fill-ups and car profiles through Android's file picker, including to a USB stick. Restore previews counts and requires confirmation before replacing all maintenance data. On a head unit without Android's file picker, Export and the readings test's `Save results` save to the Download folder instead and name the file on screen, and Import says it cannot choose a file. To try this on the emulator, run `adb shell pm disable-user --user 0 com.android.documentsui`, and `adb shell pm enable com.android.documentsui` to undo it. Keep a backup before uninstalling or factory-resetting the head unit.

See [H-1 setup and arrival-day checks](docs/h1-first-drive.md).

## Femto launcher integration

Install this Goodmiles build and enable **Goodmiles** under **Settings → Panels** in a compatible Femto build. The card shows the live OBD connection and fresh coolant readings. Tap it to open Goodmiles. Demo readings are excluded, and the H-1 ATF reading is left out until it is validated. Goodmiles itself shows it, marked `Unconfirmed`.

Femto reads `content://apincer.android.dashboard.telemetry/v1/snapshot` locally. The provider returns a single row with `connection` (`inactive`, `connecting`, `connected`, or `lost`) and nullable integer `coolant_c` and `atf_c` columns. Goodmiles owns the adapter connection, alerts, and records. Reading the snapshot does not start the OBD service.

## Camping batteries

**Batteries** reads camping batteries that have a JK (Jikong) BMS over Bluetooth: charge, time left, power, voltage, temperature and faults. It sends only the two read requests and never changes a setting. Press **Add battery or fridge** with the JK app closed on the phone, since a battery usually talks to one device at a time; **Pause for the phone app** frees it for 15 minutes. Low charge, heat and BMS faults show over the map while the head unit is on. Femto's Camp screen shows the same batteries until a device is added there. Add each device in only one of the two apps, since it takes one connection.

For a device that is not a JK, **Check** in the search connects once, lists its Bluetooth services and says what it may be. It sends one read request, and only to a device with the layout of an Alpicool or Brass Monkey fridge, to show the temperature and supply voltage. **Add this fridge** then keeps its card on the Batteries screen, asking for its state about every 10 seconds; no command that changes the fridge is in the app. It warns when the fridge is more than 5 °C above its set temperature and has not become cooler for 30 minutes, and when its supply stays under a limit (12.0 V at first, doubled on a 24 V supply) for a minute. That layout follows [BrassMonkeyFridgeMonitor](https://github.com/klightspeed/BrassMonkeyFridgeMonitor).

The time left uses the average current of the last 15 minutes and counts 10 % charge as empty. If the head unit cannot hold every connection at once, the batteries and the fridge are read in turn. The message layout follows [esphome-jk-bms](https://github.com/syssi/esphome-jk-bms) (Apache-2.0), software version 6.0 or newer. `tools/jk_sim.py` simulates two batteries and a fridge for the emulator.

## Build and test

```sh
export JAVA_HOME=$HOME/Library/Java/JavaVirtualMachines/temurin-21.0.12.1/Contents/Home
./gradlew testDebugUnitTest assembleDebug
```

The APK is `app/build/outputs/apk/debug/app-debug.apk`. The unit tests cover the strip status order, the speed warning's timing, the rule that a missing reading shows `--`, never 0, and the Hyundai readings test's command allowlist and restore.

## GitHub releases

Add these repository secrets under **Settings → Secrets and variables → Actions**.

| Secret | Value |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Base64 encoding of your Android signing keystore. On macOS, run `base64 -i goodmiles-release.jks`. |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Signing key alias |
| `ANDROID_KEY_PASSWORD` | Signing key password |

Keep the signing keystore backed up. Android requires the same signing certificate to update an existing installation, including head units running a pilot build.

Raise both `versionCode` and `versionName` in `app/build.gradle`, then push an annotated tag named `v` plus the version name. The workflow stops when the tag and the version name differ, or when the version code is not higher than the latest release. The tag message becomes the notes the app shows.

```sh
git tag -a v0.7.12-pilot -m "What changed, in a sentence or two."
git push origin v0.7.12-pilot
```

The workflow runs the release unit tests, builds and signs the APK, and attaches `Goodmiles.apk` and `goodmiles-update.txt` to the GitHub release for that tag.

### App update

**Settings → App update** reads `goodmiles-update.txt` from the latest release when you press **Check for updates**, and once a day while the dashboard service runs. The file holds the version code and name, the tag, and the size and SHA-256 of the APK, then a blank line and the notes. Goodmiles downloads the APK only when you ask, checks the size, SHA-256, app ID, version code and signing certificate, then asks Android to install it. Android needs **Install unknown apps** allowed for Goodmiles once and asks for confirmation each time. Play Protect or the head unit can still block it.

Only a copy signed with the release key can update from GitHub, so a debug build cannot. Versions before 0.7.11 have no updater and need one install by hand.

## Send to phone

**Connection details → Send to phone** appears once there are test results or recorded rows. It shows a QR code for a small page on the head unit, at `http://<address>:<port>/<random key>/`, where a phone on the same hotspot or Wi-Fi can download the drive log and download or copy the test results. The server runs only while the QR code is on screen, listens only on the local network address, and serves only those two files. It uses plain HTTP, so use a hotspot or Wi-Fi network you trust. A hotspot that keeps its devices apart blocks it; use **Save results** or **Save log** then.

## Emulator

Two emulators are set up at 1280 × 720, landscape, 160 dpi. `H1_Android10` runs Android 10 (API 29), the same version as the head unit. `H1_HeadUnit` runs API 34 and checks that newer Android behaves the same. Run one at a time.

```sh
SDK=$HOME/Library/Android/sdk
$SDK/emulator/emulator -avd H1_Android10 -no-snapshot -no-boot-anim &
$SDK/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk
$SDK/platform-tools/adb shell appops set apincer.android.dashboard SYSTEM_ALERT_WINDOW allow
$SDK/platform-tools/adb shell cmd appops write-settings
```

Builds before 2026-11-19 used the app ID `com.h1.dashboard`, so Android installs this one as a separate app. Run `tools/move_records.sh` before opening the new app to copy the service records and settings across, check Maintenance, then uninstall the old app. Both must be debug builds.

The last line saves the overlay permission to disk. Without it, an emulator reboot soon after can lose the permission, and the strip will not appear after boot.

The head unit runs at 160 dpi with a 1280 × 660 dp layout, so the emulator at 160 dpi (1280 × 648 dp) is a slightly tighter match. Check the layout at another density with `adb shell wm density 240`, and restore it with `adb shell wm density 160`.

## Demo scenarios

Use the `Demo` button in the header, or open a scenario and screen directly:

```sh
adb shell am start -n apincer.android.dashboard/.MainActivity --es scenario CheckEngine --es screen Engine
```

The scenarios are `Parked`, `Driving`, `OverSpeed`, `Climbing`, `Connecting`, `ConnectionLost`, `CheckEngine`, `AtfNotReported` and `FuelDataMissing`. The screens are `Drive`, `Engine`, `Fuel`, `Maint` and `Settings`. Add `--es strip top-right`, `top-left`, `bottom-right` or `bottom-left` to move the dial to that corner, and `--es style wing` or `circle` to choose how it is drawn. The older `top` and `bottom` still work and mean the right-hand corner. Add `--es limit 100` to turn the speed warning on at 100 km/h, or `--es limit off` to turn it off. `OverSpeed` drives at 108 km/h, so with a 100 km/h limit the warning shows after 3 seconds.

`Driving` locks every screen except Drive, as on the road. The `Demo` button stays usable so you can switch back.

`Strip mode` shows a speed dial over the map. Drag it to put it anywhere; it stays there after a restart. Tap it to open the dashboard. Settings has two styles, `Dial and wing` and `Full circle`, and four corners to jump to.

Settings, Screen colours has `Automatic`, `Day` and `Night`. Automatic is light from sunrise to sunset, worked out from the GPS place, or from Bangkok when there is no GPS. It stays on night colours when the clock is known to be wrong. On the emulator, set a place first with `adb emu geo fix 100.5 13.75`, because its default is in California. For screen checks, pass `--es theme Automatic`, `Day` or `Night`.

`Trip & fuel` shows the trip's distance, driving time and average speed, added up from the speed the app shows. Drive shows the same line while moving. Stops do not count in the average. The trip carries on after the ignition is turned off, and a new one starts after 4 hours without driving or with `Reset trip`. Demo drives are not counted.

`Add fill-up` is on Drive while parked, and in `Trip & fuel`. The odometer is suggested from the last entry plus the distance driven with the app since, so check it against the van's dashboard. Key in the baht paid: the litres are worked out from the last price per litre, and can be replaced by the receipt's. An unfinished form comes back after the ignition is switched off, while the app keeps running. `Edit` corrects a saved fill-up, and the van's mileage with it when that was the same reading.

In Maintenance, a bar shows how much of each service interval is used. `Done` saves the service at today's date and the last entered mileage, after asking.

A launcher can start only the strip with the action `apincer.android.dashboard.action.SHOW_STRIP`. If the strip already shows, or Goodmiles may not draw over other apps, the full app opens instead.

The strip hides while the dashboard app is in front, because Drive shows the same readings. It returns when you press `Strip mode` or switch apps.

## OBD simulator

`tools/elm327_sim.py` is a network ELM327 adapter for development. It needs only Python 3. The app connects to it when started with the `obd` extra, shows its readings on every screen, and logs what it decodes once a second under the tag `Obd`. The same choice is in Settings, Connection details.

```sh
python3 tools/elm327_sim.py --ignition-off 8      # CAN; add --kline for K-line, --late 0.1 for slow replies,
                                                  # --intake to report intake air, --parked for 0 km/h
                                                  # --engine-off for 0 rpm with the ignition on
                                                  # --h1 for the H-1's own supported list
adb shell am start -n apincer.android.dashboard/.MainActivity --es obd 10.0.2.2:35000
adb logcat -s Obd:I
```

Stop the simulator to see `Lost`, and start it again to see the app reconnect. The extra is saved like the Settings choice, so the app stays on the adapter after a restart. Pass `--es obd "''"` to return to Demo values.

With `--h1` the simulator also answers the Hyundai readings test (Connection details, shown for a Hyundai vehicle such as the H-1 preset). It honours `ATSH`, `ATCRA` and `ATH1`: with headers on, `0100` lists 7E8 and 7E9; 7E1 `21A0` gets the H-1's own 54-byte reply from the first run on the van, with bytes 40 and 41 rising slowly from 31 C and 33 C, so a later run shows a higher byte 41; 7E1 `21A1` to `21A5` get `7F 21 12`; 7E0 `2101` and `2107`, and 7C6 `22B002` after `ATCRA7CE` get Sorento-shaped multi-frame replies with the value bytes at the Sorento offsets; every other Mode 21 or 22 request gets `NO DATA`. Each Mode 21 or 22 reply takes 0.4 s, so the simulator can be stopped in the middle of a test. A Mode 01 request on any header but 7DF, or with a receive filter set, gets `NO DATA`, so a test that did not restore the normal setup shows as missing readings.

A paired Bluetooth adapter is chosen in Connection details, or with `--es obd 'bt:00:1D:A5:68:98:8B\|OBDII'`, its address and the name to show. The emulator has no Bluetooth, so there the log shows `problem=This head unit has no Bluetooth` and the app keeps retrying without a crash. The Bluetooth link itself is proven only on the head unit with the real adapter.

If the log shows `problem=socket failed: EPERM` after installing over an older build, the new network permission has not reached the running app. A new Bluetooth build can show `Bluetooth access is not allowed` for the same reason. Force-stop did not fix it on the emulator, and uninstalling did. On the head unit, try restarting the unit first and do not uninstall, because uninstalling deletes the service records. A restart is untested as the fix.

## GPS speed

Settings, Speed source, picks the vehicle or GPS. Picking GPS asks for location. The service listens to GPS only while precise location is allowed, and logs each fix under the tag `Gps`: `listening` when it starts, then `speed=54.0 km/h`, or `no speed` for a fix without one. A GPS speed goes to `--` 3 seconds after the last fix.

The emulator sends GPS fixes only when the AVD's `config.ini` has `hw.gps = yes`, and the change takes effect at the next emulator start. Otherwise `adb emu geo` replies `KO: no GPS emulation in this virtual device`. With GPS on, set a speed with `geo fix`. Its last value is the speed in metres per second, not knots as the emulator help says: 15 gives 54 km/h. The emulator repeats the last fix every second, so one command keeps the speed steady.

```sh
adb emu geo fix 100.5 13.75 10 8 15        # longitude latitude altitude satellites speed (m/s)
adb logcat -s Gps:I
```

On an AVD without GPS, `--es gps 54` sets a GPS speed of 54 km/h directly. It goes stale after 3 seconds like a real fix, so send it about once a second. It brings the app to the front, so it cannot test GPS behind another app.

Android 11 and later restrict location for a service that starts at boot. On Android 14 the log then shows `location refused for the foreground service`, and GPS speed stays off until Goodmiles is opened, when the service asks again. That retry comes from reading the code and has not been seen on an emulator. Android 11 to 13 are untested: they may log `listening` and then send no fixes. The strip still shows the vehicle speed. Android 10 allows it.

## Try it on the head unit

1. Copy `app-debug.apk` to a USB stick and open it with the head unit's file manager. Allow installs from that file manager when Android asks.
2. Open `Goodmiles` once. Tap `Open setting` and turn on "Display over other apps".
3. Start Google Maps navigation. Open the dashboard from the strip and press `Strip mode` to go back to the map. Check whether the strip covers map controls. If it does, drag the dial somewhere clear.
4. Open `Settings` and photograph the "About this head unit" panel. Its screen size and density readings set the final layout.
5. Turn the ignition off and on. The strip should come back by itself after the unit starts, without opening the app.

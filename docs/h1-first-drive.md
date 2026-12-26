# Goodmiles on the 2012 Hyundai H-1

Target: Hyundai H-1, 2012, 2.5 diesel, automatic; 9-inch Android 10 head unit. This is a pilot build pending actual adapter and vehicle acceptance.

## Prepare before delivery

1. Install `android/app/build/outputs/apk/debug/app-debug.apk` over the existing Goodmiles app. Do not uninstall to update. If the head unit still uses the older `com.h1.dashboard` app, follow `android/tools/move_records.sh` and verify the copied history before removing anything.
2. In Settings > Vehicle, check the name, Diesel and Automatic. Use “Use 2012 H-1 diesel automatic” to apply those fields to the current profile without replacing its history. Fresh installs already use this profile.
3. In Settings > Maintenance backup, export to a USB stick. Without a file picker on the head unit, Export saves to the Download folder; copy it to the USB stick with the file manager. Import needs the file picker. Keep a second copy elsewhere. Restore replaces all maintenance data only after validation and confirmation; it does not restore adapter pairing or overlay permission.
4. Confirm the odometer and actual service dates/mileage. Intervals are editable suggestions, not a verified schedule for this particular van. Check the owner's manual or workshop before relying on a due reminder.
5. Allow Display over other apps, check the strip over Maps, and drag the dial to a place that leaves the navigation controls (turn banner, Start/OK/Cancel) visible. Turn off ignition and start again to check that the strip returns on this head unit.
6. Use Demo to explore screens. Demo numbers are simulated and do not establish vehicle compatibility.

## When the OBD2TH BT-015 arrives

The model name alone did not establish Bluetooth Classic, BLE or Wi-Fi compatibility. Check the included instructions and actual device identity. The app currently lists paired Bluetooth devices; an unbonded BLE adapter may require additional implementation.

1. Park safely and do setup while stopped. Plug the adapter into the OBD port and start the engine in a ventilated location.
2. Open Settings > Connection details > Bluetooth > Open Bluetooth settings. Pair following the adapter's instructions, return to Goodmiles, then select its name. For a Wi-Fi model, join its network and enter the address and port from its instructions; do not guess them.
3. Check that Status becomes Connected and Protocol is populated. Leave protocol detection automatic; CAN 11/500 is not yet confirmed on this van.
4. Compare RPM, speed at rest and coolant with the instrument panel or a trusted scanner. Missing/unsupported data must show unavailable, never zero or a demo substitute. Adapter voltage is an indication at the OBD adapter, not a calibrated battery measurement. Manifold pressure is absolute pressure, not gauge boost.
5. If connection fails, record adapter label, Bluetooth type/name, protocol and Last problem. If possible, confirm the adapter works with an established OBD app, then close that app fully before retrying Goodmiles: adapters generally accept one app connection at a time.
6. With the engine stopped and restarted, confirm Goodmiles reconnects. Check a full head-unit reboot and a brief Bluetooth disconnect/reconnect. Keep the strip over Maps for a sustained trial, looking for stale or missing readings.
7. Only after parked checks pass, have a passenger observe a short drive. Verify speed agrees reasonably with the vehicle, screens lock while moving, the strip remains legible, and there are no repeated reconnects. Settings includes a speed warning that is separate from the vehicle's own instruments. Have the passenger compare the strip speed with the speedometer at a steady speed twice: once with Settings > Speed source on `Vehicle`, and once on `GPS`. Settings is locked while moving, so stop safely to switch the source. The first time GPS is chosen, Goodmiles asks for location access; allow it. Note both differences, since the speedometer usually reads a little high.

8. The adapter is reported as Bluetooth Classic, and it sleeps 30 minutes after the car stops. Park for more than 30 minutes, then start the van without touching the adapter: Goodmiles should connect within about 15 seconds. If it connects only after unplugging and replugging, the adapter does not wake by itself. For the first few nights, compare the battery voltage on the camper's battery monitor at evening and next morning, with the adapter left plugged in; unplug it before longer stops until the drop is known.

9. Hyundai readings test, for ATF temperature and other H-1 readings. Parked with the engine running for both runs, open Settings > Connection details and press `Run test` under Hyundai readings test, once soon after a cold start and once straight after a drive of at least 20 minutes. If the screen says `Engine is off`, start the engine and run it again: the first run was made with the engine off. Each run takes up to about 41 seconds; normal readings pause meanwhile and come back by themselves. After each run, read the `Gearbox 21A0` line at the top of the replies box and note its two byte values: byte 41 rising between the cold and the warm run points to the gearbox temperature. After both runs, press `Save results` once, choose the USB stick in the file picker and keep the suggested name; the file holds every run kept so far, so no photos are needed. If the head unit has no file picker, Goodmiles saves the file to the Download folder instead and names it on screen; copy it to the USB stick with the head unit's file manager. The test only reads; it never clears codes or changes anything in the van.

## Round 3, one drive with the recorder (0.7.7)

Replaces the cold and warm test runs. One ordinary drive of at least 20 minutes, starting cold, with a long climb if the route has one. 0.7.7 no longer shows Cabin and Outside, records manifold pressure too, and puts Engine load on Drive.

1. Install 0.7.7 over the existing app.
2. Parked, open Settings > Connection details and choose `On` under `Record gearbox data`. The choice stays on after every ignition.
3. Drive as usual, with a mix of town and open road. Nothing needs touching while driving. The speed on the strip and on Drive is now on the right.
4. Back home, parked, open Connection details: `N rows recorded` should be about 6 a minute of driving. Press `Save log` and copy the file to the USB stick, or note the Download folder name on screen.
5. Say whether the speed on the right looked right, whether it ever showed `--` for a moment while driving, and whether `↑ Rising` appeared beside Coolant or ATF, and where (a climb, traffic, or never).

## Round 2, parked (0.7.5)

For a day without a drive. About 30 to 40 minutes, in P with the parking brake on.

1. Install 0.7.5 over the existing app.
2. Start the engine cold and run the readings test straight away (run 2). Note both values on the `Gearbox 21A0` line at the top. Byte 40 is not coolant: it read 38 C with coolant at 66 C on 2026-12-23.
3. While the engine idles for about 20 minutes, check the strip over Maps navigation (turn banner, route preview `Start` button, any dialog) and, in Settings > Speed source, pick GPS, allow location and read the `Now:` line, then pick the source you prefer.
4. Once the coolant gauge sits at its normal position, run the test again (run 3). Byte 41 rising by even 5 to 15 C at idle supports it being ATF. Optional: one more run with the selector in N.
5. Press `Save results` once and copy the file to the USB stick.
6. Turn the engine off and leave the adapter plugged in for more than 30 minutes. Start the van without touching the adapter and note how long Goodmiles takes to connect.

The speed comparison, the speed warning chime and the after-drive run wait for a drive.

## Acceptance record

- Adapter exact label / transport: shows in Bluetooth as `OBDII` (F8:02:C9:8F:16:B6), Bluetooth Classic; connected 2026-11-21 17:21. Two other paired devices (00:87:61:E5:25:17, 04:29:2E:EE:DA:EC) failed with "read failed, socket might closed or timeout", as expected for devices that are not the adapter.
- Wakes by itself after more than 30 minutes parked (yes / needs replug):
- Overnight battery voltage, evening and morning, adapter plugged in:
- Van protocol shown: AUTO, ISO 15765-4 (CAN 11/500), matching the ATBS support list.
- Reported readings / unavailable readings: 2026-11-21 photos show speed 0 km/h, RPM 0, coolant 83 °C, intake air 42 °C, adapter voltage 12.7 V, manifold pressure 99 kPa, engine load 100 %, check engine lamp off with 0 stored codes. Not reported by this vehicle: none of the polled PIDs; ATF is not reported (no generic PID). The owner confirmed the engine was stopped with the ignition on, so RPM 0, 12.7 V and 100 % load are the expected engine-off values. Engine running, parked, 2026-11-21 18:44 to 18:47 (round 2 photos): 792 rpm, coolant 69 °C and warming, intake air 38 °C, 13.8 V, manifold pressure 101 kPa, engine load 33 %, lamp off, 0 stored codes. Supported by this vehicle: 01, 04, 05, 0B, 0C, 0D, 0F, 10, 11, 1C, 1F, 21, 23, 2C, 2D, 30, 31, 33, 41, 42, 46, 49. The van does not report fuel level (2F), total distance (A6) or fuel rate (5E); fuel economy inputs show airflow (10) only, which does not give fuel used on a diesel. It does report outside air temperature (46).
- Parked comparison completed:
- Bluetooth interruption and reconnect:
- Ignition cycle / full head-unit boot:
- Maps overlay sustained trial: the strip shows live speed, coolant and OK over the launcher home screen (2026-11-21); on 2026-11-21 18:47 it also showed 0 km/h and coolant 69 °C over Maps navigation; a sustained run while driving is still to do.
- Maintenance export and restore verified:
- Hyundai readings test, cold and after a drive (results file with the `Gearbox 21A0` line of each run; does 7E9 answer `0100`?):
- Remaining problems:

## Current limits

- Standard engine OBD readings and stored codes only; no code clearing, coding, actuators, ABS or airbag diagnostics.
- The Engine screen shows ECU supply voltage (PID `0142`, V) and fuel rail gauge pressure (PID `0123`, MPa) when the ECU advertises them. Check both live readings on the H-1. The battery-at-OBD-socket reading still comes from the adapter.
- The public 2007–2013 H-1 TQ profile lists ATF temperature. The i30/Elantra definition uses `7E1 / 21A0` and subtracts 40 from the first data byte. That byte is `FF` in the cold H-1 capture, which would decode to 215 °C. Capture the Goodmiles gearbox data alongside a Hyundai-capable scan tool's ATF reading at cold start and at several points during warm-up to validate the H-1's payload offset and conversion before enabling a dashboard value or warning. Oil temperature is not implemented. [H-1 profile](https://obdlens.com/vehicles/profiles/legacy-0438-hyundai-07f1898004/), [i30/Elantra ATF definition](https://obd2australia.com.au/auto-transmission-temperature-pids/#HYUNDAI)
- Fuel economy and external temperature probes are not implemented. No diesel fuel-use estimate is inferred from engine load or a petrol formula.
- The adapter is reported to sleep 30 minutes after the car stops, but its sleep current and wake-up on engine start are not verified. Unplug it before longer stops until step 8 shows the overnight drain.
- Actual BT-015/H-1 transport, ECU replies, update rate and head-unit Bluetooth access remain untested until delivery.

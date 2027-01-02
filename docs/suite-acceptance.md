# Goodmiles suite acceptance checks

Use the same build set on the head unit and phone. Record all three revisions, Android versions, screen sizes, adapter and sensor models, and the start and end times. Mark each row passed, failed or untested with the evidence path. The durations and counts below are proposed test targets. Physical vehicle checks are pending.

## Repeatable screen checks

Use Python 3 with Pillow 9.1 or later and Android platform tools. Run from the Goodmiles Android project root. Set `HEAD_UNIT` and `PHONE` to serials listed by `adb devices`. Set `ADB` to the adb executable if needed. Use a test profile with no private locations, notifications or vehicle data. Keep captures local.

Bring the named screen to the foreground before each command and dismiss any system prompt. These examples use English.

1. Open Goodmiles in demo mode and view the connection details.

   ```sh
   python3 tools/check_suite_screen.py drive --serial "$HEAD_UNIT" --output drive-demo.png --expect 'Demo values. No vehicle link.' --reject 'Vehicle connected'
   ```

2. Open the Cabin dashboard with location denied and the map panel visible.

   ```sh
   python3 tools/check_suite_screen.py cabin --serial "$HEAD_UNIT" --output cabin-denied.png --expect 'Map unavailable' --expect 'Allow access'
   ```

3. Open Roam with no sensors configured and the Today summary visible. An unpaired test profile can log a fuel entry offline to show Today.

   ```sh
   python3 tools/check_suite_screen.py phone --serial "$PHONE" --output phone-today.png --expect 'No sensors configured'
   ```

The tool matches exact visible text or accessibility labels. It returns a nonzero status for missing or forbidden labels and refuses to overwrite evidence. For a repeat capture use a new output path and add, for example, `--baseline cabin-denied.png --max-change 0.5`. This allows 0.5% of pixels to differ by at least 25 in any RGB channel after resizing. Match density, locale, theme and content. Review clock, map and artwork changes manually.

Check day and night themes in English and Thai on the actual displays. Look for clipped units, overlapping controls, unreadable text, ambiguous disabled states and actions hidden behind the keyboard. Deny location on first launch and restart. The dashboard must open without another prompt. Use Allow access on the map to retry. After a second denial check that the settings shortcut can be dismissed. Grant location through System settings and return. Verify a location fix activates the map without granting calendar access. Check map loading separately with and without a network.

## Cold startup

Use a disposable test profile while parked. Complete the first-run permission prompts first. Each sample force-stops the selected app, interrupting playback, services and unsaved edits. Keep monitoring off during this check.

```sh
python3 tools/measure_suite_startup.py drive --serial "$HEAD_UNIT" --allow-force-stop --runs 20 --memory
python3 tools/measure_suite_startup.py cabin --serial "$HEAD_UNIT" --allow-force-stop --runs 20 --memory
python3 tools/measure_suite_startup.py phone --serial "$PHONE" --allow-force-stop --runs 20 --memory
```

The proposed initial target is a 95th percentile of 3,000 ms or less for each app. Save the JSON samples with the device and revision. The check rejects redirected launches, warm starts and devices that cannot confirm a cold start. Android's TotalTime measures the initial draw. Time to usable controls, map data, audio and live readings needs separate observation.

The optional `--memory` flag samples total process PSS in KiB three seconds after each launch. Close Cabin before testing Goodmiles in isolation. A running Cabin can start the Goodmiles provider before the launch measurement.

## Local results on 2027-01-01

Android 14 emulators, 20 confirmed cold launches per app. Goodmiles and Cabin ran at 1280 × 720 and Companion at 1080 × 2160. These samples measure initial draw and early memory use. They cannot establish long-term memory stability or performance on the van hardware.

| Local build and base revision | Median draw | P95 draw | Median PSS |
|---|---:|---:|---:|
| Goodmiles debug on 3647ab3 | 614.5 ms | 1,017 ms | 69.7 MiB |
| Cabin stable debug on a3a609ed | 1,003 ms | 1,119 ms | 138.5 MiB |
| Companion 2.0.0 signed release on 0908a37 | 305.5 ms | 428 ms | 45.6 MiB |

- **Goodmiles** passed 326 tests including a simulated 14-minute session with three prolonged adapter outages. The daylight gauge ring contrast against white increased from 1.51 to 3.09.
- **Cabin** passed 5,006 unit tests with seven skipped. Coverage includes 18 label contrast cases, offline wake and a player change during delayed discovery. With location denied, the emulator completed Camp → Sleep → Blackout → wake → Sleep → Camp → Drive. The local build used the cached web map. Three of 51 image comparisons differed on Camp device and sensor screens. The same differences occurred with the original labels. Recheck on Linux before updating reference images.
- **Player switching** passed on a locally signed Cabin stable release build. After a cold restart with each source selected, the dock opened YouTube Music or MusicMate server discovery as expected. No music server was available to test sound, buffering or artwork.
- **Companion** passed 56 unit tests. A USB export from a debuggable 1.9.0 installation restored into an empty, separately installed Companion 2. A signed upgrade from build 19999 to 20000 preserved all six test documents and two preferences, verified by re-export. The final form showed the restored 34.5 THB/L price and a pending 38.6 L fill-up. Pairing must be set up again after migration. Missing signing credentials and a mismatched certificate both blocked packaging.

The physical rows below remain open. Include daylight glare and night dimming, real OBD recovery and iPad renderer discovery in the parked checks. Keep the original Companion installation until records have been verified on the phone.

## Recovery walkthrough

| App | Test and expected result |
| --- | --- |
| Goodmiles | Use a test adapter or the parked simulator. Disconnect, confirm stale gauges clear and open Connection details while parked. Retry now should skip the countdown. Save reports during a failure and after reconnecting. Check the counts, failure stage and sample age in Downloads. Exclude device addresses, raw adapter replies, locations and fault codes. |
| Cabin | Note screen brightness and the keep-awake setting. From the dock open Camp, then Sleep, Blackout, tap to wake, Camp and Drive. Verify both display settings return to their original values. Check Battery and Van level remain accessible. No relay should switch during a mode change. |
| MusicMate | Play two tracks sharing an album URL on a test server. Confirm the successful cover is reused, a failed thumbnail can recover, and different albums show the correct image. Repeat after the ten-minute cache lifetime. Record time to first sound and buffering separately. |
| Roam | On a disposable install save two generations of a trip queue. Simulate an unreadable current file and restart. Expect a recovery notice, the previous generation and one link to App status. Copy status and check for document names and pending counts only, without trip details or pairing addresses. Check failed writes stay visible until retry succeeds. Recovery copies are local and disappear when app data is cleared. |

Record the [H1 first release check](van-test-log.md#h1-first-release-check) for each candidate before the longer endurance runs. Keep incomplete checks marked untested or blocked.

## Vehicle and endurance checks

Perform setup and fault injection while parked or on a bench. Use a passenger to record observations during a drive. Use a disposable test profile for storage faults and upgrades. Back up records before testing.

| Scenario | Pass criteria |
| --- | --- |
| 100 ignition or equivalent bench power cycles | Cabin starts reliably. Goodmiles shows waiting while the ECU sleeps, clears disconnected readings and resumes fresh values. Demo never appears as a live connection. Record time to first valid reading and any manual recovery. |
| 8 hours of driving and music | Check MusicMate and YouTube Music switching, cover art, source labels and controller discovery. Interrupt Wi-Fi during playback. Only the current track may resume. Pause or switch sources during retry and confirm silence from the old player. Record dropouts, freezes and restarts. |
| 50 Bluetooth interruptions | Toggle Bluetooth and take sensors out of range. Check that old readings lose live status and scanning recovers without duplicate subscriptions. Verify permission denial and restoration. |
| 12 hours of overnight monitoring | Lock the phone. Trigger a controlled test alert, disconnect a sensor, and verify notification delivery, timestamps and recovery. A missing sensor must never appear healthy. |
| 72 hours offline | Log identifiable fill-ups, trips and service entries. Restart both apps, restore the connection, interrupt an acknowledgement and retry. Compare identifiers, counts and totals on both devices. Each accepted record must appear once. |
| Upgrade and resource pressure | Upgrade the previous signed build in place with unsynced records. Confirm settings, pairing and queue survive. Simulate low memory and a failed write. Confirm the last saved record survives, the failure stays visible, and retry persists the edit after space is freed. Unsaved edits in memory can be lost on process exit. |

Record crashes, unresponsive screens, silent data loss, missed alerts and misleading live readings as release blockers. Reproduce each failure on a parked vehicle or bench and repeat the affected row after the fix.

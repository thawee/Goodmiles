# Goodmiles seven-day van test log

Copy this file for each set of builds. Keep the filled copy and evidence private. Record **Pass**, **Fail**, **Blocked** or **Untested** for each check. A blank field means untested. Seven days is a suggested schedule. Keep testing if the totals take longer.

## Before the first drive

| Record | Value |
| --- | --- |
| Dates, tester and vehicle | |
| Head unit, Android version and screen size | |
| Phone, Android version and iPad controller | |
| Goodmiles version, revision and APK checksum | |
| Cabin version, revision and APK checksum | |
| Roam version, revision and APK checksum | |
| OBD adapter, MusicMate server and installed sensors | |
| Private backup location and last working versions | |

- [ ] Verify the installed versions and checksums against the intended builds. A test on an older release only covers that release. Record any build change and rerun affected checks.
- [ ] Export the Goodmiles maintenance records. If moving from Companion 1.x, follow the [migration guide](https://github.com/thawee/goodmiles-roam/blob/main/README.md#moving-from-companion-1x). Keep 1.x installed, restore into a fresh Roam installation before pairing, compare records and settings, then pair. Use only one copy to sync.
- [ ] Before changing versions, record trip stops ___, waiting entries ___, fuel litres ___, total cost ___ and diesel price ___. After migration record the same five values ___. Investigate any difference before syncing.
- [ ] Use a disposable profile for synthetic entries, failed writes and interrupted upgrades. Keep real records intact. Set up and interrupt connections while parked. A passenger records observations during driving.

## Capture evidence while parked

Save one baseline before testing, another when something goes wrong and a third after recovery. Write the day, local time and build next to each file. Copy counters before restarting an app because a restart can clear them.

- In **Cabin → Settings → System → Diagnostics**, refresh and tap the copy icon beside **System health**. The full **Copy report** includes logs and device details. Use the smaller report for the pilot. MusicMate stalls count interruptions after playback starts. Record audible skips, slow starts, missing artwork and controller failures separately.
- In **Goodmiles → Connection details**, select a real Bluetooth or Wi-Fi source and tap **Save report**. Find the text file in Downloads. Compare completed reconnects and recovery time with your ignition stopwatch. The activity timer excludes the period before Android opens the screen.
- In **Roam → App status**, choose **Copy status** or **Share report**. Check pending counts before going offline and after reconnecting. Refresh Cabin within a minute of a successful phone poll to compare the counts. With no recent report, check the phone directly.

Treat missing samples as unknown. A zero count covers only the period and events the app could observe. The three startup timers measure different parts of startup. Use the same external launch test for comparisons.

## H1 first release check

Use one set of builds for this check. Record times, counts and report filenames in the last column. Complete all six rows before calling the H1 pilot a pass. These results can count toward the longer endurance targets below. A parked check on an earlier release does not cover this build.

| Check | What must happen | Result and evidence |
| --- | --- | --- |
| 10 normal ignition cycles | Cabin opens each time. Goodmiles waits for a sleeping ECU, clears old readings and resumes live OBD data without a manual restart. Record the slowest time to the first valid reading. | Untested · ___/10 |
| 4 hours on the road | A passenger checks that the position marker follows the van, data stay current and the dashboard remains responsive. Record any freeze, crash or restart. | Untested · ___ h |
| 2 hours of continuous MusicMate playback | Use a stable local connection. Record time to first sound, audible gaps and the change in the stall counter. Require zero unplanned interruptions. Check cover art and controller discovery separately. | Untested · ___ h, ___ gaps |
| 24 hours in Camp | On a suitably powered parked setup, record start and end times, wake the screen and return to Drive. Check display settings, sensor freshness and unchanged lighting. Record unexpected restarts or missed alerts. | Untested · ___ h |
| Connection loss and recovery | Run each interruption below separately while parked. Record recovery time and any manual steps. | Untested · ___/4 |
| In-place upgrades | Back up first. Install each matching signed update over its previous version without clearing data. Compare the five values above, settings, pairing, saved stops and maintenance records. Require no loss or duplication. | Untested · ___/3 apps |

### Parked recovery checks

- [ ] **Internet** · Keep the local network up. Take the phone offline, edit a trip and reconnect. Edit the same trip again during a sync. Verify the newer edit survives, pending work clears after the next sync and Cabin receives the latest plan once.
- [ ] **GPS** · Turn location off and check that the dock stops reporting a fix. Turn it on. Only a new GPS reading should restore the fix. Check that the marker moves again.
- [ ] **Bluetooth** · Disconnect and reconnect a paired test device. Check that stale readings lose live status and the connection recovers without duplicate updates.
- [ ] **OBD** · Interrupt the adapter link independently of the Bluetooth toggle. Verify stale readings disappear and live values return without restarting Goodmiles. Save both connection reports.

Separately, interrupt the MusicMate hotspot during a track. Restore it promptly and verify the same track recovers. Repeat with Pause and then with a switch to YouTube Music during the interruption. MusicMate must stay silent in both cases. Keep deliberate interruptions outside the two-hour playback run.

## Daily checks

| Day | What to do and what must happen | Result and evidence |
| --- | --- | --- |
| 1 · Wake and reconnect | After more than 30 minutes parked, start normally without touching the adapter. Record time from ignition to Cabin controls ___ s and from Goodmiles opening to fresh RPM ___ s. The [H-1 guide](h1-first-drive.md) suggests about 15 s for reconnect. Record any manual intervention. Repeat after a full head-unit reboot. Confirm disconnected readings clear and demo data never appear live. | |
| 2 · Audio | While parked, switch MusicMate → YouTube Music → MusicMate. After each restart the dock must open the chosen source. Check correct art on two albums and iPad discovery under the saved Cabin nickname. Record time to first sound ___ s and stalls ___. Interrupt Wi-Fi, switch players during recovery and confirm the old source stays silent. | |
| 3 · Offline start | Disconnect the phone from Cabin at ___ on ___. Keep it disconnected for 72 continuous hours. Save identifiable test fill-ups, service entries and trips. Record their IDs or unique labels and totals. Restart the apps and verify the queue survives. | |
| 4 · Camp and display | Keep the phone offline. Check glare and night readability. Run Drive → Camp → Sleep → Blackout → wake → Camp → Drive. Brightness and keep-awake settings must return to their prior values. No lighting relay should change state. | |
| 5 · Connection loss | Keep the phone offline. With the van parked, interrupt the head unit's OBD connection. Save Goodmiles connection reports during failure and recovery. Check stale values clear, then fresh data return without restarting the app. | |
| 6 · Sync and overnight | After 72 hours, reconnect at ___ on ___. Interrupt one sync acknowledgement and retry on the test profile. Compare each record and total on both devices. Every accepted entry must appear exactly once. Then start a separate 12-hour watch with the phone locked. Record a controlled alert and sensor dropout, including delivery time and recovery. | |
| 7 · Review | Check the overnight report. With installed sensors, test Bluetooth loss, permission denial and recovery. Missing readings must lose live status. On a disposable profile check signed upgrades, low memory and failed writes using the [acceptance procedure](suite-acceptance.md#vehicle-and-endurance-checks). Repeat failed checks after fixes. | |

## Totals across sessions

| Proposed acceptance target | Actual | Failures and evidence |
| --- | --- | --- |
| 100 normal ignition or equivalent bench cycles | ___ van + ___ bench | |
| 8 hours of driving with music | ___ h | |
| 50 Bluetooth interruptions with recovery | ___ | |
| 72 continuous hours offline, then exact reconciliation | ___ h | |
| 12 hours overnight with verified alert delivery | ___ h | |

Count ordinary starts and equivalent bench cycles separately. Continue over later trips if needed. Record unavailable hardware as blocked. Keep battery readings, lighting control and alerts outside the verified feature list until each has been tested with its actual hardware.

## Failure record and decision

| Time and build | Steps and connection state | Expected and observed | Evidence | Fix and retest result |
| --- | --- | --- | --- | --- |
| | | | | |

Hold rollout for a crash, freeze, lost or duplicated record, missed alert, stale reading presented as live, unexpected relay action or playback resuming against the user's choice. Preserve the records and failure evidence. Reproduce while parked, retest the affected scenario on the fixed build and record the outcome. Redact pairing links, addresses and locations from shared evidence.

- [ ] The intended release artifacts and update path were verified, including the Roam signing certificate and a data-preserving upgrade.
- [ ] All checks and totals for the features being released have evidence. Any unverified features are explicitly excluded.
- [ ] No release blocker remains open. The tested builds match the proposed release.

- Decision **Hold / Limited pilot / Ready for tested use** ___
- Reviewer and date ___
- Excluded features and remaining checks ___

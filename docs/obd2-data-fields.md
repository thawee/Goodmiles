# Goodmiles OBD-II data fields

Use **Settings → Vehicle → Diagnostics profile** while parked. Select **Generic OBD-II** if the engine or model generation is uncertain. Adding a vehicle starts with Generic. The existing H-1 preset retains its own profile. Each vehicle keeps its own tank capacity, fuel type, gearbox, protocol cache and diagnostic settings.

**Settings → Vehicle connection → Connection details** shows the profile, protocol, scan status, supported PID numbers and active experimental requests. **Engine → More sensors** appears when the scan advertises extra readings or the selected profile enables experimental requests. A dash means no fresh value. A valid zero remains zero.

## Standard readings

Goodmiles asks for the 0100 bitmap at connection and follows advertised ranges from 0120 through 01E0. It merges responses across controllers. If the first bitmap is unreadable it retries. A missing later bitmap leaves the scan incomplete. Only advertised Mode 01 fields are polled. The car can list PIDs for which Goodmiles has no decoder.

A and B are the first two data bytes after the echoed service and PID. AB means 256 × A + B. Timing is the target interval / maximum sample age in seconds. Adapter speed, failures and backoff affect actual timing. Cabin column names refer to the read-only snapshot provider. A column does not guarantee a visible Cabin widget.

| Field | Request | Conversion | Timing | Goodmiles view | Cabin column |
|---|---|---|---|---|---|
| Vehicle speed | 010D | A km/h | 0.25 / 3 | Drive, speed source | speed_kmh |
| Engine speed | 010C | AB / 4 rpm | 0.25 / 3 | Drive | rpm |
| Coolant | 0105 | A − 40 °C | 1 / 5 | Drive | coolant_c |
| Engine load | 0104 | A × 100 / 255 % | 2 / 10 | Drive, Engine | load_pct |
| Manifold absolute pressure | 010B | A kPa | 2 / 10 | Engine | Used for boost |
| Intake air | 010F | A − 40 °C | 2 / 10 | Engine | intake_c |
| Barometric pressure | 0133 | A kPa | 10 / 60 | Engine | Used for boost |
| Ambient air | 0146 | A − 40 °C | 10 / 60 | Engine | — |
| ECU supply | 0142 | AB / 1000 V | 5 / 10 | Engine | — |
| Fuel rail gauge pressure | 0123 | AB / 100 MPa | 2 / 10 | Engine | fuel_rail_mpa |
| Engine oil temperature | 015C | A − 40 °C | 10 / 30 | More sensors | oil_temp_c |
| Fuel level | 012F | A × 100 / 255 % | 10 / 60 | More sensors | fuel_level_pct |
| Fuel rate | 015E | AB / 20 L/h | 2 / 10 | More sensors | fuel_rate_lph |
| Mass air flow | 0110 | AB / 100 g/s | 2 / 10 | More sensors | maf_gps |
| Check engine lamp | 0101 | Bit 7 of A from any responder | 60 / 180 | Engine | mil_on |
| Stored trouble codes | 03 | Decoded DTC list | 60 / see below | Engine | dtc_codes |
| Voltage at adapter | ATRV | Adapter text in V | 5 / 10 | Drive, Engine | battery_v |

Mode 03 and ATRV are independent of Mode 01 discovery. The Engine screen shows the last successful stored-code list while lamp data is fresh. The displayed count comes from that list. Cabin's mil_on also flags a nonempty code list. Goodmiles never clears codes or changes ECU configuration.

## Manufacturer readings

The H-1 automatic profile retains its existing **Unconfirmed** reading on 11-bit CAN. It requests 21A0 at 7E1 every 10 seconds, expires after 30 seconds and accepts only a 54-byte response beginning 61 A0. Byte 41 (zero-based, including the echo) minus 40 gives the candidate temperature in °C. The parked Hyundai test and optional recorder are restricted to this profile with an automatic gearbox. [H-1 validation checklist](https://github.com/thawee/Goodmiles/blob/fcfb39ab73adbb90d08e42682044d4c0a98c6dd3/docs/h1-first-drive.md).

The following **experimental** reads are off by default and require diesel and ELM protocol 6 (11-bit CAN at 500 kbit/s). Confirm the exact variant yourself before turning them on. Goodmiles cannot detect the model year, engine code or ECU software automatically. Changing profile, fuel or gearbox disables the switch. Profile changes reconnect the adapter. If the screen returns to Drive, wait for five seconds of fresh zero speed before reopening Settings. The switch applies to this car only and is included in backups.

| Select only for this variant | Header | Request | Candidate | Calculation | Timing |
|---|---|---|---|---|---|
| Toyota Hilux Revo / Fortuner, GD 2016–20 automatic | 7E0 | 2182 | ATF °C | A − 40 | 10 / 30 |
| Same Toyota GD, manual or automatic | 7E0 | 2138 | DPF soot % | third data byte × 2 | 10 / 60 |
| Isuzu D-Max / MU-X 2008–20 automatic | 7E2 | 221940 | ATF °C | A − 40 | 10 / 30 |
| Isuzu D-Max / MU-X RG/RJ 2021+ automatic | 7E1 | 221E1C | ATF °C | AB × 0.063 | 10 / 30 |
| Ford Ranger PX2/PX3 automatic | 7E0 | 221E1C | ATF °C | signed 16-bit AB / 16 | 10 / 30 |
| Same Ranger | 7E0 | 225A7A | Forward gear | A, 1–10 | 2 / 10 |
| Mitsubishi Triton / Pajero Sport MQ/MR 4N15 automatic | 7E0 | 2122 | ATF °C | A − 4 | 10 / 30 |

Staria uses standard readings. Leave experimental reads off for Everest and any variant outside this table. A shared family name does not confirm compatibility. The app checks the positive service and identifier echo, required bytes and value range. These checks cannot prove the meaning of a byte. Experimental fields stay out of alerts, range calculations and Cabin. Cabin's atf_c remains null, including for H-1.

## Derived and separate data

- Boost (boost_kpa) is manifold pressure minus barometric pressure. If barometric pressure is unsupported, Engine shows manifold pressure alone. Altitude is a rough estimate from barometric pressure.
- Drive may display GPS speed depending on settings. The provider supplies vehicle speed. Logged fuel economy and range still use fill-ups, odometer and tank size. Sensor fuel level and fuel rate are displayed separately.
- ATRV and ECU voltage cannot measure battery state of charge. The 12 V house bank and 24 V air-conditioning bank need separate monitors. Odometer entries, service dates and vehicle papers are also separate from OBD.

## Verification

1. While parked, check the selected vehicle and protocol. Compare the supported list with a known scan tool. Reconnect after an incomplete scan.
2. Compare cold and warm values against a trusted scanner on the same ECU. Record model year, engine, gearbox, request, raw response and reference value. Keep an unverified variant disabled.
3. Check loss of connection and switch vehicles. Old values must disappear. Confirm an unsupported field never becomes a fabricated zero.

For a local Android emulator, run the simulator from the android directory and start the debug app in another terminal.

```sh
python3 tools/elm327_sim.py --parked --extra-sensors
adb shell am start -n apincer.android.dashboard/.MainActivity --es obd 10.0.2.2:35000
```

The fixture reports 87 °C oil, 60% fuel, 1.2 L/h and 12.5 g/s. This verifies the software path only. The new manufacturer formulas have synthetic tests and still need physical vehicle comparisons.

## Sources and implementation

- [Standard PID reference](https://www.csselectronics.com/pages/obd2-pid-table-on-board-diagnostics-j1979) and the app's [actual decoder](../app/src/main/java/apincer/android/dashboard/obd/Replies.kt), [timing](../app/src/main/java/apincer/android/dashboard/obd/Signals.kt) and [profile definitions](../app/src/main/java/apincer/android/dashboard/obd/Enhanced.kt).
- Community candidates reviewed in [Drunkatz/OBD-tuning at 4fd38cc](https://github.com/Drunkatz/OBD-tuning/tree/4fd38cc5a7e560b4eadc43db7aef5c24e056bc7a). The collection credits Community / OBD2 Australia for the non-OBDb candidate records. No tuning program or bulk catalog is bundled.
- The Ranger transmission temperature definition RANGER_TOT is adapted from [OBDb Ford Ranger contributors](https://github.com/OBDb/Ford-Ranger) via that collection. The adapted definition is shared under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). Changes include Kotlin signed-word decoding, narrower applicability, polling interval and rejection of invalid samples.

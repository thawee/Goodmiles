<div align="center">

# Goodmiles

**Your campervan's live OBD2 dashboard, fuel-range computer, and service logbook for Android head units.**

[![Download latest APK](https://img.shields.io/badge/Download-Latest_APK-2a5db0?logo=android&logoColor=white)](https://github.com/thawee/Goodmiles/releases/latest) [![User Guide](https://img.shields.io/badge/Read-User_Guide-0f766e)](docs/user-guide/README.md) [![Hardware & Tech](https://img.shields.io/badge/Hardware_%26_Tech-TECHNICAL.md-475569)](TECHNICAL.md) [![Android 10+](https://img.shields.io/badge/Android-10%2B_(API_29)-3DDC84?logo=android&logoColor=white)](TECHNICAL.md#hardware--component-requirements)

*Part of the **Goodmiles Campervan Suite** — built to pair seamlessly with [**Goodmiles Cabin**](https://github.com/thawee/goodmiles-cabin).*

</div>

---

[![What Goodmiles does: live readings, a dial over the map, warnings, fuel use, trips and service reminders](docs/infographic/goodmiles-features.png)](docs/user-guide/README.md)

---

## Why drivers and campervan owners use Goodmiles

Long climbs, loaded vans, and older diesel automatic transmissions do not forgive overheating or missed service intervals. **Goodmiles** turns your Android head unit into a calm, glanceable engine monitor that stays out of your way while you navigate — and speaks up only when something actually needs attention.

- **Glanceable Drive screen & floating speed dial.** Watch speed, coolant temperature, gearbox oil temperature (ATF), RPM, battery voltage, engine load, and fuel economy in large, high-contrast numerals designed for head-unit viewing distances. Leave the app in **Strip mode** to keep a draggable mini-dial over Google Maps or video — and let it **auto-hide over Goodmiles Cabin** where the home card already shows your live status.
- **Smart warnings without false alarms.** Set your own limits for speed, RPM, coolant, ATF, and charging voltage. Short peaks are filtered out (3–30 s hold times) so you only hear the chime when a reading truly stays out of bounds.
- **Built for real climbs and road trips.** Check read-only **Engine** details (boost/manifold pressure, intake vs. outside air, ECU voltage, fuel rail pressure, and stored codes) even while moving — with **offline plain-English OBD2 & Hyundai diesel fault code explanations** and roadside advice when you have no mobile signal.
- **Fuel economy & estimated range — even on vans without fuel-level PIDs.** Key in the baht you paid at the pump (with a quick **Clear** key); Goodmiles computes litres, tracks real **km/L** between full tanks, and shows **estimated remaining range** from your configured tank size. The dashboard and Cabin use the same calculation. Log today’s odometer and a full tank to see it. A partial fill hides the estimate until the next full tank. Measured fuel economy is required.
- **Service logbook & Pre-trip checklist.** Progress bars count down every oil, filter, brake, and fluid interval by distance or time — whichever comes first — with a built-in **2012 Hyundai H-1 2.5 diesel automatic** preset. Tick off tyres, oil, coolant, brake fluid, and belts before a big weekend trip.
- **Private, local, and easy to back up.** No account, no cloud lock-in, no ads. Export all vehicles, schedules, services, and fill-ups to a JSON file on a USB stick, and check for signed GitHub releases right from **Settings → App update**.

---

## Real screenshots

<table>
  <tr>
    <td align="center" width="50%">
      <img src="docs/user-guide/img/day.png" alt="Goodmiles Drive screen by day" width="100%" /><br/>
      <b>Drive screen (Day)</b> — Speed, coolant, ATF, RPM, battery, economy, and load
    </td>
    <td align="center" width="50%">
      <img src="docs/user-guide/img/engine.png" alt="Goodmiles Engine screen with stored codes" width="100%" /><br/>
      <b>Engine &amp; offline DTC guide</b> — Boost, temps, fault lamp, and roadside advice
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/user-guide/img/map-w1.png" alt="Light floating dial with wing over map" width="49%" />
      <img src="docs/user-guide/img/map-b2.png" alt="Dark circular floating dial over map" width="49%" /><br/>
      <b>Floating mini-dial over Maps</b> — Auto day/night colours, draggable to any corner
    </td>
    <td align="center" width="50%">
      <img src="docs/user-guide/img/fillup.png" alt="Goodmiles Add fill-up keypad" width="100%" /><br/>
      <b>Fast pump fill-up</b> — Type baht paid, verify litres, track km/L and tank range
    </td>
  </tr>
  <tr>
    <td align="center" width="50%">
      <img src="docs/user-guide/img/maint.png" alt="Goodmiles Maintenance progress bars" width="100%" /><br/>
      <b>Maintenance countdown</b> — Distance or time bars with one-tap Done
    </td>
    <td align="center" width="50%">
      <img src="docs/user-guide/img/pretrip.png" alt="Goodmiles Pre-trip checklist" width="100%" /><br/>
      <b>Pre-trip inspection</b> — Cold checks saved by date before long drives
    </td>
  </tr>
</table>

---

## Better together: pair with Goodmiles Cabin

Install [**Goodmiles Cabin**](https://github.com/thawee/goodmiles-cabin) as your campervan home launcher and turn on **Settings → Panels → Goodmiles**:

1. **Live OBD status on your home screen** — see connection status and coolant temperature beside your map without opening another app.
2. **Zero overlap** — Goodmiles automatically hides its floating speed dial while Goodmiles Cabin is in front, then brings it back over Google Maps or video.
3. **Full off-grid Camp cockpit** — Goodmiles focuses on your engine and maintenance; Goodmiles Cabin handles camping batteries (JK BMS), compressor fridges, BTHome temperature/water sensors, Tonight destination weather + PM2.5, van leveling, and Night Clock.

---

## Quick start (5 minutes while parked)

1. **Install the APK:** download `Goodmiles.apk` from the [latest GitHub release](https://github.com/thawee/Goodmiles/releases/latest) onto a USB stick or directly on your head unit, and install it. *(Installing over an existing Goodmiles keeps all your fuel and service records.)*
2. **Plug in & pair your OBD2 adapter:** plug an ELM327 Bluetooth Classic (or Wi-Fi) adapter into the vehicle's OBD2 port, start the engine, and pair it in the head unit's Bluetooth settings (usually PIN `1234` or `0000`).
3. **Connect in Goodmiles:** open **Settings → Connection details**, pick your adapter, and allow **"Display over other apps"** so the mini-dial can float over your navigation app.
4. **Set odometer & tank size:** enter your dashboard mileage in **Maintenance → Update mileage**, check your fuel tank size in **Settings → Vehicle** (75 L preset for the Hyundai H-1), and enable your preferred warnings in **Settings**.

---

## Documentation & hardware

- **[Full User Guide](docs/user-guide/README.md)** ([interactive HTML version](docs/user-guide/index.html)) — step-by-step illustrated owner's manual and troubleshooting table.
- **[Technical & Hardware Guide](TECHNICAL.md)** — supported OBD2 adapters, head-unit requirements, vehicle protocols, Goodmiles Cabin `TelemetryProvider` contract, build/test instructions, emulators, and the Python ELM327 simulator.
- **[Hyundai H-1 First-Drive Checklist](docs/h1-first-drive.md)** — arrival-day acceptance checks and gearbox PID validation notes for the 2012 Hyundai H-1 2.5 diesel automatic.

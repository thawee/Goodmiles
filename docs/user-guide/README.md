# Goodmiles user guide

Goodmiles shows your van's speed, temperatures and engine readings on the head unit, and keeps its fuel and service records. For version 0.7.23-pilot.

![Drive screen by day: coolant 88 degrees, gearbox 76 degrees, speed 82 km/h, with RPM, battery, economy and load below](img/day.png)

## Set up once, while parked

1. **Plug the OBD2 adapter in** and start the engine.
2. **Pair it** in the head unit's own Bluetooth settings. Most adapters ask for PIN 1234 or 0000.
3. **Open Goodmiles** and go to Settings, then Connection details. Choose Bluetooth and your adapter.
4. **Allow the dial over the map.** If Goodmiles says the strip is hidden, tap Open setting and turn on "Display over other apps".
5. **Enter your mileage and fuel tank size.** In Maintenance, tap Update mileage and copy the odometer from the van's dashboard. In Settings → Vehicle, check your fuel tank size (75 L by default for the H-1) so estimated range works after your first full fill-ups.

After that, Goodmiles starts with the head unit and reconnects each time you turn the ignition on.

![Connection details screen with Demo, Bluetooth and Wi-Fi choices](img/connect.png)

Connection details. For a Wi-Fi adapter, join its Wi-Fi network first, then enter its address. Demo shows made-up values, so you can look around without a van.

## Drive: every reading keeps its place

- **Speed:** The large dial. The short line on the ring marks your speed limit setting.
- **Coolant:** Engine temperature. A note appears when it is rising.
- **Gearbox (ATF):** Gearbox oil temperature. It is marked Unconfirmed, so treat it as a guide only.
- **Economy:** Your average km/L, worked out from your fill-ups.
- **Battery:** With the engine running, a low value can mean a charging fault.
- **Load:** How hard the engine is working, useful on a long climb.

**Setup and editing menus lock while you drive** and unlock about 5 seconds after you stop. While you drive, the bottom line shows your trip and an **Engine** button so a passenger can open the read-only Engine view (temperatures, load, voltage, and stored codes) without stopping. If the app has no speed reading, tap Vehicle is parked to unlock all menus. Two dashes (--) mean there is no reading, never zero.

## Keep the dial over your map or video

Tap **Strip mode** to leave Goodmiles. A small dial stays on top of whatever is open. In Goodmiles Cabin, tapping the Goodmiles card opens Goodmiles (or shows this dial first when **Hide dial over Goodmiles Cabin** is off).

- **Move it:** drag it anywhere. It stays there after a restart.
- **Open Goodmiles:** tap the dial.
- **Auto-hide over Goodmiles Cabin:** on by default so the floating dial hides while Goodmiles Cabin is in front (where the Goodmiles card already shows your status) and reappears automatically over Maps, video, or other apps. Change this anytime in **Settings → Hide dial over Goodmiles Cabin**.
- **Change it:** in Settings, choose Dial and wing or Full circle, and which temperatures to show.

![Light dial with a wing over a light map](img/map-w1.png)

Dial and wing, day colours

![Dark full circle dial over a dark map](img/map-b2.png)

Full circle, night colours

![Amber dial with the words Over 100 km/h](img/map-b3.png)

Amber edge during a warning

## Amber means check this now

A reading turns amber when it passes **a limit you set**. Limits are off until you turn them on in Settings. They are your own limits, not Hyundai's.

Short peaks are ignored: a reading must stay past the limit for the time shown here. The chime plays once when a warning starts.

The dial also warns when the check-engine light is on or the connection is lost.

Do not rely on the gearbox warning alone. That temperature is not confirmed yet. If the van's own warning lights or gauges disagree with the app, trust the van.

| Warning | Starting limit | Must last |
| --- | --- | --- |
| Speed | Over 100 km/h | 3 seconds |
| RPM | Over 4,000 rpm | 5 seconds |
| Coolant | Over 105 °C | 10 seconds |
| Gearbox (ATF) | Over 115 °C | 10 seconds |
| Battery | Under 13.0 V, engine running | 30 seconds |

## Record a refill at the pump

![Add fill-up form: 650 baht at 31.95 per litre gives 20.34 litres](img/fillup.png)

![Trip and fuel screen with trip distance, average economy and saved fill-ups](img/trip.png)

1. Park, then tap **Add fill-up** on Drive.
2. **Check the odometer.** The app suggests it. Correct it with −, + or the number keys.
3. **Type the baht you paid.** The app works out the litres from the last price. Tap **Clear** on the keypad to wipe the active field quickly.
4. **Compare the litres with the receipt.** If they differ, tap Litres and type the receipt's figure.
5. Tap **Save fill-up**.

Leave "Filled to full" on only if you filled the tank. The km/L needs two full fill-ups, and every refill in between must be recorded.

**How km/L is worked out:** distance between two full fill-ups ÷ litres added since the first one.

### Correct a mistake

Tap Edit beside the fill-up. If the ignition goes off while you are typing, tap Add fill-up again and the unfinished form is usually still there. It is lost if the head unit itself switches off.

### Your trip and estimated range

Trip & fuel adds up distance, driving time and average speed. Stops do not lower the average. The trip continues after a fuel stop, and a new one starts after 4 hours without driving or when you tap Reset trip.

Once you have a fuel economy average (km/L) and a tank size set in **Settings → Vehicle** (75 L by default for the H-1), Trip & fuel also shows your **estimated remaining range** from the distance driven since your last full fill-up.

## See what service is due

Each bar fills up as the service gets closer. The app goes by distance or time, whichever comes first.

### Set an item up

Tap the item, enter how often it is due from your service book, and save. For a Thailand H-1 (2012 to 2017, A2 2.5 diesel automatic), Settings can suggest a schedule. If you don't know the last service, use Set starting point.

### After a service

Tap **Update mileage** first, then **Done** beside the item. Done saves today's date and the mileage you last entered. For another date, a workshop or a cost, tap the item and choose Record service.

### Keep a backup

In Settings, Export backup saves your vehicles, schedules, services and fill-ups to a file. Keep a copy off the head unit. Uninstalling Goodmiles deletes its records.

![Maintenance list with progress bars and Done buttons](img/maint.png)

## Road trip & weekend camping with Goodmiles Cabin

Goodmiles and **Goodmiles Cabin** work together on the head unit:

1. **In Goodmiles Cabin:** turn on **Settings → Panels → Goodmiles** to see live OBD status and coolant temperature on the home screen.
2. **In Goodmiles:** keep **Settings → Hide dial over Goodmiles Cabin** on so the floating speed dial stays clear of the launcher and pops back automatically when you open Google Maps or another app.
3. **At camp (in Goodmiles Cabin):** open the **Camp** screen and tap **Add device** for camping batteries (JK BMS), compressor fridges, temperature sensors, and water tanks. Camp also includes Tonight destination weather, Google My Maps / GPX / KML spots, a van leveler, a dim Night Clock, and Camp backup.

## Before a long trip, and when the engine light is on

![Pre-trip checklist](img/pretrip.png)

**Pre-trip** lists tyres and spare, engine oil, coolant, brake fluid, and belts and hoses. Tick each one while parked and cold. The date is saved. It does not replace a workshop inspection.

![Engine details with the check engine lamp and stored codes](img/engine.png)

**Engine** shows the check-engine light, its stored codes with built-in offline plain-English explanations and roadside advice, and more engine readings. Show the codes to a workshop. Goodmiles only reads them and cannot clear them.

![Settings with screen colours, strip style, position and readings](img/set1.png)

## Make it yours in Settings

- **Screen colours:** Automatic is light from sunrise to sunset. Or choose Day or Night.
- **Strip style, position, readings and Hide dial over Goodmiles Cabin:** how and when the dial over the map appears.
- **Vehicle & fuel tank size:** your van profile, H-1 preset, and fuel tank litres for estimated range.
- **Speed and engine warnings:** your limits, and the chime.
- **Speed source:** the van or GPS. If your choice has no reading, the other is used.
- **App update:** tap Check for updates, download, then install. Your records stay.
- **Scrolling:** use **Page up** and **Page down** in Settings on large head units instead of dragging.

## If something is wrong

| What you see | What to do |
| --- | --- |
| Vehicle connection lost | Check that the ignition is on and the adapter is firmly plugged in. The app keeps trying to reconnect. Connection details shows the last problem. |
| Readings show Demo | Open Settings, then Connection details, and choose your adapter. |
| No dial over the map | Allow "Display over other apps" for Goodmiles. The dial also hides while Goodmiles itself is open, and while Goodmiles Cabin is in front if **Hide dial over Goodmiles Cabin** is turned on in Settings. |
| Menus stay locked when parked | Wait about 5 seconds. With no speed reading, tap Vehicle is parked. |
| km/L looks too high | A refill is probably missing. Add it with its own date and odometer. |
| km/L looks too low, or odd | Check the odometer and litres of the last fill-up, then tap Edit. |
| Trip says some driving is missing | The speed was lost for a while, so the distance is a little short. |
| Day colours at night | Check the head unit's date, time and time zone, or choose Night. |

Screenshots show sample values. Set things up while parked, and keep your eyes on the road. Download: [github.com/thawee/Goodmiles/releases](https://github.com/thawee/Goodmiles/releases)

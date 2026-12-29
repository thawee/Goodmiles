package apincer.android.dashboard

/** Plain-English explanation of an OBD2 diagnostic trouble code for offline roadside reference. */
data class DtcInfo(
    val title: String,
    val advice: String,
    val urgent: Boolean = false,
)

/**
 * Offline OBD2 + common diesel / Hyundai CRDi code guide.
 * Never claims certainty — gives the driver enough context without cell service to decide
 * whether to pull over immediately or drive gently to a workshop.
 */
object DtcLookup {
    fun describe(rawCode: String): DtcInfo {
        val code = rawCode.trim().uppercase()
        known[code]?.let { return it }
        return when {
            code.startsWith("P07") || code.startsWith("P08") || code.startsWith("P09") ->
                DtcInfo("Transmission fault", "Avoid heavy climbs or towing; check ATF temperature and visit a workshop.", urgent = true)
            code.startsWith("P02") ->
                DtcInfo("Fuel or turbo boost fault", "Drive gently without hard acceleration; have a workshop inspect injectors or boost hoses.")
            code.startsWith("P03") ->
                DtcInfo("Ignition or misfire / sensor fault", "If the engine runs rough or shakes, pull over safely and get inspected.", urgent = true)
            code.startsWith("P04") ->
                DtcInfo("Emissions / EGR / exhaust fault", "Usually safe to drive gently to a workshop unless power drops sharply.")
            code.startsWith("P05") ->
                DtcInfo("Speed, idle, or charging system fault", "Watch battery voltage and speed readings; have a workshop check it.")
            code.startsWith("P0") || code.startsWith("P2") ->
                DtcInfo("Powertrain fault", "Watch coolant, boost, and battery readings; show this code to a workshop.")
            code.startsWith("P1") ->
                DtcInfo("Manufacturer powertrain fault", "Vehicle-specific code — show to a Hyundai-capable workshop scanner.")
            code.startsWith("C") ->
                DtcInfo("Chassis / ABS / brake fault", "Drive carefully and check brake/ABS warning lights on the dash.", urgent = true)
            code.startsWith("B") ->
                DtcInfo("Body / cabin electrical fault", "Accessory or cabin circuit issue; usually safe to drive to a workshop.")
            code.startsWith("U") ->
                DtcInfo("Module communication fault", "Check battery voltage and connections; show to a workshop if it returns.")
            else ->
                DtcInfo("Stored diagnostic code", "Show this code to a workshop.")
        }
    }

    private val known: Map<String, DtcInfo> = mapOf(
        // Fuel rail / common-rail diesel pressure (key for 2.5 CRDi)
        "P0087" to DtcInfo("Fuel rail pressure too low", "Check fuel filter, leaks, or limp mode; avoid overtaking or steep climbs.", urgent = true),
        "P0088" to DtcInfo("Fuel rail pressure too high", "Drive gently and have fuel pressure regulator checked promptly.", urgent = true),
        "P0089" to DtcInfo("Fuel pressure regulator performance", "Common-rail pressure control issue; avoid heavy load and visit a workshop."),
        "P0190" to DtcInfo("Fuel rail pressure sensor circuit", "Sensor or wiring fault; engine may enter limp mode.", urgent = true),
        "P0191" to DtcInfo("Fuel rail pressure sensor range", "Check fuel filter and sensor connector; drive gently to a workshop."),
        "P0192" to DtcInfo("Fuel rail pressure sensor low", "Sensor or wiring short; engine may stall or lose power.", urgent = true),
        "P0193" to DtcInfo("Fuel rail pressure sensor high", "Sensor or wiring open circuit; have inspected promptly.", urgent = true),
        "P1186" to DtcInfo("Minimum fuel pressure monitoring (Hyundai CRDi)", "Often a clogged diesel fuel filter or low-pressure supply leak; replace filter or visit a workshop.", urgent = true),

        // Air intake / MAF / MAP / IAT
        "P0100" to DtcInfo("Mass airflow (MAF) circuit", "Check MAF plug and air filter box; power may feel flat."),
        "P0101" to DtcInfo("Mass airflow (MAF) range / performance", "Inspect air filter, intake hose leaks, or dirty MAF sensor."),
        "P0102" to DtcInfo("Mass airflow (MAF) input low", "Check MAF connector and intake piping for air leaks."),
        "P0103" to DtcInfo("Mass airflow (MAF) input high", "Check MAF sensor wiring; safe to drive gently to a workshop."),
        "P0105" to DtcInfo("Manifold pressure (MAP) circuit", "Check MAP sensor connector; boost reading may be off."),
        "P0106" to DtcInfo("Manifold pressure (MAP) range", "Inspect intake hoses and MAP sensor."),
        "P0107" to DtcInfo("Manifold pressure (MAP) low", "Possible sensor or wiring fault; boost power may drop."),
        "P0108" to DtcInfo("Manifold pressure (MAP) high", "Possible sensor fault or overboost; avoid hard acceleration."),
        "P0110" to DtcInfo("Intake air temperature (IAT) circuit", "Check sensor plug near airbox; safe to drive to a workshop."),
        "P0112" to DtcInfo("Intake air temperature input low", "Sensor or wiring issue; usually safe to drive to a workshop."),
        "P0113" to DtcInfo("Intake air temperature input high", "Unplugged or open IAT sensor; check airbox connector."),

        // Coolant / overheating
        "P0115" to DtcInfo("Coolant temperature sensor circuit", "Watch the van's dash temperature gauge closely until inspected.", urgent = true),
        "P0116" to DtcInfo("Coolant temperature sensor range", "Possible sticking thermostat or sensor; watch coolant temperature."),
        "P0117" to DtcInfo("Coolant temperature sensor low", "Sensor/wiring fault; watch the dash gauge closely.", urgent = true),
        "P0118" to DtcInfo("Coolant temperature sensor high", "Sensor unplugged or open circuit; fans may stay on.", urgent = true),
        "P0128" to DtcInfo("Coolant below thermostat temperature", "Thermostat likely stuck open; engine runs cool, safe to drive to a workshop."),
        "P0217" to DtcInfo("Engine overtemperature condition", "Pull over safely as soon as possible and let the engine cool down.", urgent = true),

        // Turbo / boost / injectors
        "P0234" to DtcInfo("Turbocharger overboost", "Avoid hard throttle and steep climbs; check VGT actuator and boost hoses.", urgent = true),
        "P0235" to DtcInfo("Turbo boost sensor circuit", "Check boost sensor plug and wiring; power may be reduced."),
        "P0243" to DtcInfo("Turbo wastegate / VGT solenoid", "Check vacuum lines and actuator; avoid steep climbs."),
        "P0299" to DtcInfo("Turbocharger underboost", "Check intercooler/boost hoses for splits or loose clamps; avoid steep climbs."),
        "P2263" to DtcInfo("Turbo boost system performance", "Check VGT vacuum hoses, intercooler pipes, and boost actuator."),
        "P0201" to DtcInfo("Cylinder 1 injector circuit", "Engine may misfire or run rough; pull over if shaking badly.", urgent = true),
        "P0202" to DtcInfo("Cylinder 2 injector circuit", "Engine may misfire or run rough; pull over if shaking badly.", urgent = true),
        "P0203" to DtcInfo("Cylinder 3 injector circuit", "Engine may misfire or run rough; pull over if shaking badly.", urgent = true),
        "P0204" to DtcInfo("Cylinder 4 injector circuit", "Engine may misfire or run rough; pull over if shaking badly.", urgent = true),

        // Crank / cam / glow plugs / misfire
        "P0300" to DtcInfo("Random / multiple cylinder misfire", "Avoid heavy load; if the engine shakes or lamp flashes, pull over safely.", urgent = true),
        "P0301" to DtcInfo("Cylinder 1 misfire", "Check injector/compression; pull over if engine shakes badly.", urgent = true),
        "P0302" to DtcInfo("Cylinder 2 misfire", "Check injector/compression; pull over if engine shakes badly.", urgent = true),
        "P0303" to DtcInfo("Cylinder 3 misfire", "Check injector/compression; pull over if engine shakes badly.", urgent = true),
        "P0304" to DtcInfo("Cylinder 4 misfire", "Check injector/compression; pull over if engine shakes badly.", urgent = true),
        "P0335" to DtcInfo("Crankshaft position sensor", "Engine may stall or fail to restart; avoid remote stops until checked.", urgent = true),
        "P0340" to DtcInfo("Camshaft position sensor", "May cause hard starting or limp mode; visit a workshop soon.", urgent = true),
        "P0380" to DtcInfo("Glow plug / heater circuit", "Cold starts may be harder; usually safe to drive once warm."),
        "P0670" to DtcInfo("Glow plug control module", "Cold starts may take longer; usually safe to drive once warm."),

        // EGR / exhaust / DPF
        "P0400" to DtcInfo("EGR flow malfunction", "Common soot buildup in EGR valve/cooler; usually safe to drive gently."),
        "P0401" to DtcInfo("EGR flow insufficient", "Often carbon buildup in EGR passage; safe to drive gently to a workshop."),
        "P0402" to DtcInfo("EGR flow excessive", "EGR valve may be sticking open; may cause smoke or sluggish power."),
        "P0404" to DtcInfo("EGR control circuit range", "EGR valve sticking or actuator issue; drive gently to a workshop."),
        "P0405" to DtcInfo("EGR sensor A low", "EGR position sensor or wiring issue; drive gently to a workshop."),
        "P0406" to DtcInfo("EGR sensor A high", "EGR position sensor or wiring issue; drive gently to a workshop."),
        "P0489" to DtcInfo("EGR control circuit low", "Check EGR connector and wiring; drive gently to a workshop."),
        "P0490" to DtcInfo("EGR control circuit high", "Check EGR connector and wiring; drive gently to a workshop."),
        "P0420" to DtcInfo("Catalyst efficiency below threshold", "Exhaust catalyst/sensor issue; usually safe to continue to a workshop."),
        "P2002" to DtcInfo("Diesel particulate filter (DPF) efficiency", "DPF may be clogged or sensor faulty; avoid ignoring if power drops."),

        // Speed / charging / battery / pedal
        "P0500" to DtcInfo("Vehicle speed sensor", "Speedometer or gear shifts may act oddly; drive carefully."),
        "P0504" to DtcInfo("Brake switch correlation", "Brake lights or cruise control may misbehave; check brake lights."),
        "P0562" to DtcInfo("System voltage low", "Check alternator belt and battery terminals; turn off heavy cabin loads.", urgent = true),
        "P0563" to DtcInfo("System voltage high", "Possible alternator regulator fault; have charging system checked soon.", urgent = true),
        "P0606" to DtcInfo("Engine computer (ECM) processor fault", "Pull over if drivability is affected and have a workshop scan it.", urgent = true),
        "P2122" to DtcInfo("Accelerator pedal sensor low", "Throttle response may drop to limp mode; pull over safely if unresponsive.", urgent = true),
        "P2127" to DtcInfo("Accelerator pedal sensor B low", "Throttle response may drop to limp mode; pull over safely if unresponsive.", urgent = true),
        "P2138" to DtcInfo("Accelerator pedal sensor mismatch", "Engine may limit throttle; restart parked and visit a workshop.", urgent = true),

        // Transmission (AT)
        "P0700" to DtcInfo("Transmission control fault", "Gearbox computer flagged a fault; avoid steep climbs and have ATF/TCU scanned.", urgent = true),
        "P0705" to DtcInfo("Transmission range (PRND) sensor", "Gear selector indicator or reverse lights may misbehave."),
        "P0710" to DtcInfo("Transmission fluid temp sensor", "ATF temperature reading may be unreliable; avoid heavy towing.", urgent = true),
        "P0715" to DtcInfo("Transmission input speed sensor", "Shifts may feel harsh or stay in limp gear; drive gently to a workshop.", urgent = true),
        "P0720" to DtcInfo("Transmission output speed sensor", "Shifts may stay in limp gear; drive gently to a workshop.", urgent = true),
        "P0730" to DtcInfo("Incorrect gear ratio", "Possible slipping transmission or low ATF; avoid hills and check fluid.", urgent = true),
        "P0741" to DtcInfo("Torque converter clutch stuck off", "Higher RPM/heat on highways; watch ATF temp and visit a workshop."),

        // Network
        "U0100" to DtcInfo("Lost communication with engine ECU", "Check battery voltage, fuses, and OBD adapter seating.", urgent = true),
        "U0101" to DtcInfo("Lost communication with gearbox TCU", "Gearbox may stay in limp gear; check battery and visit a workshop.", urgent = true),
    )
}

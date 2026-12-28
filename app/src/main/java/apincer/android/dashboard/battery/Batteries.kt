package apincer.android.dashboard.battery

import android.content.Context
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** The owner's camping batteries and fridge, process-wide like [apincer.android.dashboard.Dashboard]. The service runs and ticks it. */
object Batteries {
    val list = MutableStateFlow<List<Battery>>(emptyList())
    /** On the boot clock. Not kept across a restart, so a forgotten pause cannot silence the warnings for long. */
    val pausedUntilMs = MutableStateFlow<Long?>(null)
    /** What the screens show, rebuilt on each tick. */
    val views = MutableStateFlow<List<BatteryView>>(emptyList())
    val fridge = MutableStateFlow<Fridge?>(null)
    val fridgeView = MutableStateFlow<FridgeView?>(null)
    private val fridgeState = MutableStateFlow(FridgeState())
    private val states = MutableStateFlow<Map<String, BatteryState>>(emptyMap())
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        list.value = Battery.parse(prefs(context).getString(LIST, null))
        fridge.value = Fridge.parse(prefs(context).getString(FRIDGE, null))
    }

    /** What to show over the map, or null. */
    val alert: String? get() = views.value.firstNotNullOfOrNull { it.alert } ?: fridgeView.value?.alert

    /** Saves the fridge, or forgets it. One that was first added as a battery stops being one. */
    fun changeFridge(context: Context, to: Fridge?) {
        if (to?.address != fridge.value?.address) fridgeState.value = FridgeState()
        fridge.value = to
        prefs(context).edit().putString(FRIDGE, to?.saved()).apply()
        change(context) { list -> list.filter { it.address != to?.address } }
    }

    fun change(context: Context, by: (List<Battery>) -> List<Battery>) {
        list.update { by(it).distinctBy(Battery::address).take(Battery.MAX) }
        states.update { it.filterKeys { key -> list.value.any { b -> b.address == key } } }
        prefs(context).edit().putString(LIST, Battery.saved(list.value)).apply()
        show(SystemClock.elapsedRealtime())
    }

    fun pause() {
        pausedUntilMs.value = SystemClock.elapsedRealtime() + PAUSE_MS
        show(SystemClock.elapsedRealtime())
    }

    fun resume() {
        pausedUntilMs.value = null
        show(SystemClock.elapsedRealtime())
    }

    /** Follows the batteries and the fridge until cancelled. A new name or limit does not disturb the connections. */
    suspend fun run(context: Context) {
        combine(list.map { l -> l.map { it.address } }, fridge.map { it?.address }, pausedUntilMs.map { it != null }, ::Triple).distinctUntilChanged().collectLatest { (addresses, fridgeAt, paused) ->
            if (paused || addresses.isEmpty() && fridgeAt == null) return@collectLatest
            BatteryMonitor(
                addresses,
                connect = { batteryTransport(context, it, if (it == fridgeAt) ::pickFridgePort else ::pickJkPort) },
                received = { address, reply ->
                    when (reply) {
                        is JkReply.Status -> on(address) { received(reply.value, SystemClock.elapsedRealtime()) }
                        is JkReply.About -> on(address) { copy(about = reply.value) }
                        JkReply.UnknownStatus -> Unit
                    }
                },
                failed = { address, problem ->
                    // The address stays out of the log, which the owner may pass on.
                    Log.i("Battery", "${if (address == fridgeAt) "Fridge" else addresses.indexOf(address) + 1}: $problem")
                    if (address == fridgeAt) fridgeState.update { it.copy(problem = problem) } else on(address) { copy(problem = problem) }
                },
                fridge = fridgeAt,
                fridgeRead = { r -> fridgeState.update { it.received(r, SystemClock.elapsedRealtime()) } },
            ).run()
        }
    }

    private fun on(address: String, change: BatteryState.() -> BatteryState) =
        states.update { it + (address to (it[address] ?: BatteryState()).change()) }

    /** Steps the warnings and the pause. True when a warning has just started. */
    fun tick(nowMs: Long): Boolean {
        pausedUntilMs.value?.let { if (nowMs >= it) pausedUntilMs.value = null }
        val before = views.value.filter { it.warning != null }.associate { it.battery.address to it.warning }
        val fridgeBefore = fridgeView.value?.warning
        fridge.value?.let { f -> fridgeState.update { it.watched(f, nowMs) } }
        for (b in list.value) on(b.address) { watched(b.limit, nowMs) }
        show(nowMs)
        return views.value.any { it.warning != null && before[it.battery.address] != it.warning } ||
            fridgeView.value?.warning.let { it != null && it != fridgeBefore }
    }

    fun show(nowMs: Long) {
        val paused = pausedUntilMs.value != null
        views.value = list.value.map { (states.value[it.address] ?: BatteryState()).view(it, paused, nowMs) }
        fridgeView.value = fridge.value?.let { fridgeState.value.view(it, paused, nowMs) }
    }

    private fun prefs(context: Context) = context.getSharedPreferences("batteries", Context.MODE_PRIVATE)
    private const val LIST = "list"
    private const val FRIDGE = "fridge"
    const val PAUSE_MS = 15 * 60_000L
}

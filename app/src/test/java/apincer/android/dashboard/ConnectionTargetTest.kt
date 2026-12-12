package apincer.android.dashboard

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectionTargetTest {
    @Test
    fun switchingCarsOrAdaptersCancelsOldReadersButSavingProtocolDoesNotReconnect() = runTest {
        val first = CarRow.H1.copy(id = 1)
        val cars = MutableStateFlow<CarRow?>(null)
        val sources = MutableStateFlow<Source>(Source.Network("first", 35000))
        val connected = mutableListOf<ConnectionTarget>()
        val activeReaders = mutableSetOf<Long>()
        val job = backgroundScope.launch {
            connectionTargets(sources, cars).collectLatest { target ->
                val car = target.car ?: return@collectLatest
                if (target.source == Source.Demo) return@collectLatest
                coroutineScope {
                    connected += target
                    launch {
                        activeReaders += car.id
                        try { awaitCancellation() } finally { activeReaders -= car.id }
                    }
                    awaitCancellation()
                }
            }
        }
        runCurrent()
        assertEquals(0, connected.size)
        cars.value = first
        runCurrent()
        assertEquals(setOf(1L), activeReaders)
        cars.value = first.copy(protocol = "6", name = "My H-1")
        runCurrent()
        assertEquals(1, connected.size)
        cars.value = first.copy(id = 2, protocol = "3")
        runCurrent()
        assertEquals(setOf(2L), activeReaders)
        // The old target keeps its original owner after a selection change.
        assertEquals(1L, connected.first().car?.id)
        sources.value = Source.Network("second", 35000)
        runCurrent()
        assertEquals(3, connected.size)
        sources.value = Source.Demo
        runCurrent()
        assertEquals(emptySet<Long>(), activeReaders)
        job.cancel()
    }

    @Test
    fun h1PresetStartsWithDieselAutomaticAndUnknownProtocol() {
        val car = CarRow.H1
        assertEquals(Fuel.Diesel, car.fuel)
        assertEquals(Gearbox.Automatic, car.gearbox)
        assertEquals(null, car.protocol)
        assertEquals(true, "Fuel filter" in car.serviceItems)
        assertEquals(false, "Spark plugs" in car.serviceItems)
        assertEquals(true, "Gearbox fluid" in car.serviceItems)
        assertEquals(false, "Clutch fluid" in car.serviceItems)
    }
}

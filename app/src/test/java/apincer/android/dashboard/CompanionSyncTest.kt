package apincer.android.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CompanionSyncTest {
    @Test
    fun parsesFillUpsAndServiceRecordsFromCompanionJson() {
        val json =
            """
            {
              "fillUps": [
                {"epochDay": 20816, "km": 152400, "centilitres": 4850, "full": true, "costThb": 1600}
              ],
              "services": [
                {"itemName": "Engine oil", "epochDay": 20817, "km": 152450, "costThb": 2400, "workshop": "Hyundai Service", "notes": "5W-30 synthetic"}
              ]
            }
            """.trimIndent()
        val batch = CompanionSync.parse(json)
        assertEquals(1, batch.fillUps.size)
        assertEquals(152400, batch.fillUps[0].km)
        assertEquals(4850, batch.fillUps[0].centilitres)
        assertEquals(1600, batch.fillUps[0].costThb)

        assertEquals(1, batch.services.size)
        assertEquals("Engine oil", batch.services[0].itemName)
        assertEquals(152450, batch.services[0].km)
        assertEquals("Hyundai Service", batch.services[0].workshop)
    }

    private val items = CarRow.H1.serviceItems.mapIndexed { i, name -> ItemRow(id = i + 1L, carId = 1, name = name, position = i) }

    @Test
    fun matchesTheCarsOwnNamesAndCompanionsDefaults() {
        assertEquals("Engine oil", CompanionSync.matchItem(items, "engine OIL")?.name)
        assertEquals("Engine oil", CompanionSync.matchItem(items, "Engine oil & filter")?.name)
        assertEquals("Gearbox fluid", CompanionSync.matchItem(items, "ATF fluid")?.name)
    }

    @Test
    fun neverGuessesAnItemForAnUnknownService() {
        for (name in listOf("Wiper blades", "oil", "filter", "Tire")) assertNull(name, CompanionSync.matchItem(items, name))
        val withoutAirFilter = items.filter { it.name != "Air filter" }
        assertNull(CompanionSync.matchItem(withoutAirFilter, "Air filter"))
        assertNull(CompanionSync.matchItem(items.filter { it.name != "Gearbox fluid" }, "ATF fluid"))
    }
}

package apincer.android.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CompanionSyncTest {
    @Test
    fun retryAfterLostReplyAcknowledgesWithoutWritingAgain() = kotlinx.coroutines.runBlocking {
        val batch = CompanionSync.parse("""{"receipts":true,"fillUps":[
            {"id":13,"km":200,"epochDay":20001,"centilitres":4000}]}""")
        val backup = MaintenanceBackup(listOf(CarRow.H1.copy(id = 1)), emptyList(), emptyList(), emptyList(), 1, emptyList())
        val saved = mutableListOf<FillUpRow>()
        val first = CompanionSync.merge(batch, backup, { saved.add(it) }, { _, _, _ -> error("Unexpected service") })
        val retry = CompanionSync.merge(batch, backup.copy(fillUps = saved), { error("Duplicate fill") }, { _, _, _ -> false })
        assertEquals(1, saved.size)
        assertEquals("""{"acceptedFills":[13],"acceptedServices":[]}""", first)
        assertEquals(first, retry)
    }

    @Test
    fun ambiguousIdsAndConflictingServiceRowsStayOnPhone() = kotlinx.coroutines.runBlocking {
        val batch = CompanionSync.parse("""{"receipts":true,"fillUps":[
            {"id":13,"km":200,"centilitres":4000},{"id":13,"km":300,"centilitres":4000}],
            "services":[{"id":13,"km":200,"itemName":"Oil","costThb":500},
                {"id":14,"km":200,"itemName":"Oil","costThb":600},
                {"id":15,"km":200,"itemName":"Oil","costThb":500}]}""")
        val backup = MaintenanceBackup(listOf(CarRow.H1.copy(id = 1)), emptyList(), emptyList(), emptyList(), 1, emptyList())
        var writes = 0
        val reply = CompanionSync.merge(batch, backup, { error("Ambiguous fill") }, { _, _, _ -> writes++; true })
        assertEquals(1, writes)
        assertEquals("""{"acceptedFills":[],"acceptedServices":[13, 15]}""", reply)
    }

    @Test
    fun receiptIncludesOnlyCommittedAndIdenticalRecords() = kotlinx.coroutines.runBlocking {
        val json = """{"receipts":true,"fillUps":[
            {"id":11,"km":100,"epochDay":20000,"centilitres":5000},
            {"id":12,"km":100,"epochDay":20000,"centilitres":5001},
            {"id":13,"km":200,"epochDay":20001,"centilitres":4000},
            {"id":14,"km":0,"epochDay":20002,"centilitres":1}],
            "services":[{"id":11,"km":100,"itemName":"Oil"},{"id":15,"km":200,"itemName":"ATF"}]}"""
        val backup = MaintenanceBackup(listOf(CarRow.H1.copy(id = 1)), emptyList(), emptyList(), emptyList(), 1,
            listOf(FillUpRow(1, 1, 20000, 100, 5000, true)))
        var writes = 0
        val reply = CompanionSync.merge(CompanionSync.parse(json), backup, { writes++; false }, { _, name, _ -> name == "ATF" })
        assertEquals(1, writes)
        assertEquals("""{"acceptedFills":[11],"acceptedServices":[15]}""", reply)
    }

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

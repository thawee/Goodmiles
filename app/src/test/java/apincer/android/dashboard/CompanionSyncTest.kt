package apincer.android.dashboard

import org.junit.Assert.assertEquals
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
}

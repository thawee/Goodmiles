package apincer.android.dashboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarTest {
    private val earlierBuild = listOf(
        "Engine oil", "Oil filter", "Air filter", "Cabin air filter", "Fuel filter", "Drive belt", "Gearbox fluid",
        "Differential oil", "Coolant", "Brake fluid", "Brake pads", "Tires", "Tire rotation", "Starter battery",
    )

    private val h1 = CarRow(1, "H-1", Fuel.Diesel, Gearbox.Automatic)
    private val golf = CarRow(2, "Golf", Fuel.Petrol, Gearbox.Manual)

    private fun rows(names: List<String>) = names.mapIndexed { i, n -> ItemRow(id = i + 1L, carId = 1, name = n, position = i) }

    /** Applies a change the way ServiceLog does, returning the names in Maintenance order. */
    private fun after(current: List<ItemRow>, change: ItemChange): List<String> {
        val kept = current.filter { it.id !in change.remove }.map { it.name to change.positions.getValue(it.id) }
        return (kept + change.add.toList()).sortedBy { it.second }.map { it.first }
    }

    @Test
    fun theH1KeepsTheItemsAnEarlierBuildSeeded() = assertEquals(earlierBuild, h1.serviceItems)

    @Test
    fun petrolManualSwapsFuelAndGearboxItems() {
        val items = golf.serviceItems
        assertTrue("Spark plugs" in items && "Gearbox oil" in items && "Clutch fluid" in items)
        assertTrue("Fuel filter" !in items && "Gearbox fluid" !in items)
        assertEquals(15, items.size)
    }

    @Test
    fun anItemWithRecordsSurvivesAndMovesToTheEnd() {
        val current = rows(earlierBuild)
        val fuelFilter = current.first { it.name == "Fuel filter" }.id
        val wanted = golf.serviceItems
        val names = after(current, itemChange(current, setOf(fuelFilter), wanted))
        assertEquals(wanted + "Fuel filter", names)
    }

    @Test
    fun anItemWithAScheduleSurvives() {
        val current = rows(earlierBuild).map { if (it.name == "Gearbox fluid") it.copy(everyKm = 40_000) else it }
        val names = after(current, itemChange(current, emptySet(), golf.copy(fuel = Fuel.Diesel).serviceItems))
        assertEquals("Gearbox fluid", names.last())
    }

    @Test
    fun switchingBackRestoresTheOriginalOrder() {
        val current = rows(earlierBuild)
        val petrol = after(current, itemChange(current, emptySet(), golf.serviceItems))
        val again = rows(petrol)
        assertEquals(earlierBuild, after(again, itemChange(again, emptySet(), h1.serviceItems)))
    }

    @Test
    fun anEmptyLogGetsEveryItemInOrder() {
        val change = itemChange(emptyList(), emptySet(), earlierBuild)
        assertEquals(earlierBuild, after(emptyList(), change))
    }

    @Test
    fun theSameProfileChangesNothing() {
        val current = rows(earlierBuild)
        val change = itemChange(current, emptySet(), earlierBuild)
        assertTrue(change.add.isEmpty() && change.remove.isEmpty())
        assertEquals(current.associate { it.id to it.position }, change.positions)
    }

    @Test
    fun anUntouchedSuggestedScheduleDoesNotKeepAnItem() {
        val current = rows(earlierBuild).map { row -> suggested(row.name)?.let { row.copy(everyKm = it.everyKm, everyMonths = it.everyMonths) } ?: row }
        assertEquals(golf.serviceItems, after(current, itemChange(current, emptySet(), golf.serviceItems)))
    }

    @Test
    fun aChangedSuggestionKeepsTheItem() {
        val current = rows(earlierBuild).map { if (it.name == "Fuel filter") it.copy(everyKm = 20_000, everyMonths = 24) else it }
        assertEquals(golf.serviceItems + "Fuel filter", after(current, itemChange(current, emptySet(), golf.serviceItems)))
    }

    @Test
    fun aHiddenItemIsNeitherAddedAgainNorRemovedWhileWantedOrUsed() {
        val current = rows(earlierBuild).map { if (it.name == "Differential oil" || it.name == "Fuel filter") it.copy(hidden = true) else it }
        val fuelFilter = current.first { it.name == "Fuel filter" }.id
        val differential = current.first { it.name == "Differential oil" }.id
        val change = itemChange(current, setOf(fuelFilter), golf.serviceItems)
        assertTrue("Differential oil" !in change.add && "Fuel filter" !in change.add)
        assertTrue(differential !in change.remove && fuelFilter !in change.remove)
        assertEquals(golf.serviceItems + "Fuel filter", after(current, change))
        // Only positions change, so the stored hidden flag is never rewritten.
        assertTrue(differential in change.positions && fuelFilter in change.positions)
    }

    @Test
    fun anUntouchedHiddenItemTheProfileDropsIsRemoved() {
        val current = rows(earlierBuild).map { if (it.name == "Fuel filter") it.copy(hidden = true) else it }
        assertTrue(current.first { it.name == "Fuel filter" }.id in itemChange(current, emptySet(), golf.serviceItems).remove)
    }

    @Test
    fun everyProfileItemHasASuggestionExceptSparkPlugs() {
        val all = (h1.serviceItems + golf.serviceItems).toSet()
        assertEquals(setOf("Spark plugs"), all.filter { suggested(it) == null }.toSet())
    }

    @Test
    fun theHyundaiTestFollowsTheNameTheH1PresetAndTheFirstDatabaseGive() {
        assertTrue(CarRow.H1.isHyundai && h1.isHyundai && h1.copy(name = "hyundai starex").isHyundai)
        assertTrue(!golf.isHyundai && !CarRow.New.isHyundai)
    }
}

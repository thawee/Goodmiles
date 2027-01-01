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

    @Test
    fun diagnosticProfilesPreserveOnlyTheLegacyH1SetupAndRespectExplicitChoices() {
        assertEquals(VehicleProfile.HYUNDAI_H1, h1.diagnosticsProfile)
        assertEquals(VehicleProfile.HYUNDAI_H1, CarRow.H1.diagnosticsProfile)
        assertEquals(VehicleProfile.HYUNDAI_H1, golf.copy(maintenanceProfile = CarRow.H1_THAILAND_A2).diagnosticsProfile)
        assertEquals(VehicleProfile.GENERIC, h1.copy(name = "Hyundai Staria").diagnosticsProfile)
        assertEquals(VehicleProfile.GENERIC, h1.copy(name = "Toyota Hilux").diagnosticsProfile)
        assertEquals(VehicleProfile.GENERIC, h1.copy(vehicleProfile = VehicleProfile.GENERIC.id).diagnosticsProfile)
        assertEquals(VehicleProfile.GENERIC, h1.copy(vehicleProfile = "unknown").diagnosticsProfile)
        assertEquals(VehicleProfile.GENERIC, CarRow.New.copy(name = "H-1").diagnosticsProfile)
        for (profile in VehicleProfile.entries) {
            assertEquals(profile, VehicleProfile.fromId(profile.id))
            assertEquals(profile, golf.withDiagnosticsProfile(profile).copy(name = "Camper").diagnosticsProfile)
        }
    }

    @Test
    fun changingDiagnosticFamilyKeepsVehicleCalibrationButClearsOldProtocolAndExperimentalConsent() {
        val before = CarRow.H1.copy(id = 8, protocol = "6", experimentalSensors = true, maintenanceProfile = CarRow.H1_THAILAND_A2)
        val changed = before.withDiagnosticsProfile(VehicleProfile.TOYOTA_HILUX_FORTUNER)
        assertEquals(VehicleProfile.TOYOTA_HILUX_FORTUNER, changed.diagnosticsProfile)
        assertEquals(null, changed.protocol)
        assertEquals(false, changed.experimentalSensors)
        assertEquals(before.tankLitres, changed.tankLitres)
        assertEquals(before.id, changed.id)
        assertEquals(before.maintenanceProfile, changed.maintenanceProfile)
        assertEquals(before.serviceItems, changed.serviceItems)
        assertEquals(before, before.withDiagnosticsProfile(VehicleProfile.HYUNDAI_H1))
        assertEquals(false, CarRow.New.experimentalSensors)
    }

    @Test
    fun experimentalEligibilityRequiresTheSelectedFamilyFuelAndGearbox() {
        val dieselAuto = CarRow.H1
        for (profile in VehicleProfile.entries) {
            val selected = dieselAuto.withDiagnosticsProfile(profile)
            val supported = profile in setOf(VehicleProfile.TOYOTA_HILUX_FORTUNER, VehicleProfile.ISUZU_DMAX_MUX,
                VehicleProfile.ISUZU_DMAX_MUX_2021, VehicleProfile.FORD_RANGER_EVEREST, VehicleProfile.MITSUBISHI_TRITON_PAJERO)
            assertEquals(supported, selected.canUseExperimentalSensors)
            assertEquals(false, selected.copy(fuel = Fuel.Petrol).canUseExperimentalSensors)
            assertEquals(profile == VehicleProfile.TOYOTA_HILUX_FORTUNER, selected.copy(gearbox = Gearbox.Manual).canUseExperimentalSensors)
            assertEquals(false, selected.experimentalSensors)
        }
    }

    @Test
    fun thailandH1OilAndAutomaticFluidUseTheLocalSchedule() {
        val thailand = h1.copy(maintenanceProfile = CarRow.H1_THAILAND_A2)
        assertEquals(Schedule(10_000, 6), suggested("Engine oil", thailand))
        assertEquals(Schedule(10_000, 6), suggested("Oil filter", thailand))
        assertEquals(Schedule(40_000, 24), suggested("Gearbox fluid", thailand))
        assertEquals(suggested("Engine oil", thailand), suggested("Engine oil", thailand.copy(name = "Camper")))
    }

    @Test
    fun thailandH1UsesOnlyReplacementRowsSupportedByTheLocalSheet() {
        val thailand = h1.copy(maintenanceProfile = CarRow.H1_THAILAND_A2)
        for (name in listOf("Air filter", "Coolant", "Differential oil")) assertEquals(Schedule(40_000, 24), suggested(name, thailand))
        for (name in listOf("Cabin air filter", "Fuel filter", "Brake fluid")) assertEquals(Schedule(30_000, 18), suggested(name, thailand))
        for (name in listOf("Drive belt", "Brake pads", "Tires", "Tire rotation", "Starter battery")) assertEquals(null, suggested(name, thailand))
    }

    @Test
    fun anH1NameOrIncompatibleDrivetrainDoesNotConfirmTheThailandProfile() {
        assertEquals(null, suggested("Engine oil", h1))
        assertEquals(null, suggested("Gearbox fluid", CarRow.H1))
        val thailand = h1.copy(maintenanceProfile = CarRow.H1_THAILAND_A2)
        assertEquals(null, suggested("Engine oil", thailand.copy(fuel = Fuel.Petrol)))
        assertEquals(null, suggested("Gearbox fluid", thailand.copy(gearbox = Gearbox.Manual)))
        assertEquals(Schedule(10_000, 12), suggested("Engine oil", golf))
    }

    @Test
    fun confirmingTheThailandProfileLeavesEverySavedScheduleAndRecordItemInPlace() {
        val current = rows(earlierBuild).map { row ->
            row.copy(everyKm = 7_500, everyMonths = 5, soonKm = 500, soonDays = 14)
        }
        val thailand = h1.copy(maintenanceProfile = CarRow.H1_THAILAND_A2)
        val change = itemChange(current, current.map { it.id }.toSet(), thailand.serviceItems)
        assertTrue(change.add.isEmpty() && change.remove.isEmpty())
        assertEquals(current.associate { it.id to it.position }, change.positions)
    }
}

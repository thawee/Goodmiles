package apincer.android.dashboard

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupTest {
    private val day = LocalDate.of(2026, 11, 20).toEpochDay()
    private val backup = MaintenanceBackup(
        cars = listOf(CarRow(4, "H-1 2012", Fuel.Diesel, Gearbox.Automatic, "6"), CarRow(9, "Second car", Fuel.Petrol, Gearbox.Manual)),
        items = listOf(ItemRow(12, 4, "Engine oil", 0, 7_500, 6, 500, 14), ItemRow(15, 9, "Spark plugs", 0)),
        records = listOf(
            RecordRow(21, 12, day - 40, 180_000, RecordKind.Service, "Workshop", 2_500, "Owner's oil", day - 40),
            RecordRow(24, 15, null, 90_000, RecordKind.StartingPoint, savedDay = day),
        ),
        odometers = listOf(OdometerRow(30, 4, day - 1, 181_000, day), OdometerRow(33, 4, day, 180_500, day)),
        activeCarId = 9,
        fillUps = listOf(FillUpRow(40, 4, day - 10, 180_600, 5_240, true, day - 10), FillUpRow(41, 4, day - 2, 180_900, 2_005, false, day - 2)),
    )

    /** What JSON gives back: every number becomes a Long. */
    private fun json(value: Any?): Any? = when (value) {
        is Map<*, *> -> value.mapValues { json(it.value) }
        is List<*> -> value.map(::json)
        is Number -> value.toLong()
        else -> value
    }

    @Suppress("UNCHECKED_CAST")
    private fun tree(value: MaintenanceBackup) = json(BackupCodec.tree(value)) as Map<String, Any?>

    private fun rejects(value: MaintenanceBackup) {
        assertThrows(IllegalArgumentException::class.java) { value.validate() }
    }

    @Test fun preservesMultipleCarsCustomSchedulesAndDownwardCorrections() {
        backup.validate()
        assertEquals(7_500, backup.items.first().everyKm)
        assertEquals(180_500, backup.odometers.last().km)
        assertEquals(9L, backup.activeCarId)
        assertEquals("2 vehicles, 2 maintenance items, 2 service records, 2 odometer readings, 2 fill-ups", backup.counts)
    }

    @Test fun roundTripKeepsEveryRowAndTheHiddenFlag() {
        val withHidden = backup.copy(items = listOf(backup.items[0], backup.items[1].copy(hidden = true)))
        assertEquals(withHidden, BackupCodec.fromTree(tree(withHidden)))
        assertEquals(true, (tree(withHidden)["items"] as List<*>).all { (it as Map<*, *>).containsKey("hidden") })
    }

    @Test fun roundTripKeepsAnExplicitThailandProfileAndExistingServiceData() {
        val profiled = backup.copy(cars = backup.cars.map { if (it.id == 4L) it.copy(maintenanceProfile = CarRow.H1_THAILAND_A2) else it })
        assertEquals(profiled, BackupCodec.fromTree(tree(profiled)))
    }

    @Test fun anOlderBackupDoesNotAssumeAThailandProfile() {
        val old = tree(backup).toMutableMap()
        old["cars"] = (old["cars"] as List<*>).map { (it as Map<*, *>) - "maintenanceProfile" }
        val restored = BackupCodec.fromTree(old)
        assertEquals(backup, restored)
        assertEquals(listOf(null, null), restored.cars.map { it.maintenanceProfile })
    }

    @Test fun anUnknownMaintenanceProfileIsRejected() {
        rejects(backup.copy(cars = listOf(backup.cars.first().copy(maintenanceProfile = "unknown"))))
    }

    @Test fun roundTripKeepsEachVehiclesProfileTankAndExperimentalChoice() {
        val profiled = backup.copy(cars = backup.cars.map { car ->
            if (car.id == 4L) car.copy(vehicleProfile = VehicleProfile.ISUZU_DMAX_MUX_2021.id, experimentalSensors = true, tankLitres = 80)
            else car.copy(vehicleProfile = VehicleProfile.GENERIC.id, tankLitres = 55)
        })
        profiled.validate()
        assertEquals(profiled, BackupCodec.fromTree(tree(profiled)))
    }

    @Test fun anOlderBackupKeepsLegacyH1AndDoesNotEnableExperimentalSensors() {
        val old = tree(backup).toMutableMap()
        old["cars"] = (old["cars"] as List<*>).map { (it as Map<*, *>) - "vehicleProfile" - "experimentalSensors" }
        val restored = BackupCodec.fromTree(old)
        assertEquals(backup, restored)
        assertEquals(VehicleProfile.HYUNDAI_H1, restored.cars.first().diagnosticsProfile)
        assertEquals(listOf(false, false), restored.cars.map { it.experimentalSensors })
    }

    @Test fun unknownDiagnosticProfilesAndNonBooleanExperimentalChoicesAreRejected() {
        rejects(backup.copy(cars = listOf(backup.cars.first().copy(vehicleProfile = "unknown"))))
        val old = tree(backup).toMutableMap()
        old["cars"] = (old["cars"] as List<*>).map { (it as Map<*, *>) + ("experimentalSensors" to 1L) }
        assertThrows(IllegalStateException::class.java) { BackupCodec.fromTree(old) }
    }

    @Test fun anItemFromAnOlderBackupWithoutHiddenIsShown() {
        val old = tree(backup).toMutableMap()
        old["items"] = (old["items"] as List<*>).map { (it as Map<*, *>) - "hidden" }
        val restored = BackupCodec.fromTree(old)
        assertEquals(listOf(false, false), restored.items.map { it.hidden })
        assertEquals(backup, restored)
    }

    @Test fun roundTripKeepsFillUps() {
        assertEquals(backup, BackupCodec.fromTree(tree(backup)))
        assertEquals(2, (tree(backup)["fillUps"] as List<*>).size)
    }

    @Test fun aBackupFromBeforeFillUpsImportsWithNone() {
        val restored = BackupCodec.fromTree(tree(backup) - "fillUps")
        assertEquals(emptyList<FillUpRow>(), restored.fillUps)
        assertEquals(backup.copy(fillUps = emptyList()), restored)
    }

    @Test fun roundTripKeepsFuelTypeAndPrice() {
        val priced = backup.copy(fillUps = listOf(backup.fillUps[0].copy(grade = "Diesel B20", costThb = 1_500), backup.fillUps[1]))
        val rows = (tree(priced)["fillUps"] as List<*>).map { it as Map<*, *> }
        assertEquals(listOf("Diesel B20", 1_500L), listOf(rows[0]["grade"], rows[0]["costThb"]))
        assertEquals(false, rows[1].containsKey("grade") || rows[1].containsKey("costThb"))
        assertEquals(priced, BackupCodec.fromTree(tree(priced)))
    }

    @Test fun aFillUpFrom070WithoutFuelTypeOrPriceImports() {
        val old = tree(backup) + ("fillUps" to listOf(mapOf("id" to 40L, "carId" to 4L, "epochDay" to day - 10, "km" to 180_600L, "centilitres" to 5_240L, "full" to true, "savedDay" to day - 10)))
        val restored = BackupCodec.fromTree(old)
        assertEquals(listOf(backup.fillUps[0]), restored.fillUps)
        assertEquals(listOf(null to null), restored.fillUps.map { it.grade to it.costThb })
    }

    @Test fun rejectsBadFillUpPriceAndFuelType() {
        rejects(backup.copy(fillUps = listOf(backup.fillUps.first().copy(costThb = 0))))
        rejects(backup.copy(fillUps = listOf(backup.fillUps.first().copy(costThb = -5))))
        rejects(backup.copy(fillUps = listOf(backup.fillUps.first().copy(costThb = 100_001))))
        rejects(backup.copy(fillUps = listOf(backup.fillUps.first().copy(grade = " "))))
        rejects(backup.copy(fillUps = listOf(backup.fillUps.first().copy(grade = ""))))
        rejects(backup.copy(fillUps = listOf(backup.fillUps.first().copy(grade = "x".repeat(41)))))
        backup.copy(fillUps = listOf(backup.fillUps.first().copy(grade = "x".repeat(40), costThb = 100_000))).validate()
    }

    @Test fun rejectsInvalidFillUps() {
        rejects(backup.copy(fillUps = listOf(backup.fillUps.first().copy(carId = 77))))
        rejects(backup.copy(fillUps = listOf(backup.fillUps.first().copy(centilitres = 0))))
        rejects(backup.copy(fillUps = listOf(backup.fillUps.first().copy(centilitres = 15_001))))
        rejects(backup.copy(fillUps = listOf(backup.fillUps.first().copy(km = -1))))
        rejects(backup.copy(fillUps = listOf(backup.fillUps.first().copy(epochDay = Long.MAX_VALUE))))
        rejects(backup.copy(fillUps = backup.fillUps + backup.fillUps.first()))
        val rows = (tree(backup)["fillUps"] as List<*>).map { it as Map<*, *> }
        assertThrows(IllegalStateException::class.java) { BackupCodec.fromTree(tree(backup) + ("fillUps" to rows.map { it - "full" + ("full" to null) })) }
    }

    @Test fun rejectsUnknownItemFieldsAndANonBooleanHidden() {
        val items = (tree(backup)["items"] as List<*>).map { it as Map<*, *> }
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.fromTree(tree(backup) + ("items" to items.map { it + ("colour" to "red") })) }
        assertThrows(IllegalStateException::class.java) { BackupCodec.fromTree(tree(backup) + ("items" to items.map { it + ("hidden" to 1L) })) }
    }

    @Test fun anEmptyHistoryAndUnnamedCarAreValid() {
        backup.copy(cars = listOf(backup.cars.first().copy(name = "")), records = emptyList(), items = emptyList(), odometers = emptyList(), activeCarId = 4).validate()
    }

    @Test fun rejectsEmptyGarageAndMissingSelection() {
        rejects(backup.copy(cars = emptyList()))
        rejects(backup.copy(activeCarId = 88))
    }

    @Test fun rejectsDuplicateIdsInEveryTable() {
        rejects(backup.copy(cars = backup.cars + backup.cars.first()))
        rejects(backup.copy(items = backup.items + backup.items.first()))
        rejects(backup.copy(records = backup.records + backup.records.first()))
        rejects(backup.copy(odometers = backup.odometers + backup.odometers.first()))
    }

    @Test fun rejectsInvalidIdsAndDanglingReferences() {
        rejects(backup.copy(cars = listOf(backup.cars.first().copy(id = 0))))
        rejects(backup.copy(items = listOf(backup.items.first().copy(carId = 77))))
        rejects(backup.copy(records = listOf(backup.records.first().copy(itemId = 77))))
        rejects(backup.copy(odometers = listOf(backup.odometers.first().copy(carId = 77))))
        rejects(backup.copy(records = listOf(backup.records.first().copy(id = Long.MAX_VALUE))))
    }

    @Test fun rejectsInvalidSchedulesAndDuplicateItemNames() {
        rejects(backup.copy(items = listOf(backup.items.first().copy(everyKm = 0))))
        rejects(backup.copy(items = listOf(backup.items.first().copy(everyMonths = -1))))
        rejects(backup.copy(items = listOf(backup.items.first().copy(soonDays = -1))))
        rejects(backup.copy(items = backup.items + backup.items.first().copy(id = 19)))
        rejects(backup.copy(items = listOf(backup.items.first().copy(position = -1))))
    }

    @Test fun rejectsInvalidRecordsDatesAndReadings() {
        rejects(backup.copy(records = listOf(backup.records.first().copy(epochDay = null, km = null))))
        rejects(backup.copy(records = listOf(backup.records.first().copy(costThb = -1))))
        rejects(backup.copy(records = listOf(backup.records.first().copy(km = -1))))
        rejects(backup.copy(records = listOf(backup.records.first().copy(savedDay = Long.MAX_VALUE))))
        rejects(backup.copy(records = listOf(backup.records.first().copy(epochDay = Long.MIN_VALUE))))
        rejects(backup.copy(odometers = listOf(backup.odometers.first().copy(km = -1))))
        rejects(backup.copy(odometers = listOf(backup.odometers.first().copy(savedDay = Long.MIN_VALUE))))
    }

    @Test fun rejectsValuesThatCouldOverflowDueCalculations() {
        rejects(backup.copy(items = listOf(backup.items.first().copy(everyKm = Int.MAX_VALUE))))
        rejects(backup.copy(items = listOf(backup.items.first().copy(everyMonths = Int.MAX_VALUE))))
        rejects(backup.copy(records = listOf(backup.records.first().copy(km = Int.MAX_VALUE))))
        rejects(backup.copy(odometers = listOf(backup.odometers.first().copy(km = Int.MAX_VALUE))))
        rejects(backup.copy(records = listOf(backup.records.first().copy(epochDay = LocalDate.MAX.toEpochDay()))))
    }

    @Test fun rejectsOversizeTextAndInvalidProtocol() {
        rejects(backup.copy(cars = listOf(backup.cars.first().copy(name = "x".repeat(CarRow.NAME_LENGTH + 1)))))
        rejects(backup.copy(cars = listOf(backup.cars.first().copy(protocol = "ATZ"))))
        rejects(backup.copy(records = listOf(backup.records.first().copy(notes = "x".repeat(65_537)))))
    }

    @Test fun acceptsAByteOrderMarkAndRejectsInvalidUtf8() {
        assertEquals("{}", BackupCodec.text(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "{}".toByteArray()))
        assertThrows(IllegalArgumentException::class.java) { BackupCodec.text(byteArrayOf(0xC3.toByte())) }
    }
}

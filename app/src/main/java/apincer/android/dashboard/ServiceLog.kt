package apincer.android.dashboard

import android.content.Context
import android.util.Log
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.Update
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** [carId] has no foreign key: adding one would rebuild the table, and dropping the old one would cascade into records. */
@Entity(tableName = "item", indices = [Index("carId")])
data class ItemRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(defaultValue = "1") val carId: Long,
    val name: String,
    val position: Int,
    val everyKm: Int? = null,
    val everyMonths: Int? = null,
    val soonKm: Int = 1_000,
    val soonDays: Int = 30,
    @ColumnInfo(defaultValue = "0") val hidden: Boolean = false,
)

fun ItemRow.schedule() = Schedule(everyKm, everyMonths, soonKm, soonDays)

@Entity(
    tableName = "record",
    foreignKeys = [ForeignKey(ItemRow::class, ["id"], ["itemId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("itemId")],
)
data class RecordRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val itemId: Long,
    val epochDay: Long?,
    val km: Int?,
    val kind: RecordKind,
    val workshop: String? = null,
    val costThb: Int? = null,
    val notes: String? = null,
    val savedDay: Long = LocalDate.now().toEpochDay(),
) {
    val date: LocalDate? get() = epochDay?.let(LocalDate::ofEpochDay)
    fun toRecord() = ServiceRecord(id, date, km, kind)
}

/** The current odometer is the latest entry, not the highest, so a confirmed downward correction takes effect. */
@Entity(tableName = "odometer", indices = [Index("carId")])
data class OdometerRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(defaultValue = "1") val carId: Long,
    val epochDay: Long,
    val km: Int,
    val savedDay: Long = LocalDate.now().toEpochDay(),
)

/** One trip to the pump, entered by hand. Volume is in centilitres, since backups store integers only. */
@Entity(tableName = "fillup", indices = [Index("carId")])
data class FillUpRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val carId: Long,
    val epochDay: Long,
    val km: Int,
    val centilitres: Int,
    val full: Boolean,
    val savedDay: Long = LocalDate.now().toEpochDay(),
    /** The fuel type's name, such as "Diesel B20". */
    val grade: String? = null,
    /** Total paid in whole baht. */
    val costThb: Int? = null,
) {
    val date: LocalDate get() = LocalDate.ofEpochDay(epochDay)
}

@Dao
interface ServiceDao {
    @Query("SELECT * FROM car ORDER BY id") fun cars(): Flow<List<CarRow>>
    @Query("SELECT * FROM item WHERE carId = :carId ORDER BY position") fun items(carId: Long): Flow<List<ItemRow>>
    @Query("SELECT record.* FROM record JOIN item ON item.id = record.itemId WHERE item.carId = :carId ORDER BY epochDay DESC, km DESC, record.id DESC")
    fun records(carId: Long): Flow<List<RecordRow>>
    @Query("SELECT * FROM odometer WHERE carId = :carId ORDER BY id DESC LIMIT 1") fun odometer(carId: Long): Flow<OdometerRow?>
    @Query("SELECT * FROM fillup WHERE carId = :carId ORDER BY epochDay DESC, km DESC, id DESC") fun fillUps(carId: Long): Flow<List<FillUpRow>>
    @Query("SELECT * FROM pretrip_check WHERE carId = :carId") fun preTripChecks(carId: Long): Flow<List<PreTripCheckRow>>
    // The head-unit date on each save, so a clock reset to any earlier day is caught, whatever dates the owner typed.
    @Query("SELECT MAX(d) FROM (SELECT MAX(savedDay) AS d FROM record UNION ALL SELECT MAX(savedDay) FROM odometer UNION ALL SELECT MAX(savedDay) FROM fillup UNION ALL SELECT MAX(epochDay) FROM pretrip_check)")
    fun lastSavedDay(): Flow<Long?>
    @Query("SELECT MAX(d) FROM (SELECT MAX(savedDay) AS d FROM record UNION ALL SELECT MAX(savedDay) FROM odometer UNION ALL SELECT MAX(savedDay) FROM fillup UNION ALL SELECT MAX(epochDay) FROM pretrip_check)")
    suspend fun currentLastSavedDay(): Long?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun savePreTripCheck(row: PreTripCheckRow)
    @Query("DELETE FROM pretrip_check WHERE carId = :carId AND item = :item") suspend fun deletePreTripCheck(carId: Long, item: String)
    @Query("DELETE FROM pretrip_check") suspend fun clearPreTripChecks()
    @Query("UPDATE record SET savedDay = :day WHERE savedDay > :day") suspend fun clampRecordSavedDay(day: Long)
    @Query("UPDATE odometer SET savedDay = :day WHERE savedDay > :day") suspend fun clampOdometerSavedDay(day: Long)
    @Query("UPDATE fillup SET savedDay = :day WHERE savedDay > :day") suspend fun clampFillUpSavedDay(day: Long)
    @Query("DELETE FROM pretrip_check WHERE epochDay > :day") suspend fun deleteFuturePreTripChecks(day: Long)

    @Query("SELECT * FROM odometer WHERE carId = :carId ORDER BY id DESC LIMIT 1") suspend fun currentOdometer(carId: Long): OdometerRow?
    @Query("SELECT * FROM car ORDER BY id") suspend fun currentCars(): List<CarRow>
    @Query("SELECT * FROM item ORDER BY id") suspend fun allItems(): List<ItemRow>
    @Query("SELECT * FROM record ORDER BY id") suspend fun allRecords(): List<RecordRow>
    @Query("SELECT * FROM odometer ORDER BY id") suspend fun allOdometers(): List<OdometerRow>
    @Query("SELECT * FROM fillup ORDER BY id") suspend fun allFillUps(): List<FillUpRow>
    @Query("DELETE FROM record") suspend fun clearRecords()
    @Query("DELETE FROM item") suspend fun clearItems()
    @Query("DELETE FROM odometer") suspend fun clearOdometers()
    @Query("DELETE FROM fillup") suspend fun clearFillUps()
    @Query("DELETE FROM car") suspend fun clearCars()
    @Query("SELECT * FROM car WHERE id = :id") suspend fun car(id: Long): CarRow?
    @Query("SELECT carId FROM item WHERE id = :itemId") suspend fun carOf(itemId: Long): Long
    @Insert suspend fun insertCar(car: CarRow): Long
    @Update suspend fun updateCar(car: CarRow)
    @Query("SELECT * FROM item WHERE carId = :carId ORDER BY position") suspend fun currentItems(carId: Long): List<ItemRow>
    @Query("SELECT DISTINCT itemId FROM record") suspend fun itemsWithRecords(): List<Long>
    @Query("DELETE FROM item WHERE id IN (:ids)") suspend fun deleteItems(ids: List<Long>)
    @Query("UPDATE item SET position = :position WHERE id = :id") suspend fun setPosition(id: Long, position: Int)
    @Insert suspend fun insertItem(item: ItemRow): Long
    @Insert suspend fun insertItems(items: List<ItemRow>)
    @Insert suspend fun insertRecords(records: List<RecordRow>)
    @Update suspend fun updateRecord(row: RecordRow)
    @Insert suspend fun insertOdometer(row: OdometerRow)
    @Insert suspend fun insertFillUps(rows: List<FillUpRow>)
    @Update suspend fun updateFillUp(row: FillUpRow)
    @Query("DELETE FROM fillup WHERE id = :id") suspend fun deleteFillUp(id: Long)
    @Query("UPDATE item SET everyKm = :everyKm, everyMonths = :everyMonths, soonKm = :soonKm, soonDays = :soonDays WHERE id = :id")
    suspend fun setSchedule(id: Long, everyKm: Int?, everyMonths: Int?, soonKm: Int, soonDays: Int)
    @Query("UPDATE item SET hidden = :hidden WHERE id = :id") suspend fun setHidden(id: Long, hidden: Boolean)
    @Query("DELETE FROM record WHERE id = :id") suspend fun deleteRecord(id: Long)
    @Query("DELETE FROM record WHERE itemId IN (SELECT id FROM item WHERE carId = :carId)") suspend fun deleteRecordsOf(carId: Long)
    @Query("DELETE FROM item WHERE carId = :carId") suspend fun deleteItemsOf(carId: Long)
    @Query("DELETE FROM odometer WHERE carId = :carId") suspend fun deleteOdometerOf(carId: Long)
    @Query("DELETE FROM fillup WHERE carId = :carId") suspend fun deleteFillUpsOf(carId: Long)
    @Query("DELETE FROM car WHERE id = :id") suspend fun deleteCar(id: Long)
}

/** Every version 1 database held the H-1's log, so it becomes car 1 and every item and reading stays with it. */
private val GARAGE = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(CREATE_CAR)
        db.execSQL("INSERT INTO `car` (`id`, `name`, `fuel`, `gearbox`) VALUES (1, 'H-1', 'Diesel', 'Automatic')")
        for (table in listOf("item", "odometer")) {
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `carId` INTEGER NOT NULL DEFAULT 1")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_${table}_carId` ON `$table` (`carId`)")
        }
    }
}

private val HIDDEN = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `item` ADD COLUMN `hidden` INTEGER NOT NULL DEFAULT 0")
    }
}

// Copied from schemas/.../4.json, so the new table matches what Room checks on open.
private val FILLUPS = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `fillup` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `carId` INTEGER NOT NULL, `epochDay` INTEGER NOT NULL, `km` INTEGER NOT NULL, `centilitres` INTEGER NOT NULL, `full` INTEGER NOT NULL, `savedDay` INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_fillup_carId` ON `fillup` (`carId`)")
    }
}

// Matches schemas/.../5.json: both columns are nullable with no default, so existing fill-ups have no fuel type or price.
private val PRICES = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `fillup` ADD COLUMN `grade` TEXT")
        db.execSQL("ALTER TABLE `fillup` ADD COLUMN `costThb` INTEGER")
    }
}

// Copied from schemas/.../2.json, so the migrated table matches what Room checks on open.
private const val CREATE_CAR = "CREATE TABLE IF NOT EXISTS `car` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `fuel` TEXT NOT NULL, `gearbox` TEXT NOT NULL, `protocol` TEXT)"

private val MAINTENANCE_PROFILE = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `car` ADD COLUMN `maintenanceProfile` TEXT")
        db.execSQL("CREATE TABLE IF NOT EXISTS `pretrip_check` (`carId` INTEGER NOT NULL, `item` TEXT NOT NULL, `epochDay` INTEGER NOT NULL, PRIMARY KEY(`carId`, `item`), FOREIGN KEY(`carId`) REFERENCES `car`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
    }
}

private val TANK_LITRES = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `car` ADD COLUMN `tankLitres` INTEGER")
    }
}

private val VEHICLE_PROFILE = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `car` ADD COLUMN `vehicleProfile` TEXT")
        db.execSQL("ALTER TABLE `car` ADD COLUMN `experimentalSensors` INTEGER NOT NULL DEFAULT 0")
        // Freeze only the legacy H-1 setup; other vehicle names never select manufacturer requests.
        db.execSQL("UPDATE `car` SET `vehicleProfile` = CASE WHEN instr(lower(`name`), 'h-1') > 0 OR `maintenanceProfile` = 'h1-thailand-2012-2017-a2-automatic' THEN 'hyundai-h1' ELSE 'generic' END")
    }
}

@Database(entities = [CarRow::class, ItemRow::class, RecordRow::class, OdometerRow::class, FillUpRow::class, PreTripCheckRow::class], version = 8, exportSchema = true)
abstract class ServiceDb : RoomDatabase() {
    abstract fun dao(): ServiceDao
}

/** Readings only ever raise the odometer; lowering it takes a deliberate mileage update. */
internal fun raisesOdometer(km: Int, currentKm: Int?) = km > (currentKm ?: -1)

data class ItemDetail(val row: ItemRow, val records: List<RecordRow>, val assessed: ServiceItem)

/**
 * The chosen car's log. [car] is null only until the database opens. [today] is null when the head-unit clock is earlier
 * than the last saved date, so calendar reminders pause.
 */
data class ServiceView(
    val cars: List<CarRow> = emptyList(),
    val car: CarRow? = null,
    val items: List<ItemDetail> = emptyList(),
    val odometer: OdometerRow? = null,
    val today: LocalDate? = null,
    /** Newest first. */
    val fillUps: List<FillUpRow> = emptyList(),
    val economy: FuelEconomy? = null,
    val preTripChecks: List<PreTripCheckRow> = emptyList(),
) {
    /** Hidden items keep their records but leave the list and every due count. */
    val shown: List<ItemDetail> get() = items.filter { !it.row.hidden }
    val service: List<ServiceItem> get() = shown.map { it.assessed }
}

/** The owner's service history, odometer and fill-ups, saved on the head unit. Every write is one transaction. */
object ServiceLog {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var db: ServiceDb
    private val dao get() = db.dao()
    private val _view = MutableStateFlow(ServiceView())
    val view: StateFlow<ServiceView> = _view
    private val edits = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val ready = CompletableDeferred<Unit>()
    private lateinit var chosen: StateFlow<Long>

    /**
     * [chosen] is the car id kept in preferences. The view shows that car, or the first one when it no longer exists, and
     * every write takes its car from the view the form showed, never from the current choice.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun open(context: Context, chosen: StateFlow<Long>) {
        VehiclePapersStore.open(context)
        if (::db.isInitialized) return
        this.chosen = chosen
        db = Room.databaseBuilder(context.applicationContext, ServiceDb::class.java, "service.db").addMigrations(GARAGE, HIDDEN, FILLUPS, PRICES, MAINTENANCE_PROFILE, TANK_LITRES, VEHICLE_PROFILE).build()
        val now = flow { while (true) { emit(LocalDate.now()); delay(60_000) } }.distinctUntilChanged()
        scope.launch {
            try {
                db.withTransaction {
                    if (dao.currentCars().isEmpty()) dao.insertCar(CarRow.H1)
                    // Also repairs a profile change that was saved but not yet written when the app stopped.
                    dao.currentCars().forEach { matchItems(it) }
                }
                ready.complete(Unit)
            } catch (error: Exception) {
                ready.completeExceptionally(error)
                throw error
            }
            launch { for (edit in edits) write { edit() } }
            val cars = dao.cars()
            combine(cars, chosen) { all, id -> (all.firstOrNull { it.id == id } ?: all.firstOrNull())?.id }
                .distinctUntilChanged()
                .flatMapLatest { id ->
                    if (id == null) emptyFlow()
                    else combine(cars, dao.items(id), dao.records(id), combine(dao.odometer(id), dao.fillUps(id), dao.preTripChecks(id), ::Triple), combine(dao.lastSavedDay(), now, ::Pair)) { all, items, records, (odo, fillUps, checks), (last, day) ->
                        val today = trustedToday(day, last?.let(LocalDate::ofEpochDay))
                        val byItem = records.groupBy { it.itemId }
                        ServiceView(all, all.firstOrNull { it.id == id }, items.map { row ->
                            val own = byItem[row.id].orEmpty()
                            ItemDetail(row, own, assess(row.id, row.name, row.schedule(), own.map { it.toRecord() }, odo?.km, today))
                        }, odo, today, fillUps, fuelEconomy(fillUps), checks)
                    }
                }
                .collect { _view.value = it }
        }
    }

    /** Reads every table inside one transaction, so concurrent saves cannot produce a partial backup. */
    internal suspend fun backup(): MaintenanceBackup = withContext(Dispatchers.IO) {
        ready.await()
        db.withTransaction {
            val cars = dao.currentCars()
            MaintenanceBackup(
                cars,
                dao.allItems(),
                dao.allRecords(),
                dao.allOdometers(),
                // Not from the view, which is still empty right after the app starts.
                chosen.value.takeIf { id -> cars.any { it.id == id } } ?: cars.first().id,
                dao.allFillUps(),
                VehiclePapersStore.all(),
            )
        }
    }

    /** Validation precedes deletion. Any insertion failure rolls the entire replacement back. */
    internal suspend fun restore(backup: MaintenanceBackup) = withContext(Dispatchers.IO) {
        backup.validate()
        ready.await()
        db.withTransaction {
            dao.clearRecords()
            dao.clearItems()
            dao.clearOdometers()
            dao.clearFillUps()
            dao.clearPreTripChecks()
            dao.clearCars()
            backup.cars.forEach { dao.insertCar(it) }
            dao.insertItems(backup.items)
            dao.insertRecords(backup.records)
            backup.odometers.forEach { dao.insertOdometer(it) }
            dao.insertFillUps(backup.fillUps)
        }
        VehiclePapersStore.replaceAll(backup.papers)
    }

    /** Restores and then runs [then] on the log's own scope, so leaving the screen cannot stop the import between the two. */
    internal fun restoreAsync(backup: MaintenanceBackup, then: () -> Unit): Deferred<Unit> = scope.async {
        restore(backup)
        then()
    }

    /** Saves one service and raises its car's odometer when the service was at a higher reading than the one entered. */
    suspend fun recordService(row: RecordRow) = write {
        dao.insertRecords(listOf(row))
        raiseOdometer(row)
    }

    /**
     * Saves one service under the car's item called [name]. An item the car does not have yet is added without a
     * schedule in the same write, so the service is kept and no other item's reminder restarts.
     */
    suspend fun recordServiceNamed(carId: Long, name: String, row: RecordRow) = write {
        val items = dao.currentItems(carId)
        val itemId = items.firstOrNull { it.name.equals(name, ignoreCase = true) }?.id
            ?: dao.insertItem(ItemRow(carId = carId, name = name, position = (items.maxOfOrNull { it.position } ?: -1) + 1))
        val saved = row.copy(itemId = itemId)
        dao.insertRecords(listOf(saved))
        raiseOdometer(saved)
    }

    /** Replaces a saved record, raising the odometer the same way. The save date moves to today for the clock-reset check. */
    suspend fun editRecord(row: RecordRow): Boolean = write {
        dao.updateRecord(row.copy(savedDay = LocalDate.now().toEpochDay()))
        raiseOdometer(row)
    }

    private suspend fun raiseOdometer(row: RecordRow) = raiseOdometer(dao.carOf(row.itemId), row.epochDay, row.km)

    private suspend fun raiseOdometer(carId: Long, epochDay: Long?, km: Int?) {
        if (km != null && raisesOdometer(km, dao.currentOdometer(carId)?.km)) dao.insertOdometer(OdometerRow(carId = carId, epochDay = epochDay ?: LocalDate.now().toEpochDay(), km = km))
    }

    /** One odometer reading and date become the starting point for every chosen item, and raise their car's odometer when higher. */
    suspend fun setStartingPoint(itemIds: Collection<Long>, date: LocalDate, km: Int) = write {
        dao.insertRecords(itemIds.map { RecordRow(itemId = it, epochDay = date.toEpochDay(), km = km, kind = RecordKind.StartingPoint) })
        raiseOdometer(dao.carOf(itemIds.first()), date.toEpochDay(), km)
    }

    suspend fun updateMileage(carId: Long, date: LocalDate, km: Int) = write { dao.insertOdometer(OdometerRow(carId = carId, epochDay = date.toEpochDay(), km = km)) }

    /** Recovers from a wrong future RTC boot that stamped savedDay ahead of today without altering actual service dates. */
    suspend fun confirmToday(day: LocalDate = LocalDate.now()): Boolean = write {
        val epoch = day.toEpochDay()
        dao.clampRecordSavedDay(epoch)
        dao.clampOdometerSavedDay(epoch)
        dao.clampFillUpSavedDay(epoch)
        dao.deleteFuturePreTripChecks(epoch)
    }

    suspend fun setPreTripChecked(carId: Long, item: PreTripCheck, day: LocalDate, checked: Boolean) = write {
        val today = trustedToday(LocalDate.now(), dao.currentLastSavedDay()?.let(LocalDate::ofEpochDay))
        require(today == day) { "Check the head-unit date before saving a pre-trip check" }
        require(dao.car(carId) != null) { "Vehicle no longer exists" }
        if (checked) dao.savePreTripCheck(PreTripCheckRow(carId, item.name, day.toEpochDay()))
        else dao.deletePreTripCheck(carId, item.name)
    }

    suspend fun setSchedule(id: Long, s: Schedule) = write { dao.setSchedule(id, s.everyKm, s.everyMonths, s.soonKm, s.soonDays) }

    suspend fun deleteRecord(id: Long) = write { dao.deleteRecord(id) }

    /** Saves one fill-up and raises its car's odometer the same way a service does. */
    suspend fun addFillUp(row: FillUpRow) = write {
        dao.insertFillUps(listOf(row))
        raiseOdometer(row.carId, row.epochDay, row.km)
    }

    /** Replaces a saved fill-up. When its mistyped reading was also the car's current odometer, that is corrected with it. */
    suspend fun editFillUp(old: FillUpRow, row: FillUpRow) = write {
        dao.updateFillUp(row.copy(savedDay = LocalDate.now().toEpochDay()))
        if (row.km < old.km && dao.currentOdometer(row.carId)?.km == old.km) dao.insertOdometer(OdometerRow(carId = row.carId, epochDay = row.epochDay, km = row.km))
        else raiseOdometer(row.carId, row.epochDay, row.km)
    }

    suspend fun deleteFillUp(id: Long) = write { dao.deleteFillUp(id) }

    suspend fun setHidden(itemId: Long, hidden: Boolean) = write { dao.setHidden(itemId, hidden) }

    /** A new car with its items, or null when the write failed. */
    suspend fun addCar(): Long? = withContext(Dispatchers.IO) {
        runCatching {
            ready.await()
            db.withTransaction { dao.insertCar(CarRow.New).also { matchItems(CarRow.New.copy(id = it)) } }
        }.getOrNull()
    }

    /** Deletes every record, item, reading and fill-up of the car explicitly, so nothing depends on the foreign-key pragma. */
    suspend fun removeCar(id: Long) = write {
        dao.deleteRecordsOf(id)
        dao.deleteItemsOf(id)
        dao.deleteOdometerOf(id)
        dao.deleteFillUpsOf(id)
        dao.deleteCar(id)
    }.also { if (it) VehiclePapersStore.removeForCar(id) }

    /**
     * Each change reads the stored car inside its own transaction, and the queue runs them in the order they were made,
     * so quick taps and typing compose instead of overwriting each other. Runs on the log's own scope, so a change
     * finishes even if Settings closes first.
     */
    fun editCar(id: Long, change: (CarRow) -> CarRow) {
        edits.trySend {
            val before = dao.car(id) ?: return@trySend
            val changed = change(before).copy(id = id)
            val after = if (changed.diagnosticsProfile != before.diagnosticsProfile || changed.fuel != before.fuel || changed.gearbox != before.gearbox) {
                changed.copy(experimentalSensors = false, protocol = null)
            } else changed
            dao.updateCar(after)
            if (after.serviceItems != before.serviceItems) matchItems(after)
        }
    }

    private suspend fun matchItems(car: CarRow) {
        val change = itemChange(dao.currentItems(car.id), dao.itemsWithRecords().toSet(), car.serviceItems)
        dao.deleteItems(change.remove)
        change.positions.forEach { (id, position) -> dao.setPosition(id, position) }
        dao.insertItems(change.add.map { (name, position) ->
            val s = suggested(name, car)
            ItemRow(carId = car.id, name = name, position = position, everyKm = s?.everyKm, everyMonths = s?.everyMonths)
        })
    }

    /** False when the write failed; the caller keeps the form so nothing typed is lost. */
    private suspend fun write(block: suspend () -> Unit): Boolean = withContext(Dispatchers.IO) {
        try {
            ready.await()
            db.withTransaction { block() }
            true
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            Log.w("ServiceLog", "A maintenance change could not be saved", e)
            false
        }
    }
}

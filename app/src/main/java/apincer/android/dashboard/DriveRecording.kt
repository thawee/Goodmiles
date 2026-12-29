package apincer.android.dashboard

import android.content.Context
import android.util.Log
import apincer.android.dashboard.obd.DRIVE_LOG_HEADER
import apincer.android.dashboard.obd.DriveLogRow
import apincer.android.dashboard.obd.csv
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The drive recorder's rows, appended to a CSV file in app storage so they survive the restart at every ignition. Only
 * the row count is kept in memory; the file is read when the owner saves it. Writing stops at [MAX_BYTES].
 */
object DriveRecording {
    private val _rows = MutableStateFlow(0)
    val rows: StateFlow<Int> = _rows
    private val _full = MutableStateFlow(false)
    val full: StateFlow<Boolean> = _full
    private var file: File? = null
    /** Keeps Clear log from deleting the file between an append's header and its row. */
    private val lock = Mutex()

    fun load(context: Context) {
        val f = File(context.filesDir, "drive-log.csv").also { file = it }
        try {
            _rows.value = if (f.exists()) f.useLines { lines -> (lines.count() - 1).coerceAtLeast(0) } else 0
            _full.value = f.length() >= MAX_BYTES
        } catch (e: IOException) {
            Log.w("DriveLog", "The drive log could not be read", e)
        }
    }

    suspend fun append(row: DriveLogRow) {
        val f = file ?: return
        if (_full.value) return
        val line = row.csv() + "\n"
        lock.withLock { withContext(Dispatchers.IO) {
            try {
                if (!f.exists() || f.length() == 0L) f.writeText(DRIVE_LOG_HEADER + "\n")
                f.appendText(line)
                _rows.value += 1
                if (f.length() >= MAX_BYTES) _full.value = true
            } catch (e: IOException) {
                Log.w("DriveLog", "A drive log row could not be saved", e)
            }
        } }
    }

    /** The file size without loading the CSV into memory, or null when nothing is recorded. */
    fun sizeBytes(): Long? = file?.takeIf { it.exists() }?.length()

    /** The whole file for Save log, or null when there is nothing to save. */
    suspend fun bytes(): ByteArray? = withContext(Dispatchers.IO) { file?.takeIf { it.exists() }?.readBytes() }

    suspend fun clear() {
        lock.withLock {
            withContext(Dispatchers.IO) { file?.delete() }
            _rows.value = 0
            _full.value = false
        }
    }

    /** About 20 hours of driving at one row every 10 seconds. */
    private const val MAX_BYTES = 5L * 1024 * 1024
}

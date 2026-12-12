package apincer.android.dashboard

import android.content.Context
import android.util.Log
import apincer.android.dashboard.obd.ProbeRun
import apincer.android.dashboard.obd.text
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * Every Hyundai readings test run kept so far, as the text `Save results` writes. Each run is appended to a plain text
 * file in app storage, so the runs survive the restart at every ignition.
 */
object ProbeResults {
    private val _text = MutableStateFlow("")
    val text: StateFlow<String> = _text
    private var file: File? = null

    fun load(context: Context) {
        val f = File(context.filesDir, "hyundai-readings-test.txt").also { file = it }
        _text.value = try {
            if (f.exists()) f.readText() else ""
        } catch (e: IOException) {
            Log.w("Probe", "Saved test results could not be read", e)
            ""
        }
    }

    /** Shows the run even when the file cannot be written, so the owner can still photograph it. */
    suspend fun append(run: ProbeRun) {
        val t = run.text()
        withContext(Dispatchers.IO) {
            try {
                file?.appendText(t)
            } catch (e: IOException) {
                Log.w("Probe", "Test results could not be saved", e)
            }
        }
        _text.update { it + t }
    }

    suspend fun clear() {
        withContext(Dispatchers.IO) { file?.delete() }
        _text.value = ""
    }
}

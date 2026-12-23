package apincer.android.dashboard

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.util.Log
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import javax.net.ssl.SSLException
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val RELEASES_PAGE = "github.com/thawee/Goodmiles/releases"

/** One published version, as the release workflow describes it in `goodmiles-update.txt`. */
data class Release(val versionCode: Long, val versionName: String, val tag: String, val size: Long, val sha256: String, val notes: String)

/** `name=value` lines, then a blank line and the notes. Null when anything the updater relies on is missing or malformed. */
fun parseRelease(text: String): Release? {
    val lines = text.lines()
    val end = lines.indexOfFirst { it.isBlank() }.let { if (it < 0) lines.size else it }
    val values = lines.take(end).associate { it.substringBefore('=').trim() to it.substringAfter('=', "").trim() }
    return Release(
        versionCode = values["versionCode"]?.toLongOrNull()?.takeIf { it > 0 } ?: return null,
        versionName = values["versionName"]?.takeIf { it.isNotEmpty() } ?: return null,
        // The tag goes into the download address, so nothing that could change the path is accepted.
        tag = values["tag"]?.takeIf { it.matches(Regex("v[0-9A-Za-z][0-9A-Za-z.-]*")) } ?: return null,
        size = values["size"]?.toLongOrNull()?.takeIf { it in 1..MAX_APK_BYTES } ?: return null,
        sha256 = values["sha256"]?.lowercase()?.takeIf { it.matches(Regex("[0-9a-f]{64}")) } ?: return null,
        notes = lines.drop(end).joinToString("\n").trim(),
    )
}

/** Once a day. The head unit's clock can be wrong after a boot, so a last check in the future also counts as old. */
fun updateCheckDue(lastMs: Long, nowMs: Long): Boolean = abs(nowMs - lastMs) >= CHECK_EVERY_MS

sealed interface UpdateState {
    data object Unchecked : UpdateState
    data object Checking : UpdateState
    data object Current : UpdateState
    data class Available(val release: Release) : UpdateState
    data class Downloading(val release: Release, val percent: Int) : UpdateState
    /** Downloaded and checked. */
    data class Ready(val release: Release) : UpdateState
    /** Handed to Android, which asks the owner to confirm. */
    data class Installing(val release: Release) : UpdateState
    /** [release] is the version to try again, null when the check itself failed. [byHand] is false when that would fail too. */
    data class Failed(val message: String, val release: Release?, val byHand: Boolean = true) : UpdateState
}

/**
 * Finds, downloads and installs a newer Goodmiles from its GitHub releases. The app only looks by itself; a download or
 * an install starts from the owner's tap, and Android asks once more before it replaces the app.
 */
object Updates {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Unchecked)
    val state: StateFlow<UpdateState> = _state
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    @Volatile private var sessionId = PackageInstaller.SessionInfo.INVALID_ID
    private var loaded = false

    /** The head unit restarts at every ignition, so a version found yesterday is still offered today. */
    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val found = prefs(context).getString(FOUND, null)?.let(::parseRelease)?.takeIf { it.versionCode > installedCode(context) }
        if (found != null) _state.value = UpdateState.Available(found) else folder(context).deleteRecursively()
    }

    /** Runs for the life of the service. A failure stays quiet and is tried again an hour later. */
    suspend fun checkDaily(context: Context): Nothing {
        delay(FIRST_CHECK_MS)
        while (true) {
            val quiet = when (val s = _state.value) {
                UpdateState.Unchecked, UpdateState.Current, is UpdateState.Available -> true
                is UpdateState.Failed -> s.release == null
                else -> false
            }
            if (quiet && job?.isActive != true && updateCheckDue(prefs(context).getLong(CHECKED_AT, 0), System.currentTimeMillis())) {
                try {
                    val next = find(context)
                    // The owner may have started something meanwhile.
                    if (job?.isActive != true) _state.value = next
                } catch (e: IOException) {
                    Log.i(TAG, "Daily check: ${e.message}")
                }
            }
            delay(RETRY_MS)
        }
    }

    fun check(context: Context) = start(null) {
        _state.value = UpdateState.Checking
        _state.value = find(context.applicationContext)
    }

    fun download(context: Context, release: Release) = start(release) {
        _state.value = UpdateState.Downloading(release, 0)
        val app = context.applicationContext
        withContext(Dispatchers.IO) {
            if (!matches(apk(app), release)) fetchApk(app, release)
            problem(app, release)?.let {
                folder(app).deleteRecursively()
                throw IOException(it)
            }
        }
        _state.value = UpdateState.Ready(release)
    }

    fun install(context: Context, release: Release) {
        // Settings is locked while moving; this also covers a tap that lands as the van pulls away.
        if (Dashboard.currentSnapshot().moving) return
        start(release) {
            _state.value = UpdateState.Installing(release)
            val app = context.applicationContext
            sessionId = withContext(Dispatchers.IO) { commit(app, release) }
        }
    }

    private fun start(release: Release?, work: suspend () -> Unit) {
        if (job?.isActive == true) return
        job = scope.launch {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Update step failed", e)
                val reason = when (e) {
                    is UnknownHostException, is SocketException, is SocketTimeoutException -> "GitHub could not be reached. Check the internet connection."
                    // A wrong clock after a boot fails here too, since certificates carry dates.
                    is SSLException -> "The secure connection to GitHub could not be verified. Check the date and time, or try another network."
                    else -> e.message ?: e.javaClass.simpleName
                }
                _state.value = UpdateState.Failed(reason, release, byHand = reason != DIFFERENT_KEY)
            }
        }
    }

    private suspend fun find(context: Context): UpdateState = withContext(Dispatchers.IO) {
        val text = open("$RELEASES/latest/download/goodmiles-update.txt").let { c ->
            try {
                c.inputStream.use { String(it.readUpTo(MAX_INFO_BYTES)) }
            } finally {
                c.disconnect()
            }
        }
        val release = parseRelease(text) ?: throw IOException("The release details on GitHub could not be read.")
        prefs(context).edit().putLong(CHECKED_AT, System.currentTimeMillis()).putString(FOUND, text).apply()
        if (release.versionCode > installedCode(context)) UpdateState.Available(release) else UpdateState.Current
    }

    private suspend fun fetchApk(context: Context, release: Release) {
        val file = apk(context)
        folder(context).run { deleteRecursively(); mkdirs() }
        val part = File(file.path + ".part")
        val connection = open("$RELEASES/download/${release.tag}/Goodmiles.apk")
        try {
            connection.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        kotlin.coroutines.coroutineContext.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        done += n
                        if (done > release.size) throw IOException("The download is larger than the release says.")
                        output.write(buffer, 0, n)
                        val percent = (done * 100 / release.size).toInt()
                        if ((_state.value as? UpdateState.Downloading)?.percent != percent) _state.value = UpdateState.Downloading(release, percent)
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        if (!matches(part, release)) {
            part.delete()
            throw IOException("The download is incomplete or damaged. Try again.")
        }
        if (!part.renameTo(file)) throw IOException("The download could not be saved.")
    }

    private fun matches(file: File, release: Release): Boolean {
        if (file.length() != release.size) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) } == release.sha256
    }

    /** Why Android would refuse this file, or null. Android checks the same again; this says so before the owner confirms. */
    @Suppress("DEPRECATION")
    private fun problem(context: Context, release: Release): String? {
        val pm = context.packageManager
        // The older signature list is the one Android 10 fills in for a file that is not installed.
        val new = pm.getPackageArchiveInfo(apk(context).path, PackageManager.GET_SIGNATURES) ?: return "The download is not an Android app."
        val own = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
        return when {
            new.packageName != context.packageName -> "The download is a different app."
            new.longVersionCode != release.versionCode || new.longVersionCode <= own.longVersionCode -> "The download is not the version the release names."
            new.signatures.isNullOrEmpty() || new.signatures?.toSet() != own.signatures?.toSet() ->
                DIFFERENT_KEY
            else -> null
        }
    }

    private fun commit(context: Context, release: Release): Int {
        val installer = context.packageManager.packageInstaller
        // An earlier unanswered confirmation keeps its own copy of the app until it is abandoned. Its last status is ignored.
        sessionId = PackageInstaller.SessionInfo.INVALID_ID
        for (old in installer.mySessions) runCatching { installer.abandonSession(old.sessionId) }
        val file = apk(context)
        if (!matches(file, release)) throw IOException("The download is no longer there. Download it again.")
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
        }
        val id = installer.createSession(params)
        // Set before the commit, so its first status is never taken for an older session's.
        sessionId = id
        try {
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, file.length()).use { output ->
                    file.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
                // Mutable because Android adds the status to it, and explicit because a mutable one must be.
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                session.commit(PendingIntent.getBroadcast(context, id, Intent(context, InstallReceiver::class.java), flags).intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
        return id
    }

    internal fun onInstallStatus(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        Log.i(TAG, "Install status $status: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
        if (intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, PackageInstaller.SessionInfo.INVALID_ID) != sessionId) return
        val release = (_state.value as? UpdateState.Installing)?.release ?: return
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION") val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            // The strip would cover the confirmation. The app clears this when it comes back to the front.
            Dashboard.externalScreenOpen.value = true
            runCatching { context.startActivity(confirm!!.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure {
                Dashboard.externalScreenOpen.value = false
                _state.value = UpdateState.Failed("Android's install screen could not be opened.", release)
            }
            return
        }
        if (status == PackageInstaller.STATUS_SUCCESS) return
        _state.value = UpdateState.Failed(
            when (status) {
                PackageInstaller.STATUS_FAILURE_ABORTED -> "Not installed. It was cancelled, or this head unit blocked it."
                PackageInstaller.STATUS_FAILURE_BLOCKED -> "This head unit blocked the install."
                PackageInstaller.STATUS_FAILURE_CONFLICT -> DIFFERENT_KEY
                PackageInstaller.STATUS_FAILURE_STORAGE -> "There is not enough free storage."
                else -> "Android could not install it (status $status)."
            },
            release,
            byHand = status != PackageInstaller.STATUS_FAILURE_CONFLICT,
        )
    }

    private fun open(address: String): HttpURLConnection {
        val c = URL(address).openConnection() as HttpURLConnection
        c.connectTimeout = TIMEOUT_MS
        c.readTimeout = TIMEOUT_MS
        c.useCaches = false
        val code = c.responseCode
        if (code != HttpURLConnection.HTTP_OK) {
            c.disconnect()
            throw IOException("GitHub answered with error $code.")
        }
        return c
    }

    private fun java.io.InputStream.readUpTo(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            out.write(buffer, 0, n)
            if (out.size() > limit) throw IOException("The release details on GitHub are too long.")
        }
    }

    private fun installedCode(context: Context) = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
    private fun folder(context: Context) = File(context.cacheDir, "update")
    private fun apk(context: Context) = File(folder(context), "Goodmiles.apk")
    private fun prefs(context: Context) = context.getSharedPreferences("updates", Context.MODE_PRIVATE)

    private const val TAG = "Updates"
    private const val DIFFERENT_KEY = "This copy of Goodmiles is signed with a different key, so it cannot be updated from GitHub."
    private const val RELEASES = "https://github.com/thawee/Goodmiles/releases"
    private const val CHECKED_AT = "checked_at"
    private const val FOUND = "found"
    private const val TIMEOUT_MS = 20_000
    private const val MAX_INFO_BYTES = 64 * 1024
    private const val FIRST_CHECK_MS = 60_000L
    private const val RETRY_MS = 3_600_000L
}

private const val MAX_APK_BYTES = 200L * 1024 * 1024
private const val CHECK_EVERY_MS = 24 * 3_600_000L

/** Android's verdict on an install that [Updates] started. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Updates.onInstallStatus(context.applicationContext, intent)
}

package io.github.arnavdugad.healthvault.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.arnavdugad.healthvault.BuildConfig
import io.github.arnavdugad.healthvault.core.util.Version
import io.github.arnavdugad.healthvault.data.Settings
import io.github.arnavdugad.healthvault.data.db.AppJson
import io.github.arnavdugad.healthvault.reminders.Reminders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

@Serializable data class Asset(val name: String, val size: Long = 0, val browser_download_url: String, val digest: String? = null)
@Serializable data class Release(val tag_name: String, val body: String? = null, val draft: Boolean = false, val prerelease: Boolean = false, val assets: List<Asset> = emptyList())

sealed interface UpdateState {
    data object Idle : UpdateState; data object Checking : UpdateState; data object Current : UpdateState
    data class Available(val version: String, val notes: String, val bytes: Long) : UpdateState
    data class Loading(val version: String, val progress: Float) : UpdateState
    data class Ready(val version: String, val notes: String) : UpdateState
    data class Installing(val version: String) : UpdateState
    data class Failed(val offline: Boolean) : UpdateState
}

/**
 * Asks GitHub for the newest release. The request carries nothing about the user, their records or the phone.
 * A download is only offered for installing when its checksum, package name, version and signing key all fit.
 */
@Singleton
class Updater @Inject constructor(@ApplicationContext private val context: Context, private val settings: Settings, private val reminders: Reminders) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state
    private val dir = File(context.cacheDir, "updates")
    private val lock = Mutex()
    private var release: Release? = null

    suspend fun check(): UpdateState = lock.withLock {
        _state.value = UpdateState.Checking
        _state.value = try {
            val r = withContext(Dispatchers.IO) { AppJson.decodeFromString<Release>(get("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest").use { it.inputStream.readBytes().decodeToString() }) }
            settings.update { it.copy(lastUpdateCheck = System.currentTimeMillis()) }
            val v = Version.parse(r.tag_name); val apk = apk(r)
            if (r.draft || r.prerelease || v == null || apk == null || v <= Version.parse(BuildConfig.VERSION_NAME)!!) { dir.deleteRecursively(); UpdateState.Current }
            else { release = r; if (file(v).exists() && verify(file(v), apk)) UpdateState.Ready(v.toString(), r.body.orEmpty()) else UpdateState.Available(v.toString(), r.body.orEmpty(), apk.size) }
        } catch (e: CancellationException) { _state.value = UpdateState.Idle; throw e } catch (e: Exception) { UpdateState.Failed(e !is IllegalArgumentException) }
        _state.value
    }
    private fun apk(r: Release) = r.assets.firstOrNull { it.name.endsWith(".apk") && it.browser_download_url.startsWith("https://github.com/${BuildConfig.UPDATE_REPO}/") }
    private fun file(v: Version) = File(dir, "HealthVault-$v.apk")

    private class Response(val c: HttpURLConnection) : AutoCloseable { val inputStream get() = c.inputStream; override fun close() = c.disconnect() }
    private fun get(url: String): Response {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 30_000; c.setRequestProperty("User-Agent", "HealthVault"); c.setRequestProperty("Accept", "application/vnd.github+json, application/octet-stream")
        if (c.responseCode != 200) { c.disconnect(); throw IllegalArgumentException("HTTP ${c.responseCode}") }
        return Response(c)
    }

    suspend fun download(): UpdateState = lock.withLock {
        val r = release ?: return@withLock _state.value; val v = Version.parse(r.tag_name)!!; val apk = apk(r) ?: return@withLock _state.value
        _state.value = UpdateState.Loading(v.toString(), 0f)
        _state.value = try {
            withContext(Dispatchers.IO) {
                dir.mkdirs(); val part = File(dir, "part")
                get(apk.browser_download_url).use { res -> res.inputStream.use { i -> part.outputStream().use { o ->
                    val b = ByteArray(1 shl 16); var n = 0L
                    while (true) { coroutineContext.ensureActive(); val k = i.read(b); if (k < 0) break; o.write(b, 0, k); n += k; if (n > 400_000_000) throw IOException("Too large"); if (apk.size > 0) _state.value = UpdateState.Loading(v.toString(), n.toFloat() / apk.size) }
                } } }
                if (!verify(part, apk)) { part.delete(); throw IllegalArgumentException("The update did not pass the checks.") }
                dir.listFiles()?.filter { it != part }?.forEach { it.delete() }; part.renameTo(file(v))
            }
            UpdateState.Ready(v.toString(), r.body.orEmpty())
        } catch (e: CancellationException) { _state.value = UpdateState.Idle; throw e } catch (e: Exception) { UpdateState.Failed(e !is IllegalArgumentException) }
        _state.value
    }

    private fun verify(f: File, a: Asset): Boolean {
        if (a.size > 0 && f.length() != a.size) return false
        val want = a.digest?.removePrefix("sha256:") ?: return false
        val sha = MessageDigest.getInstance("SHA-256").also { d -> f.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } } }.digest().joinToString("") { "%02x".format(it) }
        if (!sha.equals(want, true)) return false
        val pm = context.packageManager
        val new = pm.getPackageArchiveInfo(f.path, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())) ?: return false
        val mine = pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        return new.packageName == context.packageName && new.longVersionCode > mine.longVersionCode && signers(new).let { it.isNotEmpty() && it == signers(mine) }
    }
    private fun signers(p: PackageInfo) = p.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet().orEmpty()

    fun mayInstall() = context.packageManager.canRequestPackageInstalls()

    suspend fun install() = withContext(Dispatchers.IO) {
        val s = _state.value as? UpdateState.Ready ?: return@withContext
        val f = file(Version.parse(s.version)!!)
        val pi = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(context.packageName); setSize(f.length()); setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED) }
        val id = pi.createSession(params)
        try {
            pi.openSession(id).use { session ->
                session.openWrite("base", 0, f.length()).use { o -> f.inputStream().use { it.copyTo(o, 1 shl 16) }; session.fsync(o) }
                _state.value = UpdateState.Installing(s.version)
                session.commit(PendingIntent.getBroadcast(context, id, Intent(context, InstallReceiver::class.java).setAction("hv.INSTALL"), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT).intentSender)
            }
        } catch (e: IOException) { pi.abandonSession(id); _state.value = UpdateState.Failed(false) }
    }
    fun installResult(ok: Boolean) { if (!ok) (_state.value as? UpdateState.Installing)?.let { _state.value = UpdateState.Ready(it.version, "") } }

    suspend fun background() {
        val p = settings.now(); if (!p.autoUpdate || !p.onboarded) return
        if (check() is UpdateState.Available) download()
        (_state.value as? UpdateState.Ready)?.let { if (it.version != settings.now().skippedUpdate) { reminders.update(it.version, reminders.openIntent("update")); settings.update { s -> s.copy(skippedUpdate = it.version) } } }
    }
}

@AndroidEntryPoint
class InstallReceiver : BroadcastReceiver() {
    @Inject lateinit var updater: Updater
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); updater.installResult(false) }
            PackageInstaller.STATUS_SUCCESS -> updater.installResult(true)
            else -> updater.installResult(false)
        }
    }
}

@HiltWorker
class UpdateWorker @AssistedInject constructor(@Assisted c: Context, @Assisted p: WorkerParameters, private val updater: Updater) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result { updater.background(); return Result.success() }
    companion object {
        /** On unmetered networks only, because an update is tens of megabytes. */
        fun schedule(c: Context, on: Boolean) = WorkManager.getInstance(c).run { if (on) enqueueUniquePeriodicWork("update", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<UpdateWorker>(24, TimeUnit.HOURS).setConstraints(Constraints(requiredNetworkType = NetworkType.UNMETERED, requiresBatteryNotLow = true)).build()) else cancelUniqueWork("update") }
    }
}

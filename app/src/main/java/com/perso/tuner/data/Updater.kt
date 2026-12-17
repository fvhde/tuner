package com.perso.tuner.data

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.profileinstaller.DeviceProfileWriter
import androidx.profileinstaller.ProfileInstaller
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import com.perso.tuner.BuildConfig
import com.perso.tuner.text.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/** A published version of the app: [version] like "0.3.0", [apkUrl] its download. */
data class AppRelease(val version: String, val apkUrl: String)

sealed interface UpdateState {
    data object UpToDate : UpdateState
    data class Available(val release: AppRelease) : UpdateState
    data class Downloading(val release: AppRelease, val percent: Int) : UpdateState
    /** Android asks once to allow Tuner to install apps. */
    data class NeedsPermission(val release: AppRelease) : UpdateState
    data class Failed(val release: AppRelease, val message: String) : UpdateState
}

/** "0.10.0" is newer than "0.9.3": the numbers are compared, not the text. */
fun isNewer(candidate: String, current: String): Boolean {
    fun parts(version: String) = version.removePrefix("v").split('.', '-').map { it.toIntOrNull() ?: 0 }
    val a = parts(candidate)
    val b = parts(current)
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}

/** Reads GitHub's answer to "releases/latest"; null when it carries no APK. */
fun parseRelease(body: String): AppRelease? = runCatching {
    val json = Json.parseToJsonElement(body).jsonObject
    val apk = json["assets"]?.jsonArray?.map { it.jsonObject }
        ?.firstOrNull { it["name"]?.jsonPrimitive?.contentOrNull?.endsWith(".apk") == true }
        ?.get("browser_download_url")?.jsonPrimitive?.contentOrNull ?: return null
    val tag = json["tag_name"]?.jsonPrimitive?.contentOrNull ?: return null
    AppRelease(tag.removePrefix("v"), apk)
}.getOrNull()

/**
 * Updates the app from the project's GitHub releases (built by .github/workflows/release.yml), so the
 * TV can update itself without a computer: look, download, then hand the file to the system installer.
 */
class Updater(private val context: Context, private val http: OkHttpClient) {
    var state by mutableStateOf<UpdateState>(UpdateState.UpToDate)
        private set

    /** When GitHub last answered, 0 before that. */
    var checkedAt by mutableStateOf(0L)
        private set
    private var triedAt = 0L

    val installedVersion: String = BuildConfig.VERSION_NAME

    /** True when a look at GitHub is due: at launch, then a few times a day while the app stays open. */
    fun due(now: Long) = now - triedAt > 6 * 60 * 60_000L

    /**
     * Looks for a newer release. True when one is waiting, false when this is the latest, null when
     * GitHub couldn't be reached (offline, or it didn't answer).
     */
    suspend fun check(): Boolean? {
        triedAt = System.currentTimeMillis()
        val release = withContext(Dispatchers.IO) { runCatching { latest() }.getOrNull() } ?: return null
        checkedAt = System.currentTimeMillis()
        if (!isNewer(release.version, installedVersion)) return false
        if (state is UpdateState.UpToDate) state = UpdateState.Available(release)
        return true
    }

    private val allowed get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    /** Downloads [release] and opens the system installer; the first time, Android's permission screen instead. */
    suspend fun install(release: AppRelease) {
        if (state is UpdateState.Downloading) return
        if (!allowed) {
            state = UpdateState.NeedsPermission(release)
            openInstallPermission()
            return
        }
        val apk = try {
            download(release)
        } catch (e: Exception) {
            state = UpdateState.Failed(release, e.message ?: tr("download failed"))
            return
        }
        state = UpdateState.Available(release)
        if (!installWithProfile(apk, release)) systemInstall(apk, release)
    }

    /** Hands [apk] to the system installer, as an update always was before [installWithProfile]. */
    private fun systemInstall(apk: File, release: AppRelease) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure { state = UpdateState.Failed(release, tr("this device has no installer to open")) }
    }

    /**
     * Installs [apk] with its compile profile beside it, so that Android compiles it as it installs it. Handed to the
     * system installer alone, an update was left uncompiled until the device's nightly upkeep, which a TV
     * never seemed to do: two days after an update Tuner still ran uncompiled, and a series' seasons took twice as
     * long to go through. The APK carries the profile in a form every Android version can read; the profile
     * library already in the app puts it in this device's own form (as it does at the first launch), and the
     * pair goes through an install session of Tuner's own. Android asks the viewer to confirm as before.
     * False when it can't be done here (an old Android, a profile this device can't take, a session refused):
     * the system installer then takes the APK as before.
     */
    private suspend fun installWithProfile(apk: File, release: AppRelease): Boolean = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return@withContext false
        val metadata = runCatching { dexMetadata(apk) }.getOrNull() ?: return@withContext false
        runCatching {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(context.packageName) }
            val id = installer.createSession(params)
            try {
                installer.openSession(id).use { session ->
                    // "base.dm" goes with "base.apk": Android pairs them by name.
                    for ((name, file) in listOf("base.apk" to apk, "base.dm" to metadata)) {
                        session.openWrite(name, 0, file.length()).use { out ->
                            file.inputStream().use { it.copyTo(out) }
                            session.fsync(out)
                        }
                    }
                    listen(release, apk)
                    val callback = Intent(INSTALLED).setPackage(context.packageName)
                    val pending = PendingIntent.getBroadcast(context, id, callback, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
                    session.commit(pending.intentSender)
                }
            } catch (e: Exception) {
                runCatching { installer.abandonSession(id) }
                throw e
            }
            true
        }.getOrDefault(false)
    }

    /**
     * The compile profile of [apk] in this device's form, as the dex metadata file Android takes beside an APK: a zip
     * holding it as "primary.prof". Null when the profile library can't write one for this Android version.
     */
    @SuppressLint("RestrictedApi")
    private fun dexMetadata(apk: File): File? {
        val pm = context.packageManager
        // The new APK's own assets: its profile is made for its own code.
        val info = pm.getPackageArchiveInfo(apk.path, 0)?.applicationInfo ?: return null
        info.sourceDir = apk.path
        info.publicSourceDir = apk.path
        val assets = pm.getResourcesForApplication(info).assets
        val profile = File(apk.parentFile, "primary.prof").apply { delete() }
        val quiet = object : ProfileInstaller.DiagnosticsCallback {
            override fun onDiagnosticReceived(code: Int, data: Any?) = Unit
            override fun onResultReceived(code: Int, data: Any?) = Unit
        }
        val writer = DeviceProfileWriter(assets, Runnable::run, quiet, "base.apk", "dexopt/baseline.prof", "dexopt/baseline.profm", profile)
        if (!writer.deviceAllowsProfileInstallerAotWrites()) return null
        writer.read().transcodeIfNeeded().write()
        if (profile.length() == 0L) return null
        val metadata = File(apk.parentFile, "base.dm")
        ZipOutputStream(metadata.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("primary.prof"))
            profile.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
        return metadata
    }

    /**
     * What Android says of the session: it asks the viewer to confirm (its screen is opened), or it is done (the app
     * is replaced and stops here), or it failed, when the system installer is given the APK alone instead. A viewer
     * who declines is left with the update still on offer.
     */
    private fun listen(release: AppRelease, apk: File) {
        receiver?.let { runCatching { context.unregisterReceiver(it) } }
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        @Suppress("DEPRECATION")
                        val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                        runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            .onFailure { systemInstall(apk, release) }
                    }
                    PackageInstaller.STATUS_SUCCESS -> Unit
                    PackageInstaller.STATUS_FAILURE_ABORTED -> state = UpdateState.Available(release)
                    else -> systemInstall(apk, release)
                }
            }
        }
        receiver = r
        ContextCompat.registerReceiver(context, r, IntentFilter(INSTALLED), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private var receiver: BroadcastReceiver? = null

    /**
     * From adb only: installs this very version again through [installWithProfile], to see an update arrive
     * compiled without publishing one (`adb shell dumpsys package com.perso.tuner` then says "install-dm").
     */
    suspend fun testReinstall() {
        val own = File(context.applicationInfo.sourceDir)
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val apk = File(dir, "Tuner-$installedVersion.apk")
        withContext(Dispatchers.IO) { own.copyTo(apk, overwrite = true) }
        val release = AppRelease(installedVersion, "")
        if (!installWithProfile(apk, release)) systemInstall(apk, release)
    }

    /** Back from Android's permission screen: carry on with the update if Tuner was switched on there. */
    suspend fun resume() {
        val waiting = state as? UpdateState.NeedsPermission ?: return
        if (allowed) install(waiting.release)
    }

    /** The system screen where the user allows Tuner to install apps. */
    private fun openInstallPermission() {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure { runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }

    private fun latest(): AppRelease? {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$REPOSITORY/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .build()
        return http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) null else parseRelease(response.body?.string().orEmpty())
        }
    }

    private suspend fun download(release: AppRelease): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "Tuner-${release.version}.apk")
        state = UpdateState.Downloading(release, 0)
        http.newCall(Request.Builder().url(release.apkUrl).build()).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            val body = response.body ?: error(tr("empty answer"))
            val total = body.contentLength()
            body.byteStream().use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var copied = 0L
                    var shown = 0
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        copied += n
                        val percent = if (total > 0) (copied * 100 / total).toInt() else 0
                        if (percent != shown) {
                            shown = percent
                            state = UpdateState.Downloading(release, percent)
                        }
                    }
                }
            }
        }
        file
    }

    private companion object {
        const val REPOSITORY = "fvhde/tuner"

        /** The action of the broadcast that carries what Android says of an install session (see [listen]). */
        const val INSTALLED = "com.perso.tuner.UPDATE_INSTALLED"
    }
}

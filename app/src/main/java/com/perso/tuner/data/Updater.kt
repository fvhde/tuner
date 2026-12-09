package com.perso.tuner.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure { state = UpdateState.Failed(release, tr("this device has no installer to open")) }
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
    }
}

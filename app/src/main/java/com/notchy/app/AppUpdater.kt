package com.notchy.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

sealed interface AppUpdateState {
    data object Checking : AppUpdateState
    data class UpToDate(val versionName: String) : AppUpdateState
    data class Available(val versionName: String) : AppUpdateState
    data class Downloading(val percent: Int) : AppUpdateState
    data class Ready(val versionName: String) : AppUpdateState
    data object InstallPermissionRequired : AppUpdateState
    data object SignatureMismatch : AppUpdateState
    data class Failed(val message: String) : AppUpdateState
}

/**
 * Checks the public latest GitHub release, downloads its APK on demand, verifies its checksum,
 * package identity, version and signing certificate, then hands it to Android's package installer.
 *
 * Android still shows its normal install confirmation. Notchy never silently replaces itself.
 */
class AppUpdater(
    context: Context,
    private val listener: (AppUpdateState) -> Unit,
) {

    private data class ReleaseInfo(
        val versionCode: Long,
        val versionName: String,
        val apkUrl: String,
        val sha256: String,
    )

    private class SigningMismatchException : Exception()

    private val appContext = context.applicationContext
    private val worker = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var releaseInfo: ReleaseInfo? = null

    @Volatile
    private var downloadedFile: File? = null

    @Volatile
    private var closed = false

    fun checkForUpdates() {
        post(AppUpdateState.Checking)
        worker.execute {
            try {
                val release = JSONObject(readText(RELEASE_API))
                val assets = release.optJSONArray("assets")
                    ?: throw IOException("The GitHub release has no assets.")
                val metadataUrl = findAssetUrl(assets, UPDATE_METADATA)
                    ?: throw IOException("The update information is missing from the release.")
                val metadata = JSONObject(readText(metadataUrl))

                val versionCode = metadata.optLong("versionCode", -1L)
                val versionName = metadata.optString("versionName").takeIf { it.isNotBlank() }
                    ?: throw IOException("The release version is missing.")
                val checksum = metadata.optString("sha256").lowercase()
                if (versionCode <= 0L || checksum.length != 64 || !checksum.all { it in "0123456789abcdef" }) {
                    throw IOException("The release information is incomplete.")
                }

                if (versionCode <= BuildConfig.VERSION_CODE.toLong()) {
                    releaseInfo = null
                    downloadedFile?.delete()
                    downloadedFile = null
                    post(AppUpdateState.UpToDate(BuildConfig.VERSION_NAME))
                } else {
                    val apkUrl = findAssetUrl(assets, APK_ASSET)
                        ?: throw IOException("The APK is missing from the GitHub release.")
                    releaseInfo = ReleaseInfo(versionCode, versionName, apkUrl, checksum)
                    downloadedFile?.delete()
                    downloadedFile = null
                    post(AppUpdateState.Available(versionName))
                }
            } catch (error: Exception) {
                post(AppUpdateState.Failed(error.message ?: "Could not contact GitHub."))
            }
        }
    }

    fun downloadUpdate() {
        val info = releaseInfo
        if (info == null) {
            post(AppUpdateState.Failed("Check for updates again before downloading."))
            return
        }

        post(AppUpdateState.Downloading(0))
        worker.execute {
            val directory = File(appContext.filesDir, "updates")
            val temporary = File(directory, "notchy-update.apk.part")
            try {
                if (!directory.exists() && !directory.mkdirs()) {
                    throw IOException("Notchy could not create its update folder.")
                }
                temporary.delete()

                val connection = openConnection(info.apkUrl)
                try {
                    val response = connection.responseCode
                    if (response !in 200..299) throw IOException("GitHub returned HTTP ${response}.")

                    val expectedLength = connection.contentLengthLong
                    var received = 0L
                    var lastPercent = -1
                    val digest = MessageDigest.getInstance("SHA-256")

                    connection.inputStream.use { input ->
                        FileOutputStream(temporary).use { output ->
                            val buffer = ByteArray(32 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                                digest.update(buffer, 0, count)
                                received += count

                                val percent = if (expectedLength > 0L) {
                                    ((received * 100L) / expectedLength).toInt().coerceIn(0, 100)
                                } else {
                                    -1
                                }
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    post(AppUpdateState.Downloading(percent))
                                }
                            }
                            output.fd.sync()
                        }
                    }

                    val actualChecksum = digest.digest().joinToString("") { "%02x".format(it) }
                    if (!actualChecksum.equals(info.sha256, ignoreCase = true)) {
                        throw IOException("The downloaded APK failed its SHA-256 check.")
                    }
                } finally {
                    connection.disconnect()
                }

                validateApk(temporary, info)

                val destination = File(directory, "notchy-${info.versionCode}.apk")
                destination.delete()
                if (!temporary.renameTo(destination)) {
                    throw IOException("Notchy could not save the downloaded update.")
                }
                downloadedFile = destination
                post(AppUpdateState.Ready(info.versionName))
            } catch (_: SigningMismatchException) {
                temporary.delete()
                post(AppUpdateState.SignatureMismatch)
            } catch (error: Exception) {
                temporary.delete()
                post(AppUpdateState.Failed(error.message ?: "The APK could not be downloaded."))
            }
        }
    }

    /**
     * Ask Android to install the verified APK. On Android 8+, the user may first need
     * to allow Notchy as an installation source in system settings.
     */
    fun install(activity: Activity) {
        val apk = downloadedFile?.takeIf { it.isFile } ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !appContext.packageManager.canRequestPackageInstalls()
        ) {
            post(AppUpdateState.InstallPermissionRequired)
            val permissionIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${appContext.packageName}"),
            )
            activity.startActivity(permissionIntent)
            return
        }

        try {
            val uri = FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.files",
                apk,
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, APK_MIME)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(installIntent)
        } catch (error: Exception) {
            post(AppUpdateState.Failed(error.message ?: "Android could not open the package installer."))
        }
    }

    /** Restore the Install action after returning from Android's unknown-app-source setting. */
    fun onResume() {
        val info = releaseInfo
        if (info != null && downloadedFile?.isFile == true) {
            post(AppUpdateState.Ready(info.versionName))
        }
    }

    fun close() {
        closed = true
        worker.shutdownNow()
        mainHandler.removeCallbacksAndMessages(null)
    }

    private fun validateApk(file: File, expected: ReleaseInfo) {
        val packageManager = appContext.packageManager
        val archive = packageManager.getPackageArchiveInfo(
            file.absolutePath,
            PackageManager.GET_SIGNING_CERTIFICATES,
        ) ?: throw IOException("Android could not read the downloaded APK.")

        if (archive.packageName != appContext.packageName) {
            throw IOException("The downloaded APK is not the Notchy app.")
        }
        if (archive.longVersionCode != expected.versionCode) {
            throw IOException("The APK version does not match the release information.")
        }

        val installed = packageManager.getPackageInfo(
            appContext.packageName,
            PackageManager.GET_SIGNING_CERTIFICATES,
        )
        val installedSigners = installed.signingInfo?.apkContentsSigners
            ?.map { it.toCharsString() }?.sorted().orEmpty()
        val updateSigners = archive.signingInfo?.apkContentsSigners
            ?.map { it.toCharsString() }?.sorted().orEmpty()

        // Refuse to hand an incompatible package to Android; this avoids an opaque install
        // failure and makes a one-time signing-key migration clear to the user.
        if (installedSigners.isEmpty() || installedSigners != updateSigners) {
            throw SigningMismatchException()
        }
    }

    private fun findAssetUrl(assets: JSONArray, name: String): String? {
        for (index in 0 until assets.length()) {
            val asset = assets.optJSONObject(index) ?: continue
            if (asset.optString("name") == name) {
                return asset.optString("browser_download_url")
                    .takeIf { it.startsWith("https://github.com/") }
            }
        }
        return null
    }

    private fun readText(url: String): String {
        val connection = openConnection(url)
        try {
            val response = connection.responseCode
            if (response !in 200..299) throw IOException("GitHub returned HTTP ${response}.")
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun openConnection(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Notchy-Android-Updater")
            setRequestProperty("Accept", "application/vnd.github+json")
        }

    private fun post(state: AppUpdateState) {
        if (closed) return
        mainHandler.post {
            if (!closed) listener(state)
        }
    }

    private companion object {
        const val RELEASE_API = "https://api.github.com/repos/2rancesco/notchy/releases/tags/latest"
        const val UPDATE_METADATA = "notchy-update.json"
        const val APK_ASSET = "notchy.apk"
        const val APK_MIME = "application/vnd.android.package-archive"
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
    }
}

package com.opentube.tv.core.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.opentube.tv.core.config.InnerTubeConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

data class AppUpdateInfo(
    val versionName: String,
    val apkDownloadUrl: String,
    val releaseNotes: String
)

/**
 * Checks GitHub Releases for newer OpenTube TV APKs, downloads them atomically into app cache
 * (cleaning up stale APKs & partial files), and launches Android's standard package installer.
 */
class AppUpdateChecker(
    private val context: Context,
    private val client: OkHttpClient,
    private val json: Json
) {
    private val _availableUpdate = MutableStateFlow<AppUpdateInfo?>(null)
    val availableUpdate: StateFlow<AppUpdateInfo?> = _availableUpdate.asStateFlow()

    private val _isDownloading = MutableStateFlow(false)
    val isDownloading: StateFlow<Boolean> = _isDownloading.asStateFlow()

    private val _updateError = MutableStateFlow<String?>(null)
    val updateError: StateFlow<String?> = _updateError.asStateFlow()

    @Volatile
    private var hasPromptedUnknownSources = false

    fun currentVersionName(): String {
        return runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        }.getOrDefault("1.0.0")
    }

    /**
     * Deletes stale cached update APKs (already installed or older) and abandoned `.part` files.
     */
    fun cleanupStaleDownloads() {
        val updatesDir = File(context.cacheDir, UPDATES_DIR_NAME)
        if (!updatesDir.exists()) return
        val currentVersion = currentVersionName()
        cleanupUpdatesDirectory(updatesDir, currentVersion = currentVersion, keepVersion = null)
    }

    suspend fun checkForUpdates(): AppUpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(InnerTubeConfig.GITHUB_LATEST_RELEASE_URL)
                .header("Accept", "application/vnd.github+json")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = response.body?.string().orEmpty()
                val release = json.decodeFromString<GitHubRelease>(body)
                val remoteVersion = release.tagName.trim().removePrefix("v").removePrefix("V")
                val apkAsset = release.assets.firstOrNull {
                    it.name.endsWith(".apk", ignoreCase = true)
                } ?: return@withContext null

                if (isNewerVersion(remoteVersion, currentVersionName())) {
                    val info = AppUpdateInfo(
                        versionName = remoteVersion,
                        apkDownloadUrl = apkAsset.downloadUrl,
                        releaseNotes = release.body.orEmpty()
                    )
                    _availableUpdate.value = info
                    info
                } else {
                    _availableUpdate.value = null
                    cleanupStaleDownloads()
                    null
                }
            }
        } catch (t: Throwable) {
            Log.d(TAG, "Update check skipped: ${t.message}")
            null
        }
    }

    suspend fun downloadAndInstall(update: AppUpdateInfo): Boolean = withContext(Dispatchers.IO) {
        _updateError.value = null

        // Check install permission BEFORE downloading so users aren't stuck re-downloading 26 MB.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            withContext(Dispatchers.Main) {
                promptUnknownSourcesPermission()
            }
            return@withContext false
        }

        hasPromptedUnknownSources = false
        _isDownloading.value = true
        val updatesDir = File(context.cacheDir, UPDATES_DIR_NAME).apply { mkdirs() }
        val finalApk = File(updatesDir, "opentube-tv-${update.versionName}.apk")
        val tempPart = File(updatesDir, "opentube-tv-${update.versionName}.apk.part")

        try {
            // Remove older version APKs & abandoned partial files before downloading.
            cleanupUpdatesDirectory(updatesDir, currentVersion = currentVersionName(), keepVersion = update.versionName)
            if (tempPart.exists()) tempPart.delete()

            // Reuse already-verified complete APK if present.
            if (!isLikelyValidApk(finalApk)) {
                val request = Request.Builder().url(update.apkDownloadUrl).get().build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        _updateError.value = "Download failed (HTTP ${response.code}). Please try again."
                        return@withContext false
                    }
                    val body = response.body ?: run {
                        _updateError.value = "Empty APK response."
                        return@withContext false
                    }
                    val expectedLength = body.contentLength()
                    var bytesWritten = 0L

                    body.byteStream().use { input ->
                        tempPart.outputStream().use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                bytesWritten += read
                            }
                            output.flush()
                        }
                    }

                    if (!isDownloadComplete(bytesWritten, expectedLength)) {
                        tempPart.delete()
                        _updateError.value = "Download incomplete ($bytesWritten bytes). Check Wi-Fi and retry."
                        return@withContext false
                    }
                }

                if (finalApk.exists()) finalApk.delete()
                if (!tempPart.renameTo(finalApk)) {
                    tempPart.copyTo(finalApk, overwrite = true)
                    tempPart.delete()
                }
            }

            if (!isLikelyValidApk(finalApk)) {
                finalApk.delete()
                _updateError.value = "Downloaded file looks invalid. Please retry."
                return@withContext false
            }

            withContext(Dispatchers.Main) {
                launchInstaller(finalApk)
            }
            true
        } catch (t: Throwable) {
            tempPart.delete()
            Log.e(TAG, "Update download failed", t)
            _updateError.value = t.message ?: "Failed to download update."
            false
        } finally {
            _isDownloading.value = false
        }
    }

    private fun promptUnknownSourcesPermission() {
        if (hasPromptedUnknownSources) {
            // Avoid bouncing repeatedly into TvSettings when a TV ROM caches the old permission state.
            _updateError.value =
                "Permission already prompted. If you turned ON 'Install unknown apps', restart OpenTube TV once and try again."
            return
        }
        hasPromptedUnknownSources = true
        val settingsIntent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        if (settingsIntent.resolveActivity(context.packageManager) != null) {
            context.startActivity(settingsIntent)
            _updateError.value =
                "Allow 'Install unknown apps' for OpenTube TV, then return and tap Install Update."
        } else {
            _updateError.value =
                "Enable 'Install unknown apps' for OpenTube TV in TV Settings → Apps, then retry."
        }
    }

    private fun launchInstaller(apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (installIntent.resolveActivity(context.packageManager) != null) {
            context.startActivity(installIntent)
        } else {
            _updateError.value = "No Android package installer available on this TV."
        }
    }

    @Serializable
    private data class GitHubRelease(
        @SerialName("tag_name") val tagName: String,
        val body: String? = null,
        val assets: List<ReleaseAsset> = emptyList()
    )

    @Serializable
    private data class ReleaseAsset(
        val name: String,
        @SerialName("browser_download_url") val downloadUrl: String
    )

    companion object {
        private const val TAG = "AppUpdateChecker"
        private const val UPDATES_DIR_NAME = "updates"
        internal const val MIN_VALID_APK_BYTES = 1_000_000L

        fun isNewerVersion(remote: String, current: String): Boolean {
            val rParts = remote.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
            val cParts = current.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
            val maxLen = maxOf(rParts.size, cParts.size)
            for (i in 0 until maxLen) {
                val r = rParts.getOrElse(i) { 0 }
                val c = cParts.getOrElse(i) { 0 }
                if (r > c) return true
                if (r < c) return false
            }
            return false
        }

        fun isDownloadComplete(bytesWritten: Long, expectedContentLength: Long): Boolean {
            if (bytesWritten < MIN_VALID_APK_BYTES) return false
            return expectedContentLength <= 0L || bytesWritten == expectedContentLength
        }

        fun isLikelyValidApk(file: File): Boolean {
            if (!file.exists() || file.length() < MIN_VALID_APK_BYTES) return false
            // Verify ZIP magic bytes ("PK") so HTML error pages are never handed to PackageInstaller.
            return runCatching {
                file.inputStream().use { input ->
                    val header = ByteArray(2)
                    input.read(header) == 2 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()
                }
            }.getOrDefault(false)
        }

        fun cleanupUpdatesDirectory(
            updatesDir: File,
            currentVersion: String,
            keepVersion: String?
        ) {
            if (!updatesDir.exists() || !updatesDir.isDirectory) return
            val keepFileName = keepVersion?.let { "opentube-tv-$it.apk" }
            updatesDir.listFiles()?.forEach { file ->
                if (!file.isFile) return@forEach
                val name = file.name
                if (name.endsWith(".part")) {
                    file.delete()
                } else if (name.endsWith(".apk")) {
                    if (keepFileName != null && name == keepFileName) {
                        return@forEach
                    }
                    val fileVersion = name.removePrefix("opentube-tv-").removeSuffix(".apk")
                    if (keepVersion != null || !isNewerVersion(fileVersion, currentVersion)) {
                        file.delete()
                    }
                }
            }
        }
    }
}

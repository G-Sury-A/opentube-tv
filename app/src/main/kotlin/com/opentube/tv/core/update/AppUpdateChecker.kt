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
 * Checks GitHub Releases for newer OpenTube TV APKs, downloads them into app cache,
 * and opens Android's standard package installer via FileProvider.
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

    fun currentVersionName(): String {
        return runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
        }.getOrDefault("1.0.0")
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
        _isDownloading.value = true
        try {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val apkFile = File(updatesDir, "opentube-tv-${update.versionName}.apk")

            val request = Request.Builder().url(update.apkDownloadUrl).get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    _updateError.value = "Download failed (HTTP ${response.code})"
                    return@withContext false
                }
                val bytes = response.body?.byteStream() ?: run {
                    _updateError.value = "Empty APK response"
                    return@withContext false
                }
                apkFile.outputStream().use { out -> bytes.copyTo(out) }
            }

            withContext(Dispatchers.Main) {
                launchInstaller(apkFile)
            }
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Update download failed", t)
            _updateError.value = t.message ?: "Failed to download update."
            false
        } finally {
            _isDownloading.value = false
        }
    }

    private fun launchInstaller(apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(settingsIntent)
            _updateError.value = "Allow 'Install unknown apps' for OpenTube TV, then press Update again."
            return
        }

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
        context.startActivity(installIntent)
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
    }
}

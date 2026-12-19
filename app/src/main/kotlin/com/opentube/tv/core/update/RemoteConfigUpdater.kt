package com.opentube.tv.core.update

import android.content.Context
import android.util.Log
import com.opentube.tv.core.config.InnerTubeConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Fetches optional runtime overrides for [InnerTubeConfig] from GitHub so YouTube
 * User-Agent / InnerTube client-version changes can be hot-patched on all devices
 * without waiting for a full APK reinstall.
 */
class RemoteConfigUpdater(
    context: Context,
    private val client: OkHttpClient,
    private val json: Json
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Applies the last cached remote config immediately during app startup. */
    fun applyCachedConfig() {
        val cached = prefs.getString(KEY_CONFIG_JSON, null).orEmpty()
        if (cached.isNotBlank()) {
            applyJson(cached)
        }
    }

    /** Downloads fresh config overrides in the background; fails silently if offline. */
    suspend fun refreshFromRemote(): Boolean = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(InnerTubeConfig.REMOTE_CONFIG_URL)
                .header("Cache-Control", "no-cache")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext false
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) return@withContext false
                if (applyJson(body)) {
                    prefs.edit()
                        .putString(KEY_CONFIG_JSON, body)
                        .putLong(KEY_LAST_FETCH_MS, System.currentTimeMillis())
                        .apply()
                    Log.d(TAG, "Applied remote InnerTube config v=${InnerTubeConfig.INNERTUBE_CLIENT_VERSION}")
                    true
                } else {
                    false
                }
            }
        } catch (t: Throwable) {
            Log.d(TAG, "Remote config refresh skipped: ${t.message}")
            false
        }
    }

    private fun applyJson(raw: String): Boolean {
        return runCatching {
            val parsed = json.decodeFromString<RemoteOverride>(raw)
            parsed.userAgent?.takeIf { it.isNotBlank() }?.let { InnerTubeConfig.DEFAULT_USER_AGENT = it }
            parsed.innerTubeClientName?.takeIf { it.isNotBlank() }?.let { InnerTubeConfig.INNERTUBE_CLIENT_NAME = it }
            parsed.innerTubeClientId?.takeIf { it.isNotBlank() }?.let { InnerTubeConfig.INNERTUBE_CLIENT_ID = it }
            parsed.innerTubeClientVersion?.takeIf { it.isNotBlank() }?.let { InnerTubeConfig.INNERTUBE_CLIENT_VERSION = it }
            parsed.innerTubeUserAgent?.takeIf { it.isNotBlank() }?.let { InnerTubeConfig.INNERTUBE_USER_AGENT = it }
            parsed.androidSdkVersion?.takeIf { it > 0 }?.let { InnerTubeConfig.ANDROID_SDK_VERSION = it }
            parsed.osName?.takeIf { it.isNotBlank() }?.let { InnerTubeConfig.CLIENT_OS_NAME = it }
            parsed.osVersion?.takeIf { it.isNotBlank() }?.let { InnerTubeConfig.CLIENT_OS_VERSION = it }
            parsed.adUrlBlocklist?.takeIf { it.isNotEmpty() }?.let { list ->
                InnerTubeConfig.AD_URL_BLOCKLIST_PATTERNS = list.map { it.lowercase() }
            }
            true
        }.getOrDefault(false)
    }

    @Serializable
    private data class RemoteOverride(
        val userAgent: String? = null,
        val innerTubeClientName: String? = null,
        val innerTubeClientId: String? = null,
        val innerTubeClientVersion: String? = null,
        val innerTubeUserAgent: String? = null,
        val androidSdkVersion: Int? = null,
        val osName: String? = null,
        val osVersion: String? = null,
        val adUrlBlocklist: List<String>? = null
    )

    private companion object {
        const val TAG = "RemoteConfigUpdater"
        const val PREFS_NAME = "opentube_remote_config"
        const val KEY_CONFIG_JSON = "cached_override_json"
        const val KEY_LAST_FETCH_MS = "last_fetch_ms"
    }
}

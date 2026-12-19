package com.opentube.tv.core.config

import java.util.Locale

/**
 * Centralized InnerTube and HTTP client configuration.
 *
 * Values can be overridden at runtime from the remote GitHub JSON config
 * ([com.opentube.tv.core.update.RemoteConfigUpdater]) so YouTube client-version
 * or User-Agent rotations can be patched without rebuilding the APK.
 */
object InnerTubeConfig {

    // Base endpoints
    const val YOUTUBE_BASE_URL = "https://www.youtube.com"
    const val INNERTUBE_BASE_URL = "https://www.youtube.com/youtubei/v1"
    const val INNERTUBE_PLAYER_URL = "$INNERTUBE_BASE_URL/player"

    // Remote config & GitHub release update endpoints
    const val REMOTE_CONFIG_URL =
        "https://raw.githubusercontent.com/G-Sury-A/opentube-tv/main/config/innertube_override.json"
    const val GITHUB_LATEST_RELEASE_URL =
        "https://api.github.com/repos/G-Sury-A/opentube-tv/releases/latest"

    // Mutable runtime-overridable client settings (defaults compiled in)
    @Volatile var DEFAULT_USER_AGENT: String =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36"

    @Volatile var INNERTUBE_CLIENT_NAME: String = "ANDROID_VR"
    @Volatile var INNERTUBE_CLIENT_ID: String = "28"
    @Volatile var INNERTUBE_CLIENT_VERSION: String = "1.60.19"
    @Volatile var INNERTUBE_USER_AGENT: String =
        "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"

    @Volatile var CLIENT_OS_NAME: String = "Android"
    @Volatile var CLIENT_OS_VERSION: String = "12L"
    @Volatile var ANDROID_SDK_VERSION: Int = 32

    // Localization (empty country defaults dynamically to the device locale's region)
    const val ACCEPT_LANGUAGE = "en-US,en;q=0.9"
    const val CONTENT_COUNTRY = ""
    const val LANGUAGE_CODE = "en"

    fun resolvedCountryCode(): String {
        if (CONTENT_COUNTRY.isNotBlank()) return CONTENT_COUNTRY
        return Locale.getDefault().country.ifBlank { "US" }
    }

    // Networking timeouts
    const val CONNECT_TIMEOUT_SECONDS = 15L
    const val READ_TIMEOUT_SECONDS = 20L

    // Ad-related URL / metadata markers filtered out at extraction time
    @Volatile var AD_URL_BLOCKLIST_PATTERNS: List<String> = listOf(
        "adformat=",
        "ad_type=",
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "pagead/",
        "ctier=a"
    )

    fun defaultExtractorHeaders(): Map<String, String> = mapOf(
        "User-Agent" to DEFAULT_USER_AGENT,
        "Accept-Language" to ACCEPT_LANGUAGE
    )

    fun streamPlaybackHeaders(): Map<String, String> = mapOf(
        "User-Agent" to DEFAULT_USER_AGENT,
        "Accept-Language" to ACCEPT_LANGUAGE
    )

    fun mobilePlaybackHeaders(): Map<String, String> = mapOf(
        "User-Agent" to INNERTUBE_USER_AGENT,
        "Accept-Language" to ACCEPT_LANGUAGE
    )

    fun innerTubeHeaders(): Map<String, String> = mapOf(
        "User-Agent" to INNERTUBE_USER_AGENT,
        "Accept-Language" to ACCEPT_LANGUAGE,
        "Content-Type" to "application/json",
        "X-YouTube-Client-Name" to INNERTUBE_CLIENT_ID,
        "X-YouTube-Client-Version" to INNERTUBE_CLIENT_VERSION,
        "Origin" to YOUTUBE_BASE_URL
    )
}

package com.opentube.tv.core.config

/**
 * Centralized InnerTube and HTTP client configuration.
 *
 * Update these constants if YouTube rotates client versions, User-Agent checks,
 * or InnerTube request headers. Used consistently by:
 * 1. [com.opentube.tv.core.network.NewPipeDownloaderImpl]
 * 2. [com.opentube.tv.data.extractor.InnerTubeFallbackClient]
 * 3. Media3 [androidx.media3.datasource.DefaultHttpDataSource.Factory]
 */
object InnerTubeConfig {

    // Base endpoints
    const val YOUTUBE_BASE_URL = "https://www.youtube.com"
    const val INNERTUBE_BASE_URL = "https://www.youtube.com/youtubei/v1"
    const val INNERTUBE_PLAYER_URL = "$INNERTUBE_BASE_URL/player"

    // Shared User-Agent used across extraction and Media3 stream playback
    // Keeping extraction & playback User-Agents aligned helps prevent HTTP 403 CDN rejections.
    const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Safari/537.36"

    // InnerTube fallback client identity (Android VR / TV-compatible unauthenticated client)
    const val INNERTUBE_CLIENT_NAME = "ANDROID_VR"
    const val INNERTUBE_CLIENT_ID = "28"
    const val INNERTUBE_CLIENT_VERSION = "1.60.19"
    const val INNERTUBE_USER_AGENT =
        "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"

    // Device / OS metadata sent in InnerTube context
    const val CLIENT_OS_NAME = "Android"
    const val CLIENT_OS_VERSION = "12L"
    const val ANDROID_SDK_VERSION = 32

    // Localization (empty country defaults dynamically to the device locale's region)
    const val ACCEPT_LANGUAGE = "en-US,en;q=0.9"
    const val CONTENT_COUNTRY = ""
    const val LANGUAGE_CODE = "en"

    fun resolvedCountryCode(): String {
        if (CONTENT_COUNTRY.isNotBlank()) return CONTENT_COUNTRY
        return java.util.Locale.getDefault().country.ifBlank { "US" }
    }

    // Networking timeouts
    const val CONNECT_TIMEOUT_SECONDS = 15L
    const val READ_TIMEOUT_SECONDS = 20L

    // Ad-related URL / metadata markers filtered out at extraction time
    val AD_URL_BLOCKLIST_PATTERNS = listOf(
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

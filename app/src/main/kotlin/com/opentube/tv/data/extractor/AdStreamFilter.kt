package com.opentube.tv.data.extractor

import com.opentube.tv.core.config.InnerTubeConfig

/**
 * Ensures only clean, ad-free direct media URLs reach Media3 ExoPlayer.
 */
object AdStreamFilter {

    fun isCleanStreamUrl(url: String?, isDirectUrl: Boolean = true): Boolean {
        if (!isDirectUrl || url.isNullOrBlank()) return false
        val lower = url.lowercase()
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) return false
        return InnerTubeConfig.AD_URL_BLOCKLIST_PATTERNS.none { pattern ->
            lower.contains(pattern.lowercase())
        }
    }

    fun extractVideoId(urlOrId: String): String {
        val trimmed = urlOrId.trim()
        if (!trimmed.contains("/") && !trimmed.contains("?")) return trimmed

        val watchRegex = Regex("[?&]v=([a-zA-Z0-9_-]{11})")
        watchRegex.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }

        val shortRegex = Regex("youtu\\.be/([a-zA-Z0-9_-]{11})")
        shortRegex.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }

        val shortsRegex = Regex("/shorts/([a-zA-Z0-9_-]{11})")
        shortsRegex.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }

        val embedRegex = Regex("/embed/([a-zA-Z0-9_-]{11})")
        embedRegex.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }

        return trimmed.substringAfterLast("/").substringBefore("?")
    }
}

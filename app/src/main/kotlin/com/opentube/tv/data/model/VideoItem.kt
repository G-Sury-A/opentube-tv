package com.opentube.tv.data.model

import java.util.Locale

data class VideoItem(
    val id: String,
    val title: String,
    val channelName: String,
    val thumbnailUrl: String,
    val durationSeconds: Long,
    val viewCount: Long,
    val publishedText: String = "",
    val isLive: Boolean = false,
    val isShort: Boolean = false,
    val likeCount: Long = -1L,
    val publishedEpochMs: Long = 0L
) {
    fun formattedDuration(): String {
        if (isLive) return "LIVE"
        if (durationSeconds <= 0L) return ""
        val hours = durationSeconds / 3600
        val minutes = (durationSeconds % 3600) / 60
        val seconds = durationSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    fun formattedViews(): String {
        if (isLive) return if (viewCount > 0) "${compactNumber(viewCount)} watching" else "Live now"
        if (viewCount <= 0L) return ""
        return "${compactNumber(viewCount)} views"
    }

    private fun compactNumber(value: Long): String = when {
        value >= 1_000_000_000L -> String.format(Locale.US, "%.1fB", value / 1_000_000_000.0)
        value >= 1_000_000L -> String.format(Locale.US, "%.1fM", value / 1_000_000.0)
        value >= 1_000L -> String.format(Locale.US, "%.1fK", value / 1_000.0)
        else -> value.toString()
    }
}

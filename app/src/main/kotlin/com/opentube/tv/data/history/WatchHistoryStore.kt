package com.opentube.tv.data.history

import android.content.Context
import com.opentube.tv.data.model.VideoItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class WatchHistoryEntry(
    val id: String,
    val title: String,
    val channelName: String,
    val thumbnailUrl: String,
    val durationSeconds: Long,
    val positionMs: Long,
    val durationMs: Long,
    val watchedAtMs: Long
) {
    fun toVideoItem(): VideoItem = VideoItem(
        id = id,
        title = title,
        channelName = channelName,
        thumbnailUrl = thumbnailUrl,
        durationSeconds = durationSeconds,
        viewCount = 0L,
        publishedText = "Watched",
        isLive = false
    )

    fun progressFraction(): Float {
        if (durationMs <= 0L) return 0f
        return (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }
}

/**
 * Local watch history & resume-position store (max 60 items).
 * Also fills the gap since YouTube Data API v3 no longer exposes remote watch history.
 */
class WatchHistoryStore(
    context: Context,
    private val json: Json
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _history = MutableStateFlow(loadFromDisk())
    val history: StateFlow<List<WatchHistoryEntry>> = _history.asStateFlow()

    fun recordProgress(
        videoId: String,
        title: String,
        channelName: String,
        thumbnailUrl: String,
        positionMs: Long,
        durationMs: Long
    ) {
        if (videoId.isBlank()) return
        val existing = _history.value.firstOrNull { it.id == videoId }
        val resolvedDurationMs = if (durationMs > 0L) durationMs else (existing?.durationMs ?: 0L)
        val safeThumb = thumbnailUrl.ifBlank {
            existing?.thumbnailUrl ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
        }

        val entry = WatchHistoryEntry(
            id = videoId,
            title = title.ifBlank { existing?.title.orEmpty() },
            channelName = channelName.ifBlank { existing?.channelName.orEmpty() },
            thumbnailUrl = safeThumb,
            durationSeconds = (resolvedDurationMs / 1000L).coerceAtLeast(0L),
            positionMs = positionMs.coerceAtLeast(0L),
            durationMs = resolvedDurationMs,
            watchedAtMs = System.currentTimeMillis()
        )

        val updated = (listOf(entry) + _history.value.filterNot { it.id == videoId }).take(MAX_ENTRIES)
        _history.value = updated
        saveToDisk(updated)
    }

    fun getResumePositionMs(videoId: String): Long {
        val entry = _history.value.firstOrNull { it.id == videoId } ?: return 0L
        // Don't resume if the user already watched >= 95% of the video.
        if (entry.durationMs > 0L && entry.positionMs >= (entry.durationMs * 0.95).toLong()) {
            return 0L
        }
        return if (entry.positionMs >= 5_000L) entry.positionMs else 0L
    }

    fun clear() {
        _history.value = emptyList()
        prefs.edit().remove(KEY_HISTORY_JSON).apply()
    }

    private fun loadFromDisk(): List<WatchHistoryEntry> {
        val raw = prefs.getString(KEY_HISTORY_JSON, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<WatchHistoryEntry>>(raw)
        }.getOrDefault(emptyList())
    }

    private fun saveToDisk(entries: List<WatchHistoryEntry>) {
        runCatching {
            val encoded = json.encodeToString(entries)
            prefs.edit().putString(KEY_HISTORY_JSON, encoded).apply()
        }
    }

    private companion object {
        const val PREFS_NAME = "opentube_watch_history"
        const val KEY_HISTORY_JSON = "history_json"
        const val MAX_ENTRIES = 60
    }
}

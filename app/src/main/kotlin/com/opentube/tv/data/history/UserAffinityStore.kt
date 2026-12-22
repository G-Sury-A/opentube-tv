package com.opentube.tv.data.history

import android.content.Context
import com.opentube.tv.data.ranking.ChannelAffinity
import com.opentube.tv.data.ranking.RecommendationEngine
import com.opentube.tv.data.ranking.TopicAffinity
import com.opentube.tv.data.ranking.UserAffinitySnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class PersistedChannelAffinity(
    val channelName: String,
    val videoWatchCount: Int = 0,
    val videoCompletionSum: Double = 0.0,
    val videoWatchTimeMs: Long = 0L,
    val lastVideoWatchMs: Long = 0L,
    val shortsWatchCount: Int = 0,
    val shortsCompletionSum: Double = 0.0,
    val shortsWatchTimeMs: Long = 0L,
    val lastShortWatchMs: Long = 0L
) {
    fun toModel(): ChannelAffinity = ChannelAffinity(
        channelName = channelName,
        videoWatchCount = videoWatchCount,
        videoCompletionSum = videoCompletionSum,
        videoWatchTimeMs = videoWatchTimeMs,
        lastVideoWatchMs = lastVideoWatchMs,
        shortsWatchCount = shortsWatchCount,
        shortsCompletionSum = shortsCompletionSum,
        shortsWatchTimeMs = shortsWatchTimeMs,
        lastShortWatchMs = lastShortWatchMs
    )
}

@Serializable
data class PersistedTopicAffinity(
    val weight: Double = 0.0,
    val lastInteractionMs: Long = 0L
) {
    fun toModel(): TopicAffinity = TopicAffinity(weight = weight, lastInteractionMs = lastInteractionMs)
}

@Serializable
private data class PersistedAffinityState(
    val channels: Map<String, PersistedChannelAffinity> = emptyMap(),
    val topics: Map<String, PersistedTopicAffinity> = emptyMap(),
    val recentSearches: List<String> = emptyList(),
    val subscribedChannels: List<String> = emptyList(),
    val viewedShortIds: List<String> = emptyList()
)

/**
 * Tracks per-channel long-form vs. Shorts viewing habits, topic interests,
 * recent searches, and subscribed channels locally so recommendations and
 * Shorts prioritization adapt continuously to the user.
 */
class UserAffinityStore(
    context: Context,
    private val json: Json
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private var state: PersistedAffinityState = loadFromDisk()

    private val _snapshot = MutableStateFlow(state.toSnapshot())
    val snapshot: StateFlow<UserAffinitySnapshot> = _snapshot.asStateFlow()

    // Track per-video session credit so periodic 5-second progress saves don't inflate watchCount.
    private val creditedVideoIds = mutableSetOf<String>()
    private val creditedShortIds = mutableSetOf<String>()

    fun seedFromWatchHistoryIfEmpty(entries: List<WatchHistoryEntry>) {
        if (state.channels.isNotEmpty() || entries.isEmpty()) return
        val channels = LinkedHashMap<String, PersistedChannelAffinity>()
        val topics = LinkedHashMap<String, PersistedTopicAffinity>()
        entries.forEach { entry ->
            val completion = if (entry.durationMs > 0L) {
                (entry.positionMs.toDouble() / entry.durationMs.toDouble()).coerceIn(0.05, 1.0)
            } else {
                0.5
            }
            val isShortLike = entry.durationSeconds in 1L..65L
            val channelKey = RecommendationEngine.normalizeChannel(entry.channelName)
            if (channelKey.isNotBlank()) {
                val prev = channels[channelKey] ?: PersistedChannelAffinity(channelName = entry.channelName)
                channels[channelKey] = if (isShortLike) {
                    prev.copy(
                        shortsWatchCount = prev.shortsWatchCount + 1,
                        shortsCompletionSum = prev.shortsCompletionSum + completion,
                        shortsWatchTimeMs = prev.shortsWatchTimeMs + entry.positionMs.coerceAtLeast(0L),
                        lastShortWatchMs = maxOf(prev.lastShortWatchMs, entry.watchedAtMs)
                    )
                } else {
                    prev.copy(
                        videoWatchCount = prev.videoWatchCount + 1,
                        videoCompletionSum = prev.videoCompletionSum + completion,
                        videoWatchTimeMs = prev.videoWatchTimeMs + entry.positionMs.coerceAtLeast(0L),
                        lastVideoWatchMs = maxOf(prev.lastVideoWatchMs, entry.watchedAtMs)
                    )
                }
            }
            RecommendationEngine.extractKeywords(entry.title).forEach { keyword ->
                val prev = topics[keyword]
                topics[keyword] = PersistedTopicAffinity(
                    weight = (prev?.weight ?: 0.0) + completion,
                    lastInteractionMs = maxOf(prev?.lastInteractionMs ?: 0L, entry.watchedAtMs)
                )
            }
        }
        updateState(state.copy(channels = channels, topics = trimTopics(topics)))
    }

    @Synchronized
    fun recordVideoWatch(
        videoId: String,
        channelName: String,
        title: String,
        positionMs: Long,
        durationMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (videoId.isBlank()) return
        val completion = if (durationMs > 0L) {
            (positionMs.toDouble() / durationMs.toDouble()).coerceIn(0.0, 1.0)
        } else {
            0.25
        }
        val firstCredit = creditedVideoIds.add(videoId)
        val channels = state.channels.toMutableMap()
        val channelKey = RecommendationEngine.normalizeChannel(channelName)
        if (channelKey.isNotBlank()) {
            val prev = channels[channelKey] ?: PersistedChannelAffinity(channelName = channelName)
            channels[channelKey] = prev.copy(
                channelName = channelName.ifBlank { prev.channelName },
                videoWatchCount = prev.videoWatchCount + if (firstCredit) 1 else 0,
                videoCompletionSum = if (firstCredit) {
                    prev.videoCompletionSum + completion
                } else {
                    // Gently lift completion sum as the user watches further into the video.
                    prev.videoCompletionSum + (completion * 0.08).coerceAtMost(0.1)
                },
                videoWatchTimeMs = prev.videoWatchTimeMs + if (firstCredit) positionMs.coerceAtLeast(0L) else 5_000L,
                lastVideoWatchMs = nowMs
            )
        }

        val topics = state.topics.toMutableMap()
        if (firstCredit || completion >= 0.4) {
            val delta = if (firstCredit) 0.8 + completion else 0.15
            RecommendationEngine.extractKeywords(title).forEach { keyword ->
                val prev = topics[keyword]
                topics[keyword] = PersistedTopicAffinity(
                    weight = (prev?.weight ?: 0.0) + delta,
                    lastInteractionMs = nowMs
                )
            }
        }

        updateState(state.copy(channels = trimChannels(channels), topics = trimTopics(topics)))
    }

    @Synchronized
    fun recordShortWatch(
        videoId: String,
        channelName: String,
        title: String,
        watchDurationMs: Long,
        durationMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (videoId.isBlank()) return
        val completion = if (durationMs > 0L) {
            (watchDurationMs.toDouble() / durationMs.toDouble()).coerceIn(0.05, 1.5)
        } else {
            (watchDurationMs.toDouble() / 30_000.0).coerceIn(0.1, 1.2)
        }
        val firstCredit = creditedShortIds.add(videoId)
        val channels = state.channels.toMutableMap()
        val channelKey = RecommendationEngine.normalizeChannel(channelName)
        if (channelKey.isNotBlank()) {
            val prev = channels[channelKey] ?: PersistedChannelAffinity(channelName = channelName)
            channels[channelKey] = prev.copy(
                channelName = channelName.ifBlank { prev.channelName },
                shortsWatchCount = prev.shortsWatchCount + if (firstCredit) 1 else 0,
                shortsCompletionSum = if (firstCredit) {
                    prev.shortsCompletionSum + completion.coerceAtMost(1.0)
                } else {
                    prev.shortsCompletionSum + 0.15
                },
                shortsWatchTimeMs = prev.shortsWatchTimeMs + watchDurationMs.coerceAtLeast(0L),
                lastShortWatchMs = nowMs
            )
        }

        val topics = state.topics.toMutableMap()
        RecommendationEngine.extractKeywords(title).forEach { keyword ->
            val prev = topics[keyword]
            topics[keyword] = PersistedTopicAffinity(
                weight = (prev?.weight ?: 0.0) + (0.6 + completion.coerceAtMost(1.0) * 0.6),
                lastInteractionMs = nowMs
            )
        }

        updateState(
            state.copy(
                channels = trimChannels(channels),
                topics = trimTopics(topics),
                viewedShortIds = addViewedShortId(state.viewedShortIds, videoId)
            )
        )
    }

    @Synchronized
    fun markShortViewed(videoId: String) {
        if (videoId.isBlank()) return
        if (state.viewedShortIds.firstOrNull() == videoId) return
        val updated = addViewedShortId(state.viewedShortIds, videoId)
        if (updated == state.viewedShortIds) return
        updateState(state.copy(viewedShortIds = updated))
    }

    private fun addViewedShortId(current: List<String>, videoId: String): List<String> {
        return (listOf(videoId) + current.filterNot { it == videoId }).take(MAX_VIEWED_SHORTS)
    }

    @Synchronized
    fun recordSearch(query: String, nowMs: Long = System.currentTimeMillis()) {
        val clean = query.trim()
        if (clean.length < 2) return
        val updatedSearches = (listOf(clean) + state.recentSearches.filterNot {
            it.equals(clean, ignoreCase = true)
        }).take(MAX_RECENT_SEARCHES)

        val topics = state.topics.toMutableMap()
        RecommendationEngine.extractKeywords(clean).forEach { keyword ->
            val prev = topics[keyword]
            topics[keyword] = PersistedTopicAffinity(
                weight = (prev?.weight ?: 0.0) + 1.0,
                lastInteractionMs = nowMs
            )
        }
        updateState(state.copy(recentSearches = updatedSearches, topics = trimTopics(topics)))
    }

    @Synchronized
    fun updateSubscribedChannels(channelNames: Collection<String>) {
        val cleaned = channelNames
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { RecommendationEngine.normalizeChannel(it) }
            .take(100)
        if (cleaned == state.subscribedChannels) return
        updateState(state.copy(subscribedChannels = cleaned))
    }

    fun getRecentSearches(): List<String> = state.recentSearches

    fun clear() {
        creditedVideoIds.clear()
        creditedShortIds.clear()
        updateState(PersistedAffinityState())
    }

    private fun updateState(newState: PersistedAffinityState) {
        state = newState
        _snapshot.value = newState.toSnapshot()
        saveToDisk(newState)
    }

    private fun trimTopics(topics: Map<String, PersistedTopicAffinity>): Map<String, PersistedTopicAffinity> {
        if (topics.size <= MAX_TOPICS) return topics
        return topics.entries
            .sortedByDescending { it.value.weight * 0.7 + (it.value.lastInteractionMs / 1e13) }
            .take(MAX_TOPICS)
            .associate { it.key to it.value }
    }

    private fun trimChannels(channels: Map<String, PersistedChannelAffinity>): Map<String, PersistedChannelAffinity> {
        if (channels.size <= MAX_CHANNELS) return channels
        return channels.entries
            .sortedByDescending {
                maxOf(it.value.lastVideoWatchMs, it.value.lastShortWatchMs)
            }
            .take(MAX_CHANNELS)
            .associate { it.key to it.value }
    }

    private fun PersistedAffinityState.toSnapshot(): UserAffinitySnapshot = UserAffinitySnapshot(
        channels = channels.mapValues { it.value.toModel() },
        topics = topics.mapValues { it.value.toModel() },
        recentSearches = recentSearches,
        subscribedChannels = subscribedChannels.map { RecommendationEngine.normalizeChannel(it) }.toSet(),
        subscribedChannelDisplayNames = subscribedChannels,
        viewedShortIds = viewedShortIds.toSet()
    )

    private fun loadFromDisk(): PersistedAffinityState {
        val raw = prefs.getString(KEY_AFFINITY_JSON, null).orEmpty()
        if (raw.isBlank()) return PersistedAffinityState()
        return runCatching {
            json.decodeFromString<PersistedAffinityState>(raw)
        }.getOrDefault(PersistedAffinityState())
    }

    private fun saveToDisk(newState: PersistedAffinityState) {
        runCatching {
            val encoded = json.encodeToString(newState)
            prefs.edit().putString(KEY_AFFINITY_JSON, encoded).apply()
        }
    }

    private companion object {
        const val PREFS_NAME = "opentube_user_affinity"
        const val KEY_AFFINITY_JSON = "affinity_json"
        const val MAX_TOPICS = 120
        const val MAX_CHANNELS = 100
        const val MAX_RECENT_SEARCHES = 20
        const val MAX_VIEWED_SHORTS = 500
    }
}

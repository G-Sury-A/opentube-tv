package com.opentube.tv.data.ranking

import com.opentube.tv.core.config.RecommendationConfig
import com.opentube.tv.data.model.ForYouSection
import com.opentube.tv.data.model.VideoItem
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow

data class ChannelAffinity(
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
    val totalWatchCount: Int get() = videoWatchCount + shortsWatchCount

    /** True when the user watches this channel's Shorts more often than its long-form videos. */
    val isShortsPreferred: Boolean get() = shortsWatchCount > videoWatchCount && shortsWatchCount >= 1

    /** Smoothed ratio in (0, 1): > 0.5 means Shorts are watched more than videos. */
    val shortsPreferenceRatio: Double
        get() = (shortsWatchCount + 0.5) / (shortsWatchCount + videoWatchCount + 1.0)

    val avgVideoCompletion: Double
        get() = if (videoWatchCount > 0) (videoCompletionSum / videoWatchCount).coerceIn(0.0, 1.0) else 0.0

    val avgShortCompletion: Double
        get() = if (shortsWatchCount > 0) (shortsCompletionSum / shortsWatchCount).coerceIn(0.0, 1.0) else 0.0
}

data class TopicAffinity(
    val weight: Double = 0.0,
    val lastInteractionMs: Long = 0L
)

data class UserAffinitySnapshot(
    val channels: Map<String, ChannelAffinity> = emptyMap(),
    val topics: Map<String, TopicAffinity> = emptyMap(),
    val recentSearches: List<String> = emptyList(),
    val subscribedChannels: Set<String> = emptySet(),
    val subscribedChannelDisplayNames: List<String> = emptyList(),
    val viewedShortIds: Set<String> = emptySet()
) {
    val isEmpty: Boolean get() = channels.isEmpty() && topics.isEmpty() && subscribedChannels.isEmpty()
}

data class SearchScoreBreakdown(
    val accuracyScore: Double,
    val recommendationScore: Double,
    val qualityScore: Double,
    val finalScore: Double
)

/**
 * Pure-Kotlin recommendation, Shorts prioritization, and weighted search ranking engine.
 * Designed with zero Android dependencies so every ranking rule is directly unit-testable.
 */
object RecommendationEngine {

    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "that", "this", "from", "you", "your", "are",
        "was", "were", "have", "has", "had", "not", "but", "all", "can", "how",
        "why", "what", "when", "where", "who", "will", "just", "out", "new", "official",
        "video", "videos", "full", "episode", "watch", "live", "part", "shorts", "short",
        "hd", "4k", "1080p", "2024", "2025", "2026", "into", "over", "about", "more",
        "than", "its", "our", "they", "their", "been", "one", "two", "best", "top"
    )

    private val NON_ALNUM_REGEX = Regex("[^a-z0-9\\s]")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val RELATIVE_AGE_REGEX = Regex("(\\d+)\\s+(second|minute|hour|day|week|month|year)s?\\s+ago")

    fun normalizeText(input: String): String {
        return input
            .lowercase()
            .replace(NON_ALNUM_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
    }

    fun normalizeChannel(channelName: String): String {
        return normalizeText(channelName)
            .removeSuffix(" topic")
            .removeSuffix(" official")
            .trim()
    }

    fun extractKeywords(text: String): List<String> {
        val normalized = normalizeText(text)
        if (normalized.isBlank()) return emptyList()
        return normalized
            .split(" ")
            .filter { token ->
                token.length >= 3 && token !in STOP_WORDS && token.any { it.isLetter() }
            }
            .distinct()
    }

    fun isLegacyEnglishReliableChannel(channelName: String): Boolean {
        val normalized = normalizeChannel(channelName)
        if (normalized.isBlank()) return false
        return normalized in RecommendationConfig.LEGACY_ENGLISH_RELIABLE_CHANNELS
    }

    /**
     * Heuristic favoring English-script titles/channels for the opening reliable English Shorts mix.
     */
    fun isLikelyEnglish(item: VideoItem): Boolean {
        val combined = "${item.title} ${item.channelName}"
        val letters = combined.filter { it.isLetter() }
        if (letters.isEmpty()) return true
        val latinCount = letters.count { it in 'a'..'z' || it in 'A'..'Z' }
        return (latinCount.toDouble() / letters.length.toDouble()) >= 0.78
    }

    /**
     * True when the item qualifies as a vertical/short-form clip suitable for the Shorts shelf and player.
     */
    fun isShortCandidate(item: VideoItem): Boolean {
        if (item.isLive) return false
        if (item.durationSeconds > RecommendationConfig.SHORTS_MAX_DURATION_SECONDS) return false
        if (item.isShort) return true
        if (item.durationSeconds in 1L..RecommendationConfig.SHORTS_STRONG_DURATION_SECONDS) return true
        val lowerTitle = item.title.lowercase()
        return item.durationSeconds in 1L..RecommendationConfig.SHORTS_MAX_DURATION_SECONDS &&
            (lowerTitle.contains("#shorts") || lowerTitle.contains("#short"))
    }

    fun decayFactor(timestampMs: Long, nowMs: Long, halfLifeDays: Double = RecommendationConfig.AFFINITY_HALF_LIFE_DAYS): Double {
        if (timestampMs <= 0L || nowMs <= timestampMs) return 1.0
        val ageDays = (nowMs - timestampMs) / 86_400_000.0
        return 0.5.pow(ageDays / halfLifeDays)
    }

    fun qualityScore(video: VideoItem, nowMs: Long = System.currentTimeMillis()): Double {
        val views = video.viewCount.coerceAtLeast(0L)
        val viewsScore = if (views <= 0L) {
            0.15
        } else {
            ((log10(views + 1.0) - 2.0) / 5.5).coerceIn(0.0, 1.0)
        }

        if (video.likeCount >= 0L && views > 0L) {
            val likeRatio = video.likeCount.toDouble() / views.toDouble()
            // 8% like/view ratio saturates engagement score at 1.0.
            val engagementScore = (likeRatio / 0.08).coerceIn(0.0, 1.0)
            return (0.62 * viewsScore + 0.38 * engagementScore).coerceIn(0.0, 1.0)
        }

        val freshness = freshnessScore(video, nowMs)
        return (0.78 * viewsScore + 0.22 * freshness).coerceIn(0.0, 1.0)
    }

    fun freshnessScore(video: VideoItem, nowMs: Long = System.currentTimeMillis()): Double {
        if (video.publishedEpochMs > 0L && nowMs >= video.publishedEpochMs) {
            val ageHours = (nowMs - video.publishedEpochMs) / 3_600_000.0
            return when {
                ageHours <= 24 -> 1.0
                ageHours <= 72 -> 0.88
                ageHours <= 24 * 7 -> 0.72
                ageHours <= 24 * 30 -> 0.52
                ageHours <= 24 * 180 -> 0.34
                else -> 0.20
            }
        }
        val lower = video.publishedText.lowercase()
        val match = RELATIVE_AGE_REGEX.find(lower) ?: return 0.45
        val amount = match.groupValues[1].toIntOrNull() ?: return 0.45
        val unit = match.groupValues[2]
        val approxHours = when (unit) {
            "second", "minute" -> 1.0
            "hour" -> amount.toDouble()
            "day" -> amount * 24.0
            "week" -> amount * 24.0 * 7.0
            "month" -> amount * 24.0 * 30.0
            "year" -> amount * 24.0 * 365.0
            else -> 24.0 * 60.0
        }
        return when {
            approxHours <= 24 -> 1.0
            approxHours <= 72 -> 0.88
            approxHours <= 24 * 7 -> 0.72
            approxHours <= 24 * 30 -> 0.52
            approxHours <= 24 * 180 -> 0.34
            else -> 0.20
        }
    }

    fun topicOverlapScore(title: String, snapshot: UserAffinitySnapshot, nowMs: Long): Double {
        if (snapshot.topics.isEmpty()) return 0.0
        val keywords = extractKeywords(title)
        if (keywords.isEmpty()) return 0.0
        var sum = 0.0
        keywords.forEach { keyword ->
            val topic = snapshot.topics[keyword] ?: return@forEach
            val decayed = topic.weight * decayFactor(topic.lastInteractionMs, nowMs)
            sum += ln(1.0 + decayed.coerceAtLeast(0.0))
        }
        return (sum / 3.2).coerceIn(0.0, 1.0)
    }

    fun scoreVideo(
        video: VideoItem,
        snapshot: UserAffinitySnapshot,
        watchedIds: Set<String> = emptySet(),
        nowMs: Long = System.currentTimeMillis()
    ): Double {
        val channelKey = normalizeChannel(video.channelName)
        val affinity = snapshot.channels[channelKey]
        val channelScore = if (affinity != null && affinity.videoWatchCount > 0) {
            val decayedCount = affinity.videoWatchCount * decayFactor(affinity.lastVideoWatchMs, nowMs)
            val volume = (ln(1.0 + decayedCount) / ln(10.0)).coerceIn(0.0, 1.0)
            (0.65 * volume + 0.35 * affinity.avgVideoCompletion).coerceIn(0.0, 1.0)
        } else if (affinity != null && affinity.shortsWatchCount > 0) {
            // Smaller bridge signal if user only watched Shorts from this channel so far.
            val decayedCount = affinity.shortsWatchCount * decayFactor(affinity.lastShortWatchMs, nowMs)
            (ln(1.0 + decayedCount) / ln(12.0)).coerceIn(0.0, 1.0) * 0.45
        } else {
            0.0
        }

        val topicScore = topicOverlapScore(video.title, snapshot, nowMs)
        val subBoost = if (channelKey in snapshot.subscribedChannels) RecommendationConfig.VIDEO_SUBSCRIPTION_BOOST else 0.0
        val quality = qualityScore(video, nowMs)
        val freshness = freshnessScore(video, nowMs)

        // Keep long-form video rows clean by demoting already-watched videos and short-form clips.
        val watchedPenalty = if (video.id in watchedIds) 0.55 else 0.0
        val shortPenalty = if (video.isShort || video.durationSeconds in 1L..59L) 0.42 else 0.0

        return (
            RecommendationConfig.VIDEO_CHANNEL_AFFINITY_WEIGHT * channelScore +
                RecommendationConfig.VIDEO_TOPIC_OVERLAP_WEIGHT * topicScore +
                RecommendationConfig.VIDEO_QUALITY_WEIGHT * quality +
                RecommendationConfig.VIDEO_FRESHNESS_WEIGHT * freshness +
                subBoost -
                watchedPenalty -
                shortPenalty
            )
    }

    /**
     * Scores a Short for the dedicated Shorts shelf.
     * Explicitly prioritizes:
     * 1. English highly reliable legacy channels
     * 2. High-quality Shorts (strong views + engagement) from channels normally viewed by the user
     * 3. Extra boost to channels whose Shorts are viewed more than their long-form videos.
     */
    fun scoreShort(
        short: VideoItem,
        snapshot: UserAffinitySnapshot,
        watchedIds: Set<String> = emptySet(),
        nowMs: Long = System.currentTimeMillis()
    ): Double {
        val channelKey = normalizeChannel(short.channelName)
        val affinity = snapshot.channels[channelKey]
        val isLegacyEnglish = isLegacyEnglishReliableChannel(short.channelName) && isLikelyEnglish(short)
        val isSubscribed = channelKey in snapshot.subscribedChannels
        val quality = qualityScore(short, nowMs)

        val channelAffinityScore = if (affinity != null && affinity.totalWatchCount > 0) {
            val latestMs = maxOf(affinity.lastShortWatchMs, affinity.lastVideoWatchMs)
            val decayedTotal = affinity.totalWatchCount * decayFactor(latestMs, nowMs)
            val volume = (ln(1.0 + decayedTotal) / ln(10.0)).coerceIn(0.0, 1.0)
            val completion = when {
                affinity.shortsWatchCount > 0 -> affinity.avgShortCompletion
                else -> affinity.avgVideoCompletion
            }
            // High-quality shorts from normally viewed channels get amplified by view/engagement quality.
            (0.55 * volume + 0.25 * completion + 0.20 * quality).coerceIn(0.0, 1.0)
        } else {
            0.0
        }

        // Explicit weighting rule: reward channels whose Shorts are watched more than their videos.
        val shortsPreferenceBonus = if (affinity != null && affinity.shortsWatchCount > 0) {
            val ratioDelta = (affinity.shortsPreferenceRatio - 0.5).coerceAtLeast(0.0) * 2.0
            val explicitExtra = if (affinity.isShortsPreferred) 0.14 else 0.0
            (ratioDelta * RecommendationConfig.SHORTS_PREFERENCE_RATIO_BOOST) + explicitExtra
        } else {
            0.0
        }

        // Extra weighting for repeatedly watched channels (totalWatchCount >= 2 or shortsWatchCount >= 2).
        val repeatedWatchBonus = if (affinity != null && affinity.totalWatchCount >= 2) {
            val decayedRepeats = (affinity.totalWatchCount - 1) *
                decayFactor(maxOf(affinity.lastShortWatchMs, affinity.lastVideoWatchMs), nowMs)
            (ln(1.0 + decayedRepeats) / ln(8.0)).coerceIn(0.0, 1.0) *
                RecommendationConfig.SHORTS_REPEATED_WATCH_BOOST
        } else {
            0.0
        }

        // Extra weighting when the user is both subscribed AND repeatedly watches this channel.
        val subAndRepeatBonus = if (isSubscribed && affinity != null && affinity.totalWatchCount >= 2) {
            0.12
        } else {
            0.0
        }

        val legacyBoost = if (isLegacyEnglish) RecommendationConfig.SHORTS_LEGACY_CHANNEL_BOOST else 0.0
        val subBoost = if (isSubscribed) RecommendationConfig.SHORTS_SUBSCRIPTION_BOOST else 0.0
        val topicScore = topicOverlapScore(short.title, snapshot, nowMs)
        val englishBonus = if (isLikelyEnglish(short)) RecommendationConfig.SHORTS_ENGLISH_BONUS else -0.10
        val explicitShortBonus = if (short.isShort) 0.08 else 0.0

        val lowViewPenalty = if (
            short.viewCount in 1L until 5_000L &&
            (affinity == null || affinity.totalWatchCount == 0) &&
            !isSubscribed &&
            !isLegacyEnglish
        ) {
            RecommendationConfig.SHORTS_LOW_VIEW_PENALTY
        } else {
            0.0
        }
        val watchedPenalty = if (short.id in watchedIds) 0.50 else 0.0

        return (
            legacyBoost +
                RecommendationConfig.SHORTS_USER_CHANNEL_AFFINITY_WEIGHT * channelAffinityScore +
                shortsPreferenceBonus +
                repeatedWatchBonus +
                subAndRepeatBonus +
                RecommendationConfig.SHORTS_QUALITY_WEIGHT * quality +
                RecommendationConfig.SHORTS_TOPIC_OVERLAP_WEIGHT * topicScore +
                subBoost +
                englishBonus +
                explicitShortBonus -
                lowViewPenalty -
                watchedPenalty
            )
    }

    /**
     * Ranks and interleaves Shorts so opening shelves cleanly mix:
     * - English highly reliable legacy channels
     * - High-quality Shorts from user-viewed channels (with extra boost for Shorts-first channels)
     * - Remaining high-engagement English Shorts.
     */
    fun rankAndInterleaveShorts(
        candidates: List<VideoItem>,
        snapshot: UserAffinitySnapshot,
        watchedIds: Set<String> = emptySet(),
        nowMs: Long = System.currentTimeMillis(),
        excludeWatched: Boolean = true
    ): List<VideoItem> {
        val allExcluded = if (excludeWatched) watchedIds + snapshot.viewedShortIds else emptySet()
        val uniqueCandidates = candidates
            .filter { isShortCandidate(it) }
            .distinctBy { it.id }
            .let { list ->
                if (allExcluded.isNotEmpty()) list.filterNot { it.id in allExcluded } else list
            }

        val legacyPool = ArrayDeque<VideoItem>()
        val userPool = ArrayDeque<VideoItem>()
        val otherPool = ArrayDeque<VideoItem>()

        uniqueCandidates
            .map { item -> item to scoreShort(item, snapshot, watchedIds, nowMs) }
            .sortedByDescending { it.second }
            .forEach { (item, _) ->
                val channelKey = normalizeChannel(item.channelName)
                val affinity = snapshot.channels[channelKey]
                val isUserChannel = (affinity != null && affinity.totalWatchCount > 0) ||
                    channelKey in snapshot.subscribedChannels
                val isLegacyEnglish = isLegacyEnglishReliableChannel(item.channelName) && isLikelyEnglish(item)

                when {
                    // If user frequently watches a channel whose Shorts outperform videos, prioritize it in userPool.
                    isUserChannel && (item.viewCount >= RecommendationConfig.SHORTS_MIN_QUALITY_VIEWS || affinity?.isShortsPreferred == true) -> {
                        userPool.addLast(item)
                    }
                    isLegacyEnglish -> legacyPool.addLast(item)
                    isUserChannel -> userPool.addLast(item)
                    else -> otherPool.addLast(item)
                }
            }

        val interleaved = mutableListOf<VideoItem>()
        // Give subscribed & repeatedly watched channels the bigger share (2:1 vs legacy English anchor).
        val userRatio = RecommendationConfig.SHORTS_USER_TO_LEGACY_INTERLEAVE_RATIO
        while (userPool.isNotEmpty() || legacyPool.isNotEmpty()) {
            repeat(userRatio) {
                if (userPool.isNotEmpty()) interleaved.add(userPool.removeFirst())
            }
            if (legacyPool.isNotEmpty()) interleaved.add(legacyPool.removeFirst())
        }
        while (otherPool.isNotEmpty()) {
            interleaved.add(otherPool.removeFirst())
        }
        return applyDiversity(interleaved)
    }

    fun rankVideos(
        candidates: List<VideoItem>,
        snapshot: UserAffinitySnapshot,
        watchedIds: Set<String> = emptySet(),
        nowMs: Long = System.currentTimeMillis()
    ): List<VideoItem> {
        val sorted = candidates
            .distinctBy { it.id }
            .sortedByDescending { scoreVideo(it, snapshot, watchedIds, nowMs) }
        return applyDiversity(sorted)
    }

    fun computeSearchBreakdown(
        query: String,
        candidate: VideoItem,
        snapshot: UserAffinitySnapshot,
        nowMs: Long = System.currentTimeMillis()
    ): SearchScoreBreakdown {
        val accuracy = computeAccuracyScore(query, candidate)
        val recommendation = computeSearchRecommendationScore(query, candidate, snapshot, nowMs)
        val quality = qualityScore(candidate, nowMs)
        val finalScore = (
            RecommendationConfig.SEARCH_WEIGHT_ACCURACY * accuracy +
                RecommendationConfig.SEARCH_WEIGHT_RECOMMENDATION * recommendation +
                RecommendationConfig.SEARCH_WEIGHT_QUALITY * quality
            )
        return SearchScoreBreakdown(
            accuracyScore = accuracy,
            recommendationScore = recommendation,
            qualityScore = quality,
            finalScore = finalScore
        )
    }

    fun rankSearchResults(
        query: String,
        candidates: List<VideoItem>,
        snapshot: UserAffinitySnapshot,
        nowMs: Long = System.currentTimeMillis()
    ): List<VideoItem> {
        if (query.isBlank()) return rankVideos(candidates, snapshot, emptySet(), nowMs)
        val ranked = candidates
            .distinctBy { it.id }
            .sortedByDescending { computeSearchBreakdown(query, it, snapshot, nowMs).finalScore }
        return applyDiversity(ranked)
    }

    private fun computeAccuracyScore(query: String, candidate: VideoItem): Double {
        val cleanQuery = normalizeText(query)
        if (cleanQuery.isBlank()) return 0.5
        val queryTokens = cleanQuery.split(" ").filter { it.isNotBlank() }.distinct()
        if (queryTokens.isEmpty()) return 0.5

        val cleanTitle = normalizeText(candidate.title)
        val titleTokens = cleanTitle.split(" ").filter { it.isNotBlank() }.toSet()
        val cleanChannel = normalizeChannel(candidate.channelName)

        var score = 0.0
        if (cleanTitle.contains(cleanQuery)) {
            score += 0.42
        }
        if (cleanTitle.startsWith(cleanQuery)) {
            score += 0.12
        }

        val titleHits = queryTokens.count { it in titleTokens }
        val tokenCoverage = titleHits.toDouble() / queryTokens.size.toDouble()
        score += tokenCoverage * 0.30

        // Ordered token match bonus (e.g., "kotlin compose tv" appearing in order in title).
        if (queryTokens.size >= 2 && containsInOrder(cleanTitle, queryTokens)) {
            score += 0.08
        }

        // Exact/high overlap with channel name matters strongly for creator searches.
        if (cleanChannel == cleanQuery || cleanChannel.contains(cleanQuery)) {
            score += 0.24
        } else {
            val channelTokens = cleanChannel.split(" ").toSet()
            val channelHits = queryTokens.count { it in channelTokens }
            if (channelHits > 0) {
                score += (channelHits.toDouble() / queryTokens.size.toDouble()) * 0.12
            }
        }

        return score.coerceIn(0.0, 1.0)
    }

    private fun computeSearchRecommendationScore(
        query: String,
        candidate: VideoItem,
        snapshot: UserAffinitySnapshot,
        nowMs: Long
    ): Double {
        val channelKey = normalizeChannel(candidate.channelName)
        val affinity = snapshot.channels[channelKey]
        val queryWantsShorts = query.contains("short", ignoreCase = true) || candidate.isShort

        val channelScore = if (affinity != null && affinity.totalWatchCount > 0) {
            val latest = maxOf(affinity.lastVideoWatchMs, affinity.lastShortWatchMs)
            val decayedCount = affinity.totalWatchCount * decayFactor(latest, nowMs)
            val volume = (ln(1.0 + decayedCount) / ln(10.0)).coerceIn(0.0, 1.0)
            val prefBonus = if (queryWantsShorts && affinity.isShortsPreferred) 0.22 else 0.0
            (volume * 0.8 + prefBonus).coerceIn(0.0, 1.0)
        } else {
            0.0
        }

        val topicScore = topicOverlapScore(candidate.title, snapshot, nowMs)
        val subScore = if (channelKey in snapshot.subscribedChannels) 0.30 else 0.0
        val legacyBonus = if (candidate.isShort && isLegacyEnglishReliableChannel(candidate.channelName)) 0.15 else 0.0

        return (0.48 * channelScore + 0.30 * topicScore + subScore + legacyBonus).coerceIn(0.0, 1.0)
    }

    private fun containsInOrder(text: String, tokens: List<String>): Boolean {
        var cursor = 0
        for (token in tokens) {
            val idx = text.indexOf(token, startIndex = cursor)
            if (idx < 0) return false
            cursor = idx + token.length
        }
        return true
    }

    /**
     * Prevents a single channel from dominating consecutive slots inside a rolling window.
     */
    fun applyDiversity(
        ranked: List<VideoItem>,
        maxPerChannelInWindow: Int = RecommendationConfig.MAX_PER_CHANNEL_IN_WINDOW,
        windowSize: Int = RecommendationConfig.DIVERSITY_WINDOW_SIZE
    ): List<VideoItem> {
        if (ranked.size <= maxPerChannelInWindow) return ranked
        val remaining = ArrayDeque(ranked)
        val result = mutableListOf<VideoItem>()
        val deferred = mutableListOf<VideoItem>()

        while (remaining.isNotEmpty()) {
            val candidate = remaining.removeFirst()
            val channelKey = normalizeChannel(candidate.channelName)
            val recentCount = result.takeLast(windowSize)
                .count { normalizeChannel(it.channelName) == channelKey }
            if (channelKey.isBlank() || recentCount < maxPerChannelInWindow) {
                result.add(candidate)
                if (deferred.isNotEmpty()) {
                    // Try deferred items again right after placing a different channel.
                    for (i in deferred.lastIndex downTo 0) {
                        remaining.addFirst(deferred[i])
                    }
                    deferred.clear()
                }
            } else {
                deferred.add(candidate)
            }
        }
        result.addAll(deferred)
        return result
    }

    /**
     * Emits the exact For You layout structure endlessly:
     * 2 video rows -> 1 Shorts shelf -> 2 video rows -> 1 Shorts shelf -> ...
     */
    fun buildForYouSections(
        videos: List<VideoItem>,
        shorts: List<VideoItem>,
        videosPerRow: Int = RecommendationConfig.FOR_YOU_VIDEOS_PER_ROW,
        rowsBeforeShorts: Int = RecommendationConfig.FOR_YOU_VIDEO_ROWS_BEFORE_SHORTS,
        shortsPerShelf: Int = RecommendationConfig.FOR_YOU_SHORTS_PER_SHELF
    ): List<ForYouSection> {
        val sections = mutableListOf<ForYouSection>()
        val videoRows = videos.chunked(videosPerRow)
        var shortsCursor = 0
        var shelfIndex = 0
        var rowsSinceLastShelf = 0

        videoRows.forEachIndexed { rowIdx, rowItems ->
            sections.add(
                ForYouSection.VideoRow(
                    key = "video_row_$rowIdx",
                    videos = rowItems,
                    startIndex = rowIdx * videosPerRow
                )
            )
            rowsSinceLastShelf++

            if (rowsSinceLastShelf >= rowsBeforeShorts && shortsCursor < shorts.size) {
                val shelfItems = shorts.drop(shortsCursor).take(shortsPerShelf)
                if (shelfItems.isNotEmpty()) {
                    val isFirstShelf = shelfIndex == 0
                    sections.add(
                        ForYouSection.ShortsShelf(
                            key = "shorts_shelf_$shelfIndex",
                            title = if (isFirstShelf) "Shorts" else "More Shorts",
                            subtitle = "",
                            shorts = shelfItems
                        )
                    )
                    shortsCursor += shelfItems.size
                    shelfIndex++
                }
                rowsSinceLastShelf = 0
            }
        }

        return sections
    }

    fun buildTopicSeeds(snapshot: UserAffinitySnapshot): List<String> {
        val seeds = LinkedHashSet<String>()
        // Prioritize long-form favorite channels first
        snapshot.channels.values
            .sortedByDescending { it.videoWatchCount * 2 + it.avgVideoCompletion }
            .filter { it.videoWatchCount > 0 }
            .take(4)
            .forEach { seeds.add(it.channelName) }

        // Next add top decayed keywords & recent searches
        snapshot.topics.entries
            .sortedByDescending { it.value.weight }
            .take(4)
            .forEach { seeds.add(it.key) }

        snapshot.recentSearches.take(2).forEach { seeds.add(it) }
        snapshot.subscribedChannelDisplayNames.take(3).forEach { seeds.add(it) }

        if (seeds.size < 4) {
            RecommendationConfig.COLD_START_VIDEO_SEEDS.forEach { seeds.add(it) }
        }
        return seeds.toList()
    }

    fun buildShortsSeeds(snapshot: UserAffinitySnapshot): List<String> {
        val seeds = LinkedHashSet<String>()
        val subscribedKeys = snapshot.subscribedChannels

        // 1. Subscribed & repeatedly watched (or Shorts-preferred) channels get highest priority.
        snapshot.channels.values
            .filter { affinity ->
                val isSub = normalizeChannel(affinity.channelName) in subscribedKeys
                isSub || affinity.isShortsPreferred || affinity.totalWatchCount >= 2
            }
            .sortedByDescending { affinity ->
                val isSub = if (normalizeChannel(affinity.channelName) in subscribedKeys) 10.0 else 0.0
                val repeat = if (affinity.totalWatchCount >= 2) 5.0 else 0.0
                val shortsPref = if (affinity.isShortsPreferred) 4.0 else 0.0
                isSub + repeat + shortsPref + affinity.totalWatchCount * (0.5 + affinity.shortsPreferenceRatio)
            }
            .take(6)
            .forEach { seeds.add("${it.channelName} #shorts") }

        // 2. Remaining subscribed channels (even if not watched in OpenTube yet).
        snapshot.subscribedChannelDisplayNames
            .filter { it.isNotBlank() }
            .take(5)
            .forEach { seeds.add("$it #shorts") }

        // 3. Mix in curated reliable legacy English channels for discovery / cold-start variety.
        RecommendationConfig.LEGACY_ENGLISH_SHORTS_SEEDS.take(6).forEach { seeds.add(it) }

        // 4. Any other channels watched by the user once.
        snapshot.channels.values
            .sortedByDescending { it.totalWatchCount }
            .take(3)
            .forEach { seeds.add("${it.channelName} #shorts") }

        // 5. Remaining legacy English seeds so endless scrolling stays diverse.
        RecommendationConfig.LEGACY_ENGLISH_SHORTS_SEEDS.drop(6).forEach { seeds.add(it) }

        return seeds.toList()
    }

    fun buildPersonalizedSearchSuggestions(snapshot: UserAffinitySnapshot): List<String> {
        val suggestions = LinkedHashSet<String>()
        snapshot.recentSearches.take(6).forEach { suggestions.add(it) }
        snapshot.channels.values
            .sortedByDescending { it.totalWatchCount }
            .take(4)
            .forEach { suggestions.add(it.channelName) }
        snapshot.topics.entries
            .sortedByDescending { it.value.weight }
            .take(4)
            .forEach { suggestions.add(it.key) }
        if (suggestions.size < 6) {
            listOf(
                "Kurzgesagt",
                "Veritasium",
                "BBC Earth",
                "Marques Brownlee",
                "TED-Ed shorts",
                "music live"
            ).forEach { suggestions.add(it) }
        }
        return suggestions.take(10).toList()
    }
}

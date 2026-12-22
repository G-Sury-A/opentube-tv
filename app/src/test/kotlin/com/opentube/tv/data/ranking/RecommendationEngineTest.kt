package com.opentube.tv.data.ranking

import com.opentube.tv.core.config.RecommendationConfig
import com.opentube.tv.data.model.ForYouSection
import com.opentube.tv.data.model.VideoItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendationEngineTest {

    private val nowMs = 1_766_000_000_000L

    private fun makeVideo(
        id: String,
        title: String,
        channel: String,
        durationSeconds: Long = 600L,
        viewCount: Long = 100_000L,
        isShort: Boolean = false,
        likeCount: Long = -1L,
        publishedText: String = "2 days ago"
    ) = VideoItem(
        id = id,
        title = title,
        channelName = channel,
        thumbnailUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
        durationSeconds = durationSeconds,
        viewCount = viewCount,
        publishedText = publishedText,
        isShort = isShort,
        likeCount = likeCount
    )

    @Test
    fun searchWeights_strictlyPrioritizeAccuracyOverRecommendationOverQuality() {
        assertTrue(
            RecommendationConfig.SEARCH_WEIGHT_ACCURACY > RecommendationConfig.SEARCH_WEIGHT_RECOMMENDATION
        )
        assertTrue(
            RecommendationConfig.SEARCH_WEIGHT_RECOMMENDATION > RecommendationConfig.SEARCH_WEIGHT_QUALITY
        )
        val sum = RecommendationConfig.SEARCH_WEIGHT_ACCURACY +
            RecommendationConfig.SEARCH_WEIGHT_RECOMMENDATION +
            RecommendationConfig.SEARCH_WEIGHT_QUALITY
        assertEquals(1.0, sum, 0.0001)
    }

    @Test
    fun rankSearchResults_exactMatchBeatsUnrelatedViralSubscribedVideo() {
        val snapshot = UserAffinitySnapshot(
            channels = mapOf(
                "viral creator" to ChannelAffinity(
                    channelName = "Viral Creator",
                    videoWatchCount = 20,
                    videoCompletionSum = 18.0,
                    lastVideoWatchMs = nowMs
                )
            ),
            subscribedChannels = setOf("viral creator")
        )

        val exact = makeVideo(
            id = "exact",
            title = "Kotlin Compose TV Player Tutorial",
            channel = "Android Dev",
            viewCount = 15_000L
        )
        val unrelatedViral = makeVideo(
            id = "viral",
            title = "I Bought A Giant Mansion",
            channel = "Viral Creator",
            viewCount = 50_000_000L,
            likeCount = 4_000_000L
        )

        val ranked = RecommendationEngine.rankSearchResults(
            query = "kotlin compose tv",
            candidates = listOf(unrelatedViral, exact),
            snapshot = snapshot,
            nowMs = nowMs
        )

        assertEquals("exact", ranked.first().id)
    }

    @Test
    fun rankSearchResults_equalAccuracyFavorsPersonalizationThenQuality() {
        val snapshot = UserAffinitySnapshot(
            channels = mapOf(
                "fav channel" to ChannelAffinity(
                    channelName = "Fav Channel",
                    videoWatchCount = 12,
                    videoCompletionSum = 10.0,
                    lastVideoWatchMs = nowMs
                )
            )
        )

        val personalized = makeVideo(
            id = "fav",
            title = "Quantum Computing Explained",
            channel = "Fav Channel",
            viewCount = 50_000L
        )
        val highQualityOther = makeVideo(
            id = "hq",
            title = "Quantum Computing Explained",
            channel = "Other Science",
            viewCount = 12_000_000L,
            likeCount = 900_000L
        )
        val lowQualityOther = makeVideo(
            id = "lq",
            title = "Quantum Computing Explained",
            channel = "Small Channel",
            viewCount = 500L,
            likeCount = 5L
        )

        val ranked = RecommendationEngine.rankSearchResults(
            query = "quantum computing explained",
            candidates = listOf(lowQualityOther, highQualityOther, personalized),
            snapshot = snapshot,
            nowMs = nowMs
        )

        assertEquals(listOf("fav", "hq", "lq"), ranked.map { it.id })
    }

    @Test
    fun scoreShort_givesExtraWeightToChannelsWhereShortsOutperformVideos() {
        val snapshot = UserAffinitySnapshot(
            channels = mapOf(
                "shorts first creator" to ChannelAffinity(
                    channelName = "Shorts First Creator",
                    videoWatchCount = 1,
                    videoCompletionSum = 0.8,
                    lastVideoWatchMs = nowMs,
                    shortsWatchCount = 8,
                    shortsCompletionSum = 7.2,
                    lastShortWatchMs = nowMs
                ),
                "video heavy creator" to ChannelAffinity(
                    channelName = "Video Heavy Creator",
                    videoWatchCount = 8,
                    videoCompletionSum = 7.2,
                    lastVideoWatchMs = nowMs,
                    shortsWatchCount = 1,
                    shortsCompletionSum = 0.8,
                    lastShortWatchMs = nowMs
                )
            )
        )

        val shortsFirst = makeVideo(
            id = "s1",
            title = "Amazing science trick #shorts",
            channel = "Shorts First Creator",
            durationSeconds = 42L,
            viewCount = 500_000L,
            isShort = true
        )
        val videoHeavy = makeVideo(
            id = "s2",
            title = "Amazing science trick #shorts",
            channel = "Video Heavy Creator",
            durationSeconds = 42L,
            viewCount = 500_000L,
            isShort = true
        )

        val shortsFirstScore = RecommendationEngine.scoreShort(shortsFirst, snapshot, nowMs = nowMs)
        val videoHeavyScore = RecommendationEngine.scoreShort(videoHeavy, snapshot, nowMs = nowMs)
        assertTrue(
            "Expected shorts-preferred channel ($shortsFirstScore) to beat video-heavy channel ($videoHeavyScore)",
            shortsFirstScore > videoHeavyScore
        )
    }

    @Test
    fun rankAndInterleaveShorts_mixesLegacyEnglishAndUserShortsEarly() {
        val snapshot = UserAffinitySnapshot(
            channels = mapOf(
                "daily science lab" to ChannelAffinity(
                    channelName = "Daily Science Lab",
                    videoWatchCount = 0,
                    shortsWatchCount = 6,
                    shortsCompletionSum = 5.4,
                    lastShortWatchMs = nowMs
                )
            )
        )

        val candidates = listOf(
            makeVideo("legacy1", "How Black Holes Work #shorts", "Kurzgesagt – In a Nutshell", 50L, 4_000_000L, isShort = true),
            makeVideo("legacy2", "BBC Science Discovery #shorts", "BBC Earth", 48L, 1_500_000L, isShort = true),
            makeVideo("user1", "Quick Physics Fact #shorts", "Daily Science Lab", 35L, 300_000L, isShort = true),
            makeVideo("other1", "Random viral clip #shorts", "Unknown Clipz", 20L, 900_000L, isShort = true)
        )

        val ranked = RecommendationEngine.rankAndInterleaveShorts(candidates, snapshot, nowMs = nowMs)
        assertTrue(ranked.size == 4)
        // First two slots should prioritize user/subscribed channel alongside legacy reliable English channel.
        val topTwoIds = ranked.take(2).map { it.id }.toSet()
        assertTrue("user1" in topTwoIds)
        assertTrue("legacy1" in topTwoIds || "legacy2" in topTwoIds)
        assertEquals("other1", ranked.last().id)
    }

    @Test
    fun rankAndInterleaveShorts_givesSubscribedAndRepeatedChannelsBiggerShareThanLegacy() {
        val snapshot = UserAffinitySnapshot(
            channels = mapOf(
                "sub creator a" to ChannelAffinity(
                    channelName = "Sub Creator A",
                    videoWatchCount = 2,
                    videoCompletionSum = 1.6,
                    lastVideoWatchMs = nowMs,
                    shortsWatchCount = 5,
                    shortsCompletionSum = 4.5,
                    lastShortWatchMs = nowMs
                ),
                "sub creator b" to ChannelAffinity(
                    channelName = "Sub Creator B",
                    videoWatchCount = 1,
                    shortsWatchCount = 4,
                    shortsCompletionSum = 3.6,
                    lastShortWatchMs = nowMs
                )
            ),
            subscribedChannels = setOf("sub creator a", "sub creator b"),
            subscribedChannelDisplayNames = listOf("Sub Creator A", "Sub Creator B")
        )

        val candidates = listOf(
            makeVideo("u1", "Sub A Short 1 #shorts", "Sub Creator A", 35L, 200_000L, isShort = true),
            makeVideo("u2", "Sub A Short 2 #shorts", "Sub Creator A", 36L, 210_000L, isShort = true),
            makeVideo("u3", "Sub B Short 1 #shorts", "Sub Creator B", 38L, 190_000L, isShort = true),
            makeVideo("u4", "Sub B Short 2 #shorts", "Sub Creator B", 39L, 180_000L, isShort = true),
            makeVideo("l1", "Legacy BBC Short 1 #shorts", "BBC Earth", 42L, 800_000L, isShort = true),
            makeVideo("l2", "Legacy Vox Short 1 #shorts", "Vox", 45L, 700_000L, isShort = true)
        )

        val ranked = RecommendationEngine.rankAndInterleaveShorts(candidates, snapshot, nowMs = nowMs)
        val firstSixUserCount = ranked.take(6).count { it.id.startsWith("u") }
        val firstSixLegacyCount = ranked.take(6).count { it.id.startsWith("l") }
        assertTrue(
            "Expected subscribed & repeated channels ($firstSixUserCount) to have bigger share than legacy ($firstSixLegacyCount)",
            firstSixUserCount > firstSixLegacyCount
        )
        assertTrue(firstSixLegacyCount >= 1)

        val seeds = RecommendationEngine.buildShortsSeeds(snapshot)
        assertTrue(seeds.first().contains("Sub Creator", ignoreCase = true))
    }

    @Test
    fun rankAndInterleaveShorts_excludesAlreadyViewedShorts() {
        val snapshot = UserAffinitySnapshot(
            viewedShortIds = setOf("s_seen_1", "s_seen_2")
        )
        val candidates = listOf(
            makeVideo("s_seen_1", "Already seen #shorts", "BBC Earth", 35L, 2_000_000L, isShort = true),
            makeVideo("s_seen_2", "Also seen #shorts", "Vox", 40L, 1_500_000L, isShort = true),
            makeVideo("s_fresh_1", "Fresh short #shorts", "Veritasium", 42L, 900_000L, isShort = true)
        )
        val ranked = RecommendationEngine.rankAndInterleaveShorts(candidates, snapshot, nowMs = nowMs)
        assertEquals(listOf("s_fresh_1"), ranked.map { it.id })
    }

    @Test
    fun buildForYouSections_placesShortsShelfAfterEveryTwoVideoRows() {
        val videos = (1..12).map { makeVideo("v$it", "Video $it", "Channel $it") }
        val shorts = (1..25).map { makeVideo("s$it", "Short $it #shorts", "Channel $it", durationSeconds = 40L, isShort = true) }

        val sections = RecommendationEngine.buildForYouSections(
            videos = videos,
            shorts = shorts,
            videosPerRow = 3,
            rowsBeforeShorts = 2,
            shortsPerShelf = 10
        )

        // 12 videos -> 4 rows -> 2 Shorts shelves: [VideoRow, VideoRow, ShortsShelf, VideoRow, VideoRow, ShortsShelf]
        assertEquals(6, sections.size)
        assertTrue(sections[0] is ForYouSection.VideoRow)
        assertTrue(sections[1] is ForYouSection.VideoRow)
        assertTrue(sections[2] is ForYouSection.ShortsShelf)
        assertTrue(sections[3] is ForYouSection.VideoRow)
        assertTrue(sections[4] is ForYouSection.VideoRow)
        assertTrue(sections[5] is ForYouSection.ShortsShelf)
        assertEquals(10, (sections[2] as ForYouSection.ShortsShelf).shorts.size)
        assertEquals(10, (sections[5] as ForYouSection.ShortsShelf).shorts.size)
    }

    @Test
    fun applyDiversity_preventsSingleChannelFloodingWindow() {
        val items = listOf(
            makeVideo("a1", "A1", "Spam Channel"),
            makeVideo("a2", "A2", "Spam Channel"),
            makeVideo("a3", "A3", "Spam Channel"),
            makeVideo("a4", "A4", "Spam Channel"),
            makeVideo("b1", "B1", "Other One"),
            makeVideo("c1", "C1", "Other Two")
        )

        val diversified = RecommendationEngine.applyDiversity(items, maxPerChannelInWindow = 2, windowSize = 5)
        assertEquals(2, diversified.take(4).count { it.channelName == "Spam Channel" })
    }

    @Test
    fun isLegacyEnglishReliableChannel_normalizesPunctuationAndSuffixes() {
        assertTrue(RecommendationEngine.isLegacyEnglishReliableChannel("Kurzgesagt – In a Nutshell"))
        assertTrue(RecommendationEngine.isLegacyEnglishReliableChannel("TED-Ed"))
        assertTrue(RecommendationEngine.isLegacyEnglishReliableChannel("BBC News Official"))
        assertFalse(RecommendationEngine.isLegacyEnglishReliableChannel("Random Clickbait TV"))
    }
}

package com.opentube.tv.data.extractor

import android.util.Log
import com.opentube.tv.core.config.InnerTubeConfig
import com.opentube.tv.data.model.AudioTrackOption
import com.opentube.tv.data.model.PagedVideos
import com.opentube.tv.data.model.VideoItem
import com.opentube.tv.data.model.VideoStreams
import com.opentube.tv.data.model.VideoTrackOption
import com.opentube.tv.data.ranking.RecommendationEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Primary [StreamRepository] powered by NewPipeExtractor for signature deobfuscation,
 * paginated feed/search extraction, true Shorts detection, and ad-free stream parsing,
 * with [InnerTubeFallbackClient] as a backup for playback extraction.
 */
class NewPipeStreamRepository(
    private val innerTubeFallback: InnerTubeFallbackClient
) : StreamRepository {

    private data class StoredPage(
        val queryOrKiosk: String,
        val page: Page,
        val createdAtMs: Long = System.currentTimeMillis()
    )

    private val pageStore = ConcurrentHashMap<String, StoredPage>()
    private val channelInfoCache = ConcurrentHashMap<String, Pair<String, String>>() // normalizedName -> (channelUrl, displayName)

    override suspend fun getTrendingFeed(): StreamResult<List<VideoItem>> {
        return when (val paged = getTrendingPaged(pageToken = null)) {
            is StreamResult.Success -> StreamResult.Success(paged.data.items)
            is StreamResult.Error -> paged
        }
    }

    override suspend fun getTrendingPaged(pageToken: String?): StreamResult<PagedVideos> =
        withContext(Dispatchers.IO) {
            try {
                val kioskExtractor = ServiceList.YouTube.kioskList.defaultKioskExtractor
                val infoPage = if (pageToken.isNullOrBlank()) {
                    kioskExtractor.fetchPage()
                    kioskExtractor.initialPage
                } else {
                    val stored = pageStore.remove(pageToken)
                        ?: return@withContext StreamResult.Success(PagedVideos(emptyList(), null))
                    kioskExtractor.getPage(stored.page)
                }

                val items = infoPage.items
                    .filterIsInstance<StreamInfoItem>()
                    .mapNotNull { it.toVideoItem() }

                val nextPage = infoPage.nextPage
                val nextToken = if (infoPage.hasNextPage() && nextPage != null) {
                    storeNextPage(TRENDING_KEY, nextPage)
                } else {
                    null
                }

                if (items.isEmpty() && pageToken.isNullOrBlank()) {
                    StreamResult.Error(StreamError.ExtractionFailed("No trending videos returned."))
                } else {
                    StreamResult.Success(PagedVideos(items = items, nextPageToken = nextToken))
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Trending feed extraction failed (paged=${pageToken != null})", t)
                StreamResult.Error(mapThrowableToError(t))
            }
        }

    override suspend fun search(query: String): StreamResult<List<VideoItem>> {
        return when (val paged = searchPaged(query = query, pageToken = null)) {
            is StreamResult.Success -> StreamResult.Success(paged.data.items)
            is StreamResult.Error -> paged
        }
    }

    override suspend fun searchPaged(query: String, pageToken: String?): StreamResult<PagedVideos> =
        withContext(Dispatchers.IO) {
            val cleanQuery = query.trim()
            if (cleanQuery.isEmpty()) {
                return@withContext getTrendingPaged(pageToken)
            }

            try {
                val searchExtractor = ServiceList.YouTube.getSearchExtractor(cleanQuery)
                val infoPage = if (pageToken.isNullOrBlank()) {
                    searchExtractor.fetchPage()
                    searchExtractor.initialPage
                } else {
                    val stored = pageStore.remove(pageToken)
                        ?: return@withContext StreamResult.Success(PagedVideos(emptyList(), null))
                    searchExtractor.getPage(stored.page)
                }

                val items = infoPage.items
                    .filterIsInstance<StreamInfoItem>()
                    .mapNotNull { it.toVideoItem() }

                val nextPage = infoPage.nextPage
                val nextToken = if (infoPage.hasNextPage() && nextPage != null) {
                    storeNextPage("search:$cleanQuery", nextPage)
                } else {
                    null
                }

                StreamResult.Success(PagedVideos(items = items, nextPageToken = nextToken))
            } catch (t: Throwable) {
                Log.e(TAG, "Search extraction failed for query=$cleanQuery (paged=${pageToken != null})", t)
                StreamResult.Error(mapThrowableToError(t))
            }
        }

    override suspend fun getShortsForSeed(seedQuery: String, pageToken: String?): StreamResult<PagedVideos> =
        withContext(Dispatchers.IO) {
            val cleanSeed = seedQuery.trim()
            val channelQuery = cleanSeed
                .replace(Regex("(?i)#shorts?\\b"), "")
                .replace(Regex("(?i)\\bshorts?\\b"), "")
                .trim()

            // Primary path: fetch REAL vertical Shorts from the channel's official YouTube Shorts tab.
            if (channelQuery.isNotBlank()) {
                try {
                    val resolved = resolveChannelUrl(channelQuery)
                    if (resolved != null) {
                        val (channelUrl, channelDisplayName) = resolved
                        val channelId = channelUrl
                            .removePrefix("https://www.youtube.com/")
                            .removePrefix("https://youtube.com/")
                            .removePrefix("https://m.youtube.com/")
                            .trim('/')
                        val shortsTabExtractor = ServiceList.YouTube.getChannelTabExtractorFromId(
                            channelId,
                            ChannelTabs.SHORTS
                        )
                        val infoPage = if (pageToken.isNullOrBlank()) {
                            shortsTabExtractor.fetchPage()
                            shortsTabExtractor.initialPage
                        } else {
                            val stored = pageStore.remove(pageToken)
                            if (stored != null && stored.queryOrKiosk.startsWith("shorts_tab:")) {
                                shortsTabExtractor.getPage(stored.page)
                            } else {
                                null
                            }
                        }

                        if (infoPage != null) {
                            val items = infoPage.items
                                .filterIsInstance<StreamInfoItem>()
                                .mapNotNull {
                                    it.toVideoItem(
                                        forceShort = true,
                                        fallbackChannelName = channelDisplayName
                                    )
                                }
                            val nextPage = infoPage.nextPage
                            val nextToken = if (infoPage.hasNextPage() && nextPage != null) {
                                storeNextPage("shorts_tab:$channelUrl", nextPage)
                            } else {
                                null
                            }
                            Log.d(TAG, "Fetched ${items.size} real Shorts from $channelDisplayName Shorts tab")
                            if (items.isNotEmpty()) {
                                return@withContext StreamResult.Success(
                                    PagedVideos(items = items, nextPageToken = nextToken)
                                )
                            }
                        }
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Channel Shorts tab lookup failed for '$channelQuery', falling back to search", t)
                }
            }

            // Fallback path: standard search filtered for Shorts-like items.
            val effectiveQuery = if (cleanSeed.contains("short", ignoreCase = true)) {
                cleanSeed
            } else {
                "$cleanSeed #shorts"
            }
            when (val result = searchPaged(effectiveQuery, pageToken)) {
                is StreamResult.Success -> {
                    val filteredShorts = result.data.items
                        .filter { RecommendationEngine.isShortCandidate(it) }
                        .map { item -> if (item.isShort) item else item.copy(isShort = true) }
                    Log.d(TAG, "Shorts search fallback for '$effectiveQuery' returned ${filteredShorts.size}/${result.data.items.size} candidates")
                    StreamResult.Success(
                        PagedVideos(
                            items = filteredShorts,
                            nextPageToken = result.data.nextPageToken
                        )
                    )
                }
                is StreamResult.Error -> result
            }
        }

    private fun resolveChannelUrl(query: String): Pair<String, String>? {
        val key = RecommendationEngine.normalizeChannel(query)
        channelInfoCache[key]?.let { return it }

        val searchExtractor = ServiceList.YouTube.getSearchExtractor(
            query,
            listOf(YoutubeSearchQueryHandlerFactory.CHANNELS),
            ""
        )
        searchExtractor.fetchPage()
        val match = searchExtractor.initialPage.items
            .filterIsInstance<ChannelInfoItem>()
            .firstOrNull { !it.url.isNullOrBlank() }
            ?: return null

        val url = match.url.orEmpty().trimEnd('/')
        val displayName = match.name.orEmpty().ifBlank { query }
        val result = url to displayName
        channelInfoCache[key] = result
        return result
    }

    override suspend fun getFallbackStreams(videoId: String): StreamResult<VideoStreams> =
        innerTubeFallback.fetchStreams(videoId)

    override suspend fun getStreams(videoId: String): StreamResult<VideoStreams> = withContext(Dispatchers.IO) {
        val watchUrl = "${InnerTubeConfig.YOUTUBE_BASE_URL}/watch?v=$videoId"
        try {
            val info = StreamInfo.getInfo(ServiceList.YouTube, watchUrl)

            val videoOnlyTracks = info.videoOnlyStreams.mapNotNull { stream ->
                val url = stream.content
                if (!AdStreamFilter.isCleanStreamUrl(url, stream.isUrl)) return@mapNotNull null
                if (stream.height <= 0) return@mapNotNull null
                VideoTrackOption(
                    url = url,
                    height = stream.height,
                    fps = stream.fps.coerceAtLeast(24),
                    codec = stream.codec.orEmpty(),
                    mimeType = stream.format?.mimeType.orEmpty(),
                    bitrate = stream.bitrate,
                    isVideoOnly = true
                )
            }

            val audioTracks = info.audioStreams.mapNotNull { stream ->
                val url = stream.content
                if (!AdStreamFilter.isCleanStreamUrl(url, stream.isUrl)) return@mapNotNull null
                AudioTrackOption(
                    url = url,
                    codec = stream.codec.orEmpty(),
                    mimeType = stream.format?.mimeType.orEmpty(),
                    averageBitrate = stream.averageBitrate
                )
            }

            val muxedTracks = info.videoStreams.mapNotNull { stream ->
                val url = stream.content
                if (!AdStreamFilter.isCleanStreamUrl(url, stream.isUrl)) return@mapNotNull null
                if (stream.height <= 0) return@mapNotNull null
                VideoTrackOption(
                    url = url,
                    height = stream.height,
                    fps = stream.fps.coerceAtLeast(24),
                    codec = stream.codec.orEmpty(),
                    mimeType = stream.format?.mimeType.orEmpty(),
                    bitrate = stream.bitrate,
                    isVideoOnly = false
                )
            }

            val hlsUrl = info.hlsUrl?.takeIf { AdStreamFilter.isCleanStreamUrl(it) }
            val isLive = info.streamType == StreamType.LIVE_STREAM ||
                info.streamType == StreamType.AUDIO_LIVE_STREAM

            Log.d(
                TAG,
                "Extracted streams for $videoId: videoOnly=${videoOnlyTracks.size}, audio=${audioTracks.size}, muxed=${muxedTracks.size}, hasHls=${hlsUrl != null}"
            )

            if (videoOnlyTracks.isNotEmpty() || muxedTracks.isNotEmpty() || hlsUrl != null) {
                return@withContext StreamResult.Success(
                    VideoStreams(
                        videoId = videoId,
                        title = info.name.orEmpty(),
                        channelName = info.uploaderName.orEmpty(),
                        durationSeconds = info.duration,
                        isLive = isLive,
                        videoOnlyTracks = videoOnlyTracks,
                        audioTracks = audioTracks,
                        muxedTracks = muxedTracks,
                        hlsUrl = hlsUrl
                    )
                )
            }

            Log.w(TAG, "NewPipe returned empty streams for $videoId, trying InnerTube fallback")
            innerTubeFallback.fetchStreams(videoId)
        } catch (t: Throwable) {
            Log.w(TAG, "NewPipe stream extraction failed for $videoId, trying InnerTube fallback", t)
            val fallbackResult = innerTubeFallback.fetchStreams(videoId)
            if (fallbackResult is StreamResult.Success) {
                fallbackResult
            } else {
                StreamResult.Error(mapThrowableToError(t))
            }
        }
    }

    private fun storeNextPage(key: String, page: Page): String {
        if (pageStore.size > MAX_STORED_PAGES) {
            val cutoff = System.currentTimeMillis() - PAGE_TTL_MS
            pageStore.entries.removeIf { it.value.createdAtMs < cutoff }
            if (pageStore.size > MAX_STORED_PAGES) {
                pageStore.clear()
            }
        }
        val token = UUID.randomUUID().toString()
        pageStore[token] = StoredPage(queryOrKiosk = key, page = page)
        return token
    }

    private fun StreamInfoItem.toVideoItem(
        forceShort: Boolean = false,
        fallbackChannelName: String = ""
    ): VideoItem? {
        val rawUrl = url.orEmpty()
        val id = AdStreamFilter.extractVideoId(rawUrl)
        if (id.isBlank()) return null

        // Remember uploader URLs so future Shorts-tab fetches for user-watched channels skip search!
        val upName = uploaderName.orEmpty().ifBlank { fallbackChannelName }
        val upUrl = uploaderUrl.orEmpty().trimEnd('/')
        if (upName.isNotBlank() && upUrl.startsWith("http")) {
            val key = RecommendationEngine.normalizeChannel(upName)
            if (key.isNotBlank() && channelInfoCache.size < 200) {
                channelInfoCache.putIfAbsent(key, upUrl to upName)
            }
        }

        val bestThumbnail = thumbnails
            .sortedByDescending { it.width }
            .firstOrNull { it.url.isNotBlank() }
            ?.url
            ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"

        val isLiveStream = streamType == StreamType.LIVE_STREAM ||
            streamType == StreamType.AUDIO_LIVE_STREAM
        val lowerTitle = name.orEmpty().lowercase()
        val shortDetected = forceShort || (
            !isLiveStream && (
                isShortFormContent ||
                    rawUrl.contains("/shorts/", ignoreCase = true) ||
                    (duration in 1L..180L && (lowerTitle.contains("#shorts") || lowerTitle.contains("#short")))
                )
            )

        val publishedEpochMs = runCatching {
            uploadDate?.offsetDateTime()?.toInstant()?.toEpochMilli() ?: 0L
        }.getOrDefault(0L)

        return VideoItem(
            id = id,
            title = name.orEmpty(),
            channelName = upName,
            thumbnailUrl = bestThumbnail,
            durationSeconds = duration,
            viewCount = viewCount,
            publishedText = textualUploadDate.orEmpty(),
            isLive = isLiveStream,
            isShort = shortDetected,
            publishedEpochMs = publishedEpochMs
        )
    }

    private fun mapThrowableToError(t: Throwable): StreamError {
        val msg = t.message.orEmpty()
        return when {
            t is ReCaptchaException ||
                msg.contains("403") ||
                msg.contains("429") ||
                msg.contains("Sign in", ignoreCase = true) ||
                msg.contains("bot", ignoreCase = true) -> {
                StreamError.Http403RateLimited()
            }
            t is IOException -> StreamError.NetworkUnavailable()
            else -> StreamError.ExtractionFailed(
                msg.ifBlank { "Unable to extract video streams." }
            )
        }
    }

    private companion object {
        const val TAG = "NewPipeStreamRepo"
        const val TRENDING_KEY = "kiosk:trending"
        const val MAX_STORED_PAGES = 80
        const val PAGE_TTL_MS = 30 * 60 * 1000L
    }
}

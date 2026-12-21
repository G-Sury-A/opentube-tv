package com.opentube.tv.data.account

import android.util.Log
import com.opentube.tv.core.config.OAuthConfig
import com.opentube.tv.data.auth.GoogleAuthRepository
import com.opentube.tv.data.extractor.StreamError
import com.opentube.tv.data.extractor.StreamResult
import com.opentube.tv.data.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Duration
import java.time.Instant

/**
 * Fetches authenticated YouTube Data API v3 feeds (Subscriptions & Liked Videos)
 * using the OAuth 2.0 access token managed by [GoogleAuthRepository].
 */
class YouTubeAccountRepository(
    private val client: OkHttpClient,
    private val json: Json,
    private val authRepository: GoogleAuthRepository
) {
    @Volatile
    private var cachedSubscribedChannelNames: List<String> = emptyList()

    fun getCachedSubscribedChannelNames(): List<String> = cachedSubscribedChannelNames

    suspend fun getSubscriptionVideos(): StreamResult<List<VideoItem>> = withContext(Dispatchers.IO) {
        val token = authRepository.getValidAccessToken()
            ?: return@withContext StreamResult.Error(
                StreamError.ExtractionFailed("Sign in with your Google account in the Account tab to view Subscriptions.")
            )

        try {
            val subsUrl = "${OAuthConfig.YOUTUBE_DATA_API_BASE}/subscriptions?part=snippet&mine=true&maxResults=25&order=relevance"
            val subsResp = authenticatedGet<SubscriptionsResponse>(subsUrl, token)
                ?: return@withContext StreamResult.Error(
                    StreamError.ExtractionFailed("Failed to load subscriptions from YouTube Data API.")
                )

            cachedSubscribedChannelNames = subsResp.items
                .mapNotNull { it.snippet.title?.takeIf { title -> title.isNotBlank() } }
                .distinct()

            val uploadPlaylistIds = subsResp.items.mapNotNull { item ->
                val channelId = item.snippet.resourceId.channelId ?: return@mapNotNull null
                if (channelId.startsWith("UC")) "UU" + channelId.drop(2) else null
            }.take(12)

            if (uploadPlaylistIds.isEmpty()) {
                return@withContext StreamResult.Success(emptyList())
            }

            val videoMeta = LinkedHashMap<String, String>() // videoId -> publishedAt
            uploadPlaylistIds.forEach { playlistId ->
                val plUrl = "${OAuthConfig.YOUTUBE_DATA_API_BASE}/playlistItems?part=snippet,contentDetails&playlistId=$playlistId&maxResults=3"
                val plResp = runCatching { authenticatedGet<PlaylistItemsResponse>(plUrl, token) }.getOrNull()
                plResp?.items.orEmpty().forEach { entry ->
                    val vid = entry.contentDetails?.videoId ?: entry.snippet?.resourceId?.videoId
                    val pub = entry.contentDetails?.videoPublishedAt ?: entry.snippet?.publishedAt.orEmpty()
                    if (!vid.isNullOrBlank()) {
                        videoMeta[vid] = pub
                    }
                }
            }

            if (videoMeta.isEmpty()) {
                return@withContext StreamResult.Success(emptyList())
            }

            val sortedIds = videoMeta.entries
                .sortedByDescending { it.value }
                .map { it.key }
                .take(30)

            val hydrated = hydrateVideoItems(sortedIds, token)
            StreamResult.Success(hydrated)
        } catch (t: Throwable) {
            Log.e(TAG, "Subscriptions load failed", t)
            StreamResult.Error(StreamError.ExtractionFailed(t.message ?: "Failed to load subscriptions."))
        }
    }

    suspend fun getLikedVideos(): StreamResult<List<VideoItem>> = withContext(Dispatchers.IO) {
        val token = authRepository.getValidAccessToken()
            ?: return@withContext StreamResult.Error(
                StreamError.ExtractionFailed("Sign in with your Google account in the Account tab to view Liked Videos.")
            )

        try {
            val url = "${OAuthConfig.YOUTUBE_DATA_API_BASE}/videos?part=snippet,contentDetails,statistics&myRating=like&maxResults=24"
            val resp = authenticatedGet<VideosListResponse>(url, token)
                ?: return@withContext StreamResult.Error(
                    StreamError.ExtractionFailed("Failed to load liked videos.")
                )
            StreamResult.Success(resp.items.map { it.toVideoItem() })
        } catch (t: Throwable) {
            Log.e(TAG, "Liked videos load failed", t)
            StreamResult.Error(StreamError.ExtractionFailed(t.message ?: "Failed to load liked videos."))
        }
    }

    private fun hydrateVideoItems(videoIds: List<String>, token: String): List<VideoItem> {
        if (videoIds.isEmpty()) return emptyList()
        val idsParam = videoIds.joinToString(",")
        val url = "${OAuthConfig.YOUTUBE_DATA_API_BASE}/videos?part=snippet,contentDetails,statistics&id=$idsParam"
        val resp = authenticatedGet<VideosListResponse>(url, token) ?: return emptyList()
        val mapById = resp.items.associateBy { it.id }
        return videoIds.mapNotNull { id -> mapById[id]?.toVideoItem() }
    }

    private inline fun <reified T> authenticatedGet(url: String, token: String): T? {
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                Log.w(TAG, "YouTube Data API HTTP ${resp.code} for $url")
                return null
            }
            val body = resp.body?.string().orEmpty()
            return json.decodeFromString<T>(body)
        }
    }

    private fun VideoApiItem.toVideoItem(): VideoItem {
        val thumb = snippet.thumbnails.high?.url
            ?: snippet.thumbnails.medium?.url
            ?: snippet.thumbnails.default?.url
            ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"
        val durationSec = parseIsoDurationSeconds(contentDetails?.duration.orEmpty())
        val publishedMs = runCatching {
            if (snippet.publishedAt.isNotBlank()) Instant.parse(snippet.publishedAt).toEpochMilli() else 0L
        }.getOrDefault(0L)
        val isLiveStream = snippet.liveBroadcastContent == "live"
        val isShortClip = !isLiveStream && durationSec in 1L..180L &&
            (durationSec <= 65L || snippet.title.contains("#short", ignoreCase = true))
        return VideoItem(
            id = id,
            title = snippet.title,
            channelName = snippet.channelTitle,
            thumbnailUrl = thumb,
            durationSeconds = durationSec,
            viewCount = statistics?.viewCount?.toLongOrNull() ?: 0L,
            publishedText = snippet.publishedAt.take(10),
            isLive = isLiveStream,
            isShort = isShortClip,
            likeCount = statistics?.likeCount?.toLongOrNull() ?: -1L,
            publishedEpochMs = publishedMs
        )
    }

    private fun parseIsoDurationSeconds(iso: String): Long {
        if (iso.isBlank()) return 0L
        return runCatching { Duration.parse(iso).seconds }.getOrDefault(0L)
    }

    @Serializable
    private data class SubscriptionsResponse(val items: List<SubscriptionItem> = emptyList())

    @Serializable
    private data class SubscriptionItem(val snippet: SubscriptionSnippet)

    @Serializable
    private data class SubscriptionSnippet(
        val title: String? = null,
        val resourceId: ResourceId
    )

    @Serializable
    private data class ResourceId(
        val channelId: String? = null,
        val videoId: String? = null
    )

    @Serializable
    private data class PlaylistItemsResponse(val items: List<PlaylistEntry> = emptyList())

    @Serializable
    private data class PlaylistEntry(
        val snippet: PlaylistSnippet? = null,
        val contentDetails: PlaylistContentDetails? = null
    )

    @Serializable
    private data class PlaylistSnippet(
        val publishedAt: String? = null,
        val resourceId: ResourceId? = null
    )

    @Serializable
    private data class PlaylistContentDetails(
        val videoId: String? = null,
        val videoPublishedAt: String? = null
    )

    @Serializable
    private data class VideosListResponse(val items: List<VideoApiItem> = emptyList())

    @Serializable
    private data class VideoApiItem(
        val id: String,
        val snippet: VideoSnippet,
        val contentDetails: VideoContentDetails? = null,
        val statistics: VideoStatistics? = null
    )

    @Serializable
    private data class VideoSnippet(
        val title: String,
        val channelTitle: String,
        val publishedAt: String = "",
        val liveBroadcastContent: String = "none",
        val thumbnails: ThumbnailSet = ThumbnailSet()
    )

    @Serializable
    private data class ThumbnailSet(
        val default: ThumbUrl? = null,
        val medium: ThumbUrl? = null,
        val high: ThumbUrl? = null
    )

    @Serializable
    private data class ThumbUrl(val url: String)

    @Serializable
    private data class VideoContentDetails(val duration: String? = null)

    @Serializable
    private data class VideoStatistics(
        val viewCount: String? = null,
        val likeCount: String? = null
    )

    private companion object {
        const val TAG = "YouTubeAccountRepo"
    }
}

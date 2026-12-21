package com.opentube.tv.data.extractor

import com.opentube.tv.data.model.PagedVideos
import com.opentube.tv.data.model.VideoItem
import com.opentube.tv.data.model.VideoStreams

sealed interface StreamError {
    val message: String

    data class Http403RateLimited(
        override val message: String =
            "YouTube returned HTTP 403 / rate-limited this client. Try retrying or updating InnerTubeConfig.kt."
    ) : StreamError

    data class NetworkUnavailable(
        override val message: String =
            "Network connection failed. Check your Android TV's internet connection and retry."
    ) : StreamError

    data class ExtractionFailed(
        override val message: String
    ) : StreamError
}

sealed interface StreamResult<out T> {
    data class Success<T>(val data: T) : StreamResult<T>
    data class Error(val error: StreamError) : StreamResult<Nothing>
}

interface StreamRepository {
    suspend fun getTrendingFeed(): StreamResult<List<VideoItem>>
    suspend fun getTrendingPaged(pageToken: String? = null): StreamResult<PagedVideos>
    suspend fun search(query: String): StreamResult<List<VideoItem>>
    suspend fun searchPaged(query: String, pageToken: String? = null): StreamResult<PagedVideos>
    suspend fun getShortsForSeed(seedQuery: String, pageToken: String? = null): StreamResult<PagedVideos>
    suspend fun getStreams(videoId: String): StreamResult<VideoStreams>
    suspend fun getFallbackStreams(videoId: String): StreamResult<VideoStreams> = getStreams(videoId)
}

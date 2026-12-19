package com.opentube.tv.data.extractor

import com.opentube.tv.core.config.InnerTubeConfig
import com.opentube.tv.data.model.AudioTrackOption
import com.opentube.tv.data.model.VideoStreams
import com.opentube.tv.data.model.VideoTrackOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Headers.Companion.toHeaders
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Modular InnerTube `/youtubei/v1/player` client used as a fallback if NewPipeExtractor
 * encounters an extraction failure or HTTP 403. Explicitly omits `adPlacements`,
 * `playerAds`, and ad-break manifests from parsing and playback.
 */
class InnerTubeFallbackClient(
    private val client: OkHttpClient,
    private val json: Json
) {
    suspend fun fetchStreams(videoId: String): StreamResult<VideoStreams> = withContext(Dispatchers.IO) {
        try {
            val payload = PlayerRequest(
                videoId = videoId,
                context = PlayerContext(
                    client = ClientInfo(
                        clientName = InnerTubeConfig.INNERTUBE_CLIENT_NAME,
                        clientVersion = InnerTubeConfig.INNERTUBE_CLIENT_VERSION,
                        androidSdkVersion = InnerTubeConfig.ANDROID_SDK_VERSION,
                        osName = InnerTubeConfig.CLIENT_OS_NAME,
                        osVersion = InnerTubeConfig.CLIENT_OS_VERSION,
                        hl = InnerTubeConfig.LANGUAGE_CODE,
                        gl = InnerTubeConfig.resolvedCountryCode()
                    )
                )
            )
            val bodyString = json.encodeToString(PlayerRequest.serializer(), payload)
            val request = Request.Builder()
                .url(InnerTubeConfig.INNERTUBE_PLAYER_URL)
                .headers(InnerTubeConfig.innerTubeHeaders().toHeaders())
                .post(bodyString.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            client.newCall(request).execute().use { response ->
                if (response.code == 403 || response.code == 429) {
                    return@withContext StreamResult.Error(
                        StreamError.Http403RateLimited(
                            "InnerTube fallback returned HTTP ${response.code}. Update InnerTubeConfig.kt or retry shortly."
                        )
                    )
                }
                if (!response.isSuccessful) {
                    return@withContext StreamResult.Error(
                        StreamError.ExtractionFailed("InnerTube fallback HTTP ${response.code}")
                    )
                }

                val rawJson = response.body?.string().orEmpty()
                val parsed = json.decodeFromString(PlayerResponse.serializer(), rawJson)
                val status = parsed.playabilityStatus?.status
                if (status != null && status != "OK") {
                    return@withContext StreamResult.Error(
                        StreamError.ExtractionFailed(
                            parsed.playabilityStatus.reason ?: "Playback unavailable ($status)"
                        )
                    )
                }

                val streamingData = parsed.streamingData
                    ?: return@withContext StreamResult.Error(
                        StreamError.ExtractionFailed("No streamingData returned by InnerTube.")
                    )

                // Note: adPlacements / playerAds fields are intentionally omitted from PlayerResponse.
                val adaptive = streamingData.adaptiveFormats.orEmpty()
                val muxed = streamingData.formats.orEmpty()

                val videoOnlyTracks = adaptive.mapNotNull { fmt ->
                    val mime = fmt.mimeType.orEmpty()
                    val height = fmt.height ?: 0
                    if (!mime.startsWith("video/") || height <= 0) return@mapNotNull null
                    if (!AdStreamFilter.isCleanStreamUrl(fmt.url)) return@mapNotNull null
                    VideoTrackOption(
                        url = fmt.url!!,
                        height = height,
                        fps = fmt.fps ?: 30,
                        codec = extractCodec(mime),
                        mimeType = mime.substringBefore(";"),
                        bitrate = fmt.bitrate ?: 0,
                        isVideoOnly = true
                    )
                }

                val audioTracks = adaptive.mapNotNull { fmt ->
                    val mime = fmt.mimeType.orEmpty()
                    if (!mime.startsWith("audio/")) return@mapNotNull null
                    if (!AdStreamFilter.isCleanStreamUrl(fmt.url)) return@mapNotNull null
                    AudioTrackOption(
                        url = fmt.url!!,
                        codec = extractCodec(mime),
                        mimeType = mime.substringBefore(";"),
                        averageBitrate = fmt.averageBitrate ?: fmt.bitrate ?: 0
                    )
                }

                val muxedTracks = muxed.mapNotNull { fmt ->
                    val mime = fmt.mimeType.orEmpty()
                    val height = fmt.height ?: 0
                    if (!mime.startsWith("video/") || height <= 0) return@mapNotNull null
                    if (!AdStreamFilter.isCleanStreamUrl(fmt.url)) return@mapNotNull null
                    VideoTrackOption(
                        url = fmt.url!!,
                        height = height,
                        fps = fmt.fps ?: 30,
                        codec = extractCodec(mime),
                        mimeType = mime.substringBefore(";"),
                        bitrate = fmt.bitrate ?: 0,
                        isVideoOnly = false
                    )
                }

                val hlsUrl = streamingData.hlsManifestUrl?.takeIf { AdStreamFilter.isCleanStreamUrl(it) }
                if (videoOnlyTracks.isEmpty() && muxedTracks.isEmpty() && hlsUrl == null) {
                    return@withContext StreamResult.Error(
                        StreamError.ExtractionFailed("No playable ad-free streams found via InnerTube.")
                    )
                }

                StreamResult.Success(
                    VideoStreams(
                        videoId = videoId,
                        title = parsed.videoDetails?.title.orEmpty(),
                        channelName = parsed.videoDetails?.author.orEmpty(),
                        durationSeconds = parsed.videoDetails?.lengthSeconds?.toLongOrNull() ?: 0L,
                        isLive = parsed.videoDetails?.isLiveContent == true,
                        videoOnlyTracks = videoOnlyTracks,
                        audioTracks = audioTracks,
                        muxedTracks = muxedTracks,
                        hlsUrl = hlsUrl
                    )
                )
            }
        } catch (t: Throwable) {
            StreamResult.Error(
                StreamError.ExtractionFailed(t.message ?: "InnerTube fallback failed.")
            )
        }
    }

    private fun extractCodec(mimeType: String): String {
        val match = Regex("codecs=\"([^\"]+)\"").find(mimeType)
        return match?.groupValues?.getOrNull(1).orEmpty()
    }

    @Serializable
    private data class PlayerRequest(
        val videoId: String,
        val context: PlayerContext
    )

    @Serializable
    private data class PlayerContext(
        val client: ClientInfo
    )

    @Serializable
    private data class ClientInfo(
        val clientName: String,
        val clientVersion: String,
        val androidSdkVersion: Int,
        val osName: String,
        val osVersion: String,
        val hl: String,
        val gl: String
    )

    @Serializable
    private data class PlayerResponse(
        val playabilityStatus: PlayabilityStatus? = null,
        val videoDetails: VideoDetails? = null,
        val streamingData: StreamingData? = null
    )

    @Serializable
    private data class PlayabilityStatus(
        val status: String? = null,
        val reason: String? = null
    )

    @Serializable
    private data class VideoDetails(
        val title: String? = null,
        val author: String? = null,
        val lengthSeconds: String? = null,
        val isLiveContent: Boolean? = null
    )

    @Serializable
    private data class StreamingData(
        val formats: List<FormatItem>? = null,
        val adaptiveFormats: List<FormatItem>? = null,
        val hlsManifestUrl: String? = null
    )

    @Serializable
    private data class FormatItem(
        val url: String? = null,
        val mimeType: String? = null,
        val bitrate: Int? = null,
        val averageBitrate: Int? = null,
        val height: Int? = null,
        val fps: Int? = null
    )
}

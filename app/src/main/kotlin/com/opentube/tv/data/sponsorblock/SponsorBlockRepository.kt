package com.opentube.tv.data.sponsorblock

import android.util.Log
import com.opentube.tv.core.config.SponsorBlockConfig
import com.opentube.tv.data.model.SponsorSegment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Queries SponsorBlock asynchronously for skip segments.
 * Fails silently on HTTP 404, network errors, or timeouts so playback is never blocked.
 */
class SponsorBlockRepository(
    private val client: OkHttpClient,
    private val json: Json
) {
    suspend fun fetchSkipSegments(videoId: String): List<SponsorSegment> {
        if (videoId.isBlank() || SponsorBlockConfig.enabledCategories.isEmpty()) {
            return emptyList()
        }

        val result = withTimeoutOrNull(SponsorBlockConfig.REQUEST_TIMEOUT_MS) {
            withContext(Dispatchers.IO) {
                try {
                    val categoriesJson = json.encodeToString(SponsorBlockConfig.enabledCategories)
                    val url = SponsorBlockConfig.API_BASE_URL.toHttpUrl()
                        .newBuilder()
                        .addQueryParameter("videoID", videoId)
                        .addQueryParameter("categories", categoriesJson)
                        .build()

                    val request = Request.Builder()
                        .url(url)
                        .get()
                        .build()

                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            // 404 simply means no segments exist for this video.
                            return@withContext emptyList()
                        }
                        val body = response.body?.string().orEmpty()
                        if (body.isBlank()) return@withContext emptyList()
                        parseSegmentsJson(body)
                    }
                } catch (t: Throwable) {
                    Log.d(TAG, "SponsorBlock lookup ignored for $videoId: ${t.message}")
                    emptyList()
                }
            }
        }
        return result.orEmpty()
    }

    internal fun parseSegmentsJson(rawJson: String): List<SponsorSegment> {
        val entries = json.decodeFromString<List<ApiSegment>>(rawJson)
        return entries.mapNotNull { entry ->
            if (entry.segment.size < 2) return@mapNotNull null
            val startMs = (entry.segment[0] * 1000.0).toLong()
            val endMs = (entry.segment[1] * 1000.0).toLong()
            if (endMs <= startMs || startMs < 0L) return@mapNotNull null
            SponsorSegment(
                uuid = entry.UUID,
                category = entry.category,
                startMs = startMs,
                endMs = endMs,
                displayMessage = SponsorBlockConfig.displayMessageForCategory(entry.category)
            )
        }.sortedBy { it.startMs }
    }

    @Serializable
    private data class ApiSegment(
        val UUID: String,
        val category: String,
        val segment: List<Double>
    )

    private companion object {
        const val TAG = "SponsorBlockRepo"
    }
}

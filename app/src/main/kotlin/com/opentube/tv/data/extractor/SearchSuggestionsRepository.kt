package com.opentube.tv.data.extractor

import android.util.Log
import com.opentube.tv.core.config.InnerTubeConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Fetches live YouTube search autocomplete suggestions from Google's public
 * suggest endpoint. Fails silently with an empty list so search typing is never blocked.
 */
class SearchSuggestionsRepository(
    private val client: OkHttpClient,
    private val json: Json
) {
    suspend fun getSuggestions(query: String, limit: Int = 8): List<String> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext emptyList()

        try {
            val encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8.name())
            val country = InnerTubeConfig.resolvedCountryCode()
            val url = "https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&hl=en&gl=$country&q=$encoded"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", InnerTubeConfig.DEFAULT_USER_AGENT)
                .header("Accept-Language", InnerTubeConfig.ACCEPT_LANGUAGE)
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext emptyList()
                val body = response.body?.string().orEmpty()
                parseSuggestionsJson(body, json, limit)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Suggestion lookup failed for query=$trimmed", t)
            emptyList()
        }
    }

    companion object {
        private const val TAG = "SearchSuggestionsRepo"

        /**
         * Parses both plain JSON arrays (`["query", ["s1", "s2"], ...]`) and JSONP-wrapped
         * responses (`window.google.ac.h([...])`) cleanly for unit testing and robustness.
         */
        fun parseSuggestionsJson(raw: String, json: Json, limit: Int = 8): List<String> {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return emptyList()

            val jsonPayload = if (trimmed.startsWith("[")) {
                trimmed
            } else {
                val start = trimmed.indexOf('[')
                val end = trimmed.lastIndexOf(']')
                if (start in 0 until end) trimmed.substring(start, end + 1) else return emptyList()
            }

            return runCatching {
                val root = json.parseToJsonElement(jsonPayload).jsonArray
                if (root.size < 2) return emptyList()
                val suggestionsElement = root[1] as? JsonArray ?: return emptyList()
                suggestionsElement
                    .mapNotNull { el ->
                        runCatching {
                            when (el) {
                                is JsonArray -> el.firstOrNull()?.jsonPrimitive?.content
                                else -> el.jsonPrimitive.content
                            }
                        }.getOrNull()?.trim()
                    }
                    .filter { it.isNotBlank() }
                    .distinctBy { it.lowercase() }
                    .take(limit)
            }.getOrDefault(emptyList())
        }
    }
}

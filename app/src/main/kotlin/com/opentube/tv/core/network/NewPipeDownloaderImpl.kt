package com.opentube.tv.core.network

import com.opentube.tv.core.config.InnerTubeConfig
import okhttp3.Headers.Companion.toHeaders
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException
import okhttp3.Request as OkHttpRequest

/**
 * Bridges NewPipeExtractor's [Downloader] SPI to [OkHttpClient] while applying
 * fallback headers from [InnerTubeConfig].
 */
class NewPipeDownloaderImpl(
    private val client: OkHttpClient
) : Downloader() {

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: Request): Response {
        val httpMethod = request.httpMethod()
        val url = request.url()
        val dataToSend = request.dataToSend()

        val mergedHeaders = LinkedHashMap<String, String>()
        mergedHeaders.putAll(InnerTubeConfig.defaultExtractorHeaders())
        request.headers().forEach { (key, values) ->
            if (values.isNotEmpty()) {
                mergedHeaders[key] = values.joinToString(", ")
            }
        }

        val requestBody = when {
            dataToSend != null -> dataToSend.toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())
            httpMethod.equals("POST", ignoreCase = true) ||
                httpMethod.equals("PUT", ignoreCase = true) -> ByteArray(0).toRequestBody(null)
            else -> null
        }

        val okRequest = OkHttpRequest.Builder()
            .method(httpMethod, requestBody)
            .url(url)
            .headers(mergedHeaders.toHeaders())
            .build()

        client.newCall(okRequest).execute().use { response ->
            val code = response.code
            if (code == 429) {
                throw ReCaptchaException("Rate limited (HTTP 429)", url)
            }

            val bodyString = response.body?.string().orEmpty()
            val responseHeaders = response.headers.toMultimap()
            val latestUrl = response.request.url.toString()

            return Response(
                code,
                response.message,
                responseHeaders,
                bodyString,
                latestUrl
            )
        }
    }
}

package com.opentube.tv.data.auth

import android.util.Log
import com.opentube.tv.core.config.OAuthConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale

/**
 * Implements Google's official OAuth 2.0 for TV and Limited-Input Device Applications
 * with multi-account support (switch between or add multiple Google/YouTube accounts).
 */
class GoogleAuthRepository(
    private val client: OkHttpClient,
    private val json: Json,
    private val tokenStore: TokenStore
) {
    private val refreshMutex = Mutex()
    private val _authState = MutableStateFlow<AuthState>(computeInitialState())
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    val isSignedIn: Boolean
        get() = _authState.value is AuthState.SignedIn || tokenStore.getActiveAccount() != null

    fun getCredentials(): OAuthCredentials = tokenStore.getOAuthCredentials()

    fun getSavedProfiles(): List<AccountProfile> = tokenStore.getAccounts().map { it.profile }

    fun saveCredentials(clientId: String, clientSecret: String) {
        tokenStore.saveOAuthCredentials(clientId, clientSecret)
        _authState.value = computeInitialState()
    }

    fun resetToIdle() {
        _authState.value = computeInitialState()
    }

    fun switchAccount(accountKey: String) {
        tokenStore.setActiveAccount(accountKey)
        _authState.value = computeInitialState()
    }

    suspend fun requestDeviceCode(): Result<DeviceCodeInfo> = withContext(Dispatchers.IO) {
        val creds = tokenStore.getOAuthCredentials()
        if (!creds.isConfigured) {
            _authState.value = AuthState.NeedsOAuthConfig
            return@withContext Result.failure(IllegalStateException("OAuth Client ID and Secret are not configured."))
        }

        _authState.value = AuthState.RequestingCode()

        try {
            val formBody = FormBody.Builder()
                .add("client_id", creds.clientId)
                .add("scope", OAuthConfig.SCOPES)
                .build()

            val request = Request.Builder()
                .url(OAuthConfig.DEVICE_CODE_URL)
                .post(formBody)
                .build()

            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val err = runCatching { json.decodeFromString<OAuthErrorResponse>(raw) }.getOrNull()
                    val msg = err?.errorDescription ?: err?.error ?: "Google returned HTTP ${response.code}"
                    _authState.value = AuthState.Error(msg)
                    return@withContext Result.failure(IllegalStateException(msg))
                }

                val parsed = json.decodeFromString<DeviceCodeResponse>(raw)
                val info = DeviceCodeInfo(
                    deviceCode = parsed.deviceCode,
                    userCode = parsed.userCode,
                    verificationUrl = parsed.verificationUrl,
                    expiresInSeconds = parsed.expiresIn,
                    intervalSeconds = parsed.interval.coerceAtLeast(5)
                )
                _authState.value = AuthState.WaitingForUser(info, info.expiresInSeconds)
                Result.success(info)
            }
        } catch (t: Throwable) {
            val msg = t.message ?: "Failed to request device code from Google."
            _authState.value = AuthState.Error(msg)
            Result.failure(t)
        }
    }

    suspend fun pollForAuthorization(deviceCodeInfo: DeviceCodeInfo): Result<AccountProfile> =
        withContext(Dispatchers.IO) {
            val creds = tokenStore.getOAuthCredentials()
            var intervalSec = deviceCodeInfo.intervalSeconds.coerceAtLeast(5)
            val deadlineMs = System.currentTimeMillis() + (deviceCodeInfo.expiresInSeconds * 1000L)

            while (System.currentTimeMillis() < deadlineMs) {
                val remainingSec = ((deadlineMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
                _authState.value = AuthState.WaitingForUser(deviceCodeInfo, remainingSec)

                delay(intervalSec * 1000L)

                val formBody = FormBody.Builder()
                    .add("client_id", creds.clientId)
                    .add("client_secret", creds.clientSecret)
                    .add("device_code", deviceCodeInfo.deviceCode)
                    .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                    .build()

                val request = Request.Builder()
                    .url(OAuthConfig.TOKEN_URL)
                    .post(formBody)
                    .build()

                try {
                    client.newCall(request).execute().use { response ->
                        val raw = response.body?.string().orEmpty()
                        if (response.isSuccessful) {
                            val token = json.decodeFromString<TokenResponse>(raw)
                            val profile = fetchAccountProfile(token.accessToken)
                                ?: AccountProfile(
                                    channelId = "",
                                    displayName = "Google Account ${tokenStore.getAccounts().size + 1}",
                                    handle = "",
                                    avatarUrl = ""
                                )
                            val stored = tokenStore.upsertAccount(
                                profile = profile,
                                accessToken = token.accessToken,
                                refreshToken = token.refreshToken,
                                expiresInSeconds = token.expiresIn
                            )
                            _authState.value = AuthState.SignedIn(
                                profile = stored,
                                allAccounts = getSavedProfiles()
                            )
                            return@withContext Result.success(stored)
                        } else {
                            val err = runCatching { json.decodeFromString<OAuthErrorResponse>(raw) }.getOrNull()
                            when (err?.error) {
                                "authorization_pending" -> Unit
                                "slow_down" -> intervalSec += 5
                                "access_denied" -> {
                                    val msg = "Sign-in was declined on your device."
                                    _authState.value = AuthState.Error(msg)
                                    return@withContext Result.failure(IllegalStateException(msg))
                                }
                                "expired_token" -> {
                                    val msg = "Device code expired. Please generate a new code."
                                    _authState.value = AuthState.Error(msg)
                                    return@withContext Result.failure(IllegalStateException(msg))
                                }
                                else -> {
                                    val msg = err?.errorDescription ?: err?.error ?: "OAuth error (${response.code})"
                                    _authState.value = AuthState.Error(msg)
                                    return@withContext Result.failure(IllegalStateException(msg))
                                }
                            }
                        }
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Transient poll error: ${t.message}")
                }
            }

            val msg = "Device code expired. Please generate a new code."
            _authState.value = AuthState.Error(msg)
            Result.failure(IllegalStateException(msg))
        }

    suspend fun getValidAccessToken(): String? = refreshMutex.withLock {
        val active = tokenStore.getActiveAccount() ?: return null
        val currentToken = tokenStore.getDecryptedAccessToken(active)
        if (currentToken.isNotBlank() && System.currentTimeMillis() < (active.expiresAtMs - 60_000L)) {
            return currentToken
        }

        val refreshToken = tokenStore.getDecryptedRefreshToken(active)
        val creds = tokenStore.getOAuthCredentials()
        if (refreshToken.isBlank() || !creds.isConfigured) {
            return null
        }

        return withContext(Dispatchers.IO) {
            try {
                val formBody = FormBody.Builder()
                    .add("client_id", creds.clientId)
                    .add("client_secret", creds.clientSecret)
                    .add("refresh_token", refreshToken)
                    .add("grant_type", "refresh_token")
                    .build()

                val request = Request.Builder()
                    .url(OAuthConfig.TOKEN_URL)
                    .post(formBody)
                    .build()

                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.w(TAG, "Token refresh failed: HTTP ${response.code}")
                        if (response.code == 400 || response.code == 401) {
                            tokenStore.removeAccount(active.profile.accountKey)
                            _authState.value = computeInitialState()
                        }
                        return@withContext null
                    }
                    val token = json.decodeFromString<TokenResponse>(response.body?.string().orEmpty())
                    tokenStore.updateActiveTokens(
                        accessToken = token.accessToken,
                        refreshToken = token.refreshToken,
                        expiresInSeconds = token.expiresIn
                    )
                    token.accessToken
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Token refresh exception: ${t.message}")
                null
            }
        }
    }

    suspend fun signOutAccount(accountKey: String) = withContext(Dispatchers.IO) {
        val target = tokenStore.getAccounts().firstOrNull { it.profile.accountKey == accountKey }
        val token = tokenStore.getDecryptedAccessToken(target)
            .ifBlank { tokenStore.getDecryptedRefreshToken(target) }
        if (token.isNotBlank()) {
            runCatching {
                val form = FormBody.Builder().add("token", token).build()
                val req = Request.Builder().url(OAuthConfig.REVOKE_URL).post(form).build()
                client.newCall(req).execute().close()
            }
        }
        tokenStore.removeAccount(accountKey)
        _authState.value = computeInitialState()
    }

    suspend fun signOut() {
        val activeKey = tokenStore.getActiveAccountKey() ?: return
        signOutAccount(activeKey)
    }

    private fun fetchAccountProfile(accessToken: String): AccountProfile? {
        return try {
            val url = "${OAuthConfig.YOUTUBE_DATA_API_BASE}/channels?part=snippet,statistics&mine=true"
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val parsed = json.decodeFromString<ChannelsResponse>(response.body?.string().orEmpty())
                val first = parsed.items.firstOrNull() ?: return null
                val subCount = first.statistics?.subscriberCount?.toLongOrNull()
                val subText = if (subCount != null && subCount > 0L) {
                    "${compactCount(subCount)} subscribers"
                } else ""
                AccountProfile(
                    channelId = first.id,
                    displayName = first.snippet.title,
                    handle = first.snippet.customUrl.orEmpty(),
                    avatarUrl = first.snippet.thumbnails.medium?.url
                        ?: first.snippet.thumbnails.default?.url.orEmpty(),
                    subscriberCountText = subText,
                    accountKey = first.id
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed fetching YouTube channel profile: ${t.message}")
            null
        }
    }

    private fun computeInitialState(): AuthState {
        val allAccounts = tokenStore.getAccounts().map { it.profile }
        val active = tokenStore.getActiveAccount()
        return when {
            active != null -> AuthState.SignedIn(
                profile = active.profile,
                allAccounts = allAccounts
            )
            !tokenStore.getOAuthCredentials().isConfigured -> AuthState.NeedsOAuthConfig
            else -> AuthState.SignedOut
        }
    }

    private fun compactCount(v: Long): String = when {
        v >= 1_000_000L -> String.format(Locale.US, "%.1fM", v / 1_000_000.0)
        v >= 1_000L -> String.format(Locale.US, "%.1fK", v / 1_000.0)
        else -> v.toString()
    }

    @Serializable
    private data class DeviceCodeResponse(
        @SerialName("device_code") val deviceCode: String,
        @SerialName("user_code") val userCode: String,
        @SerialName("verification_url") val verificationUrl: String,
        @SerialName("expires_in") val expiresIn: Int,
        val interval: Int = 5
    )

    @Serializable
    private data class TokenResponse(
        @SerialName("access_token") val accessToken: String,
        @SerialName("expires_in") val expiresIn: Long,
        @SerialName("refresh_token") val refreshToken: String? = null
    )

    @Serializable
    private data class OAuthErrorResponse(
        val error: String? = null,
        @SerialName("error_description") val errorDescription: String? = null
    )

    @Serializable
    private data class ChannelsResponse(val items: List<ChannelItem> = emptyList())

    @Serializable
    private data class ChannelItem(
        val id: String,
        val snippet: ChannelSnippet,
        val statistics: ChannelStats? = null
    )

    @Serializable
    private data class ChannelSnippet(
        val title: String,
        val customUrl: String? = null,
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
    private data class ChannelStats(val subscriberCount: String? = null)

    private companion object {
        const val TAG = "GoogleAuthRepo"
    }
}

package com.opentube.tv.data.auth

import kotlinx.serialization.Serializable

@Serializable
data class AccountProfile(
    val channelId: String,
    val displayName: String,
    val handle: String,
    val avatarUrl: String,
    val subscriberCountText: String = "",
    val accountKey: String = channelId
)

@Serializable
data class StoredAccount(
    val profile: AccountProfile,
    val encryptedAccessToken: String,
    val encryptedRefreshToken: String,
    val expiresAtMs: Long
)

data class DeviceCodeInfo(
    val deviceCode: String,
    val userCode: String,
    val verificationUrl: String,
    val expiresInSeconds: Int,
    val intervalSeconds: Int
)

data class OAuthCredentials(
    val clientId: String,
    val clientSecret: String
) {
    val isConfigured: Boolean
        get() = clientId.isNotBlank() && clientSecret.isNotBlank()
}

sealed interface AuthState {
    data object NeedsOAuthConfig : AuthState
    data object SignedOut : AuthState
    data class RequestingCode(val message: String = "Contacting Google...") : AuthState
    data class WaitingForUser(
        val deviceCode: DeviceCodeInfo,
        val secondsRemaining: Int
    ) : AuthState
    data class SignedIn(
        val profile: AccountProfile,
        val allAccounts: List<AccountProfile> = listOf(profile)
    ) : AuthState
    data class Error(val message: String) : AuthState
}

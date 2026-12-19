package com.opentube.tv.data.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.opentube.tv.core.config.OAuthConfig
import kotlinx.serialization.json.Json
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Multi-account encrypted credential & token store backed by Android Keystore (AES-256/GCM).
 * Automatically migrates any legacy single-account session on first read.
 */
class TokenStore(
    context: Context,
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true }
) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveOAuthCredentials(clientId: String, clientSecret: String) {
        prefs.edit()
            .putString(KEY_CLIENT_ID, encrypt(clientId.trim()))
            .putString(KEY_CLIENT_SECRET, encrypt(clientSecret.trim()))
            .apply()
    }

    fun getOAuthCredentials(): OAuthCredentials {
        val storedId = decrypt(prefs.getString(KEY_CLIENT_ID, null))
        val storedSecret = decrypt(prefs.getString(KEY_CLIENT_SECRET, null))
        return OAuthCredentials(
            clientId = storedId.ifBlank { OAuthConfig.DEFAULT_CLIENT_ID },
            clientSecret = storedSecret.ifBlank { OAuthConfig.DEFAULT_CLIENT_SECRET }
        )
    }

    fun getAccounts(): List<StoredAccount> {
        migrateLegacyIfNeeded()
        val raw = prefs.getString(KEY_ACCOUNTS_JSON, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<StoredAccount>>(raw)
        }.getOrDefault(emptyList())
    }

    fun getActiveAccountKey(): String? {
        migrateLegacyIfNeeded()
        val active = prefs.getString(KEY_ACTIVE_ACCOUNT, null)
        val accounts = getAccounts()
        return when {
            !active.isNullOrBlank() && accounts.any { it.profile.accountKey == active } -> active
            accounts.isNotEmpty() -> accounts.first().profile.accountKey
            else -> null
        }
    }

    fun getActiveAccount(): StoredAccount? {
        val activeKey = getActiveAccountKey() ?: return null
        return getAccounts().firstOrNull { it.profile.accountKey == activeKey }
    }

    fun upsertAccount(
        profile: AccountProfile,
        accessToken: String,
        refreshToken: String?,
        expiresInSeconds: Long
    ): AccountProfile {
        val current = getAccounts().toMutableList()
        val key = profile.channelId.ifBlank { profile.accountKey.ifBlank { UUID.randomUUID().toString() } }
        val normalizedProfile = profile.copy(accountKey = key)
        val existingIdx = current.indexOfFirst { it.profile.accountKey == key }
        val expiresAtMs = System.currentTimeMillis() + (expiresInSeconds * 1000L)
        val existingRefresh = if (existingIdx >= 0) current[existingIdx].encryptedRefreshToken else ""
        val storedRefresh = if (!refreshToken.isNullOrBlank()) encrypt(refreshToken) else existingRefresh

        val entry = StoredAccount(
            profile = normalizedProfile,
            encryptedAccessToken = encrypt(accessToken),
            encryptedRefreshToken = storedRefresh,
            expiresAtMs = expiresAtMs
        )

        if (existingIdx >= 0) {
            current[existingIdx] = entry
        } else {
            current.add(entry)
        }

        saveAccountsList(current, activeKey = key)
        return normalizedProfile
    }

    fun updateActiveTokens(accessToken: String, refreshToken: String?, expiresInSeconds: Long) {
        val activeKey = getActiveAccountKey() ?: return
        val current = getAccounts().toMutableList()
        val idx = current.indexOfFirst { it.profile.accountKey == activeKey }
        if (idx < 0) return

        val existing = current[idx]
        val expiresAtMs = System.currentTimeMillis() + (expiresInSeconds * 1000L)
        val storedRefresh = if (!refreshToken.isNullOrBlank()) {
            encrypt(refreshToken)
        } else {
            existing.encryptedRefreshToken
        }
        current[idx] = existing.copy(
            encryptedAccessToken = encrypt(accessToken),
            encryptedRefreshToken = storedRefresh,
            expiresAtMs = expiresAtMs
        )
        saveAccountsList(current, activeKey = activeKey)
    }

    fun setActiveAccount(accountKey: String) {
        if (getAccounts().any { it.profile.accountKey == accountKey }) {
            prefs.edit().putString(KEY_ACTIVE_ACCOUNT, accountKey).apply()
        }
    }

    fun removeAccount(accountKey: String): StoredAccount? {
        val remaining = getAccounts().filterNot { it.profile.accountKey == accountKey }
        val nextActive = if (getActiveAccountKey() == accountKey) {
            remaining.firstOrNull()?.profile?.accountKey
        } else {
            getActiveAccountKey()
        }
        saveAccountsList(remaining, activeKey = nextActive)
        return remaining.firstOrNull { it.profile.accountKey == nextActive }
    }

    fun getDecryptedAccessToken(account: StoredAccount? = getActiveAccount()): String =
        decrypt(account?.encryptedAccessToken)

    fun getDecryptedRefreshToken(account: StoredAccount? = getActiveAccount()): String =
        decrypt(account?.encryptedRefreshToken)

    fun getAccessToken(): String = getDecryptedAccessToken()
    fun getRefreshToken(): String = getDecryptedRefreshToken()
    fun getExpiresAtMs(): Long = getActiveAccount()?.expiresAtMs ?: 0L

    fun clearSession() {
        prefs.edit()
            .remove(KEY_ACCOUNTS_JSON)
            .remove(KEY_ACTIVE_ACCOUNT)
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_EXPIRES_AT_MS)
            .remove(KEY_CHANNEL_ID)
            .remove(KEY_DISPLAY_NAME)
            .remove(KEY_HANDLE)
            .remove(KEY_AVATAR_URL)
            .remove(KEY_SUB_COUNT)
            .apply()
    }

    private fun saveAccountsList(accounts: List<StoredAccount>, activeKey: String?) {
        val editor = prefs.edit()
        editor.putString(KEY_ACCOUNTS_JSON, json.encodeToString(accounts))
        if (activeKey.isNullOrBlank()) {
            editor.remove(KEY_ACTIVE_ACCOUNT)
        } else {
            editor.putString(KEY_ACTIVE_ACCOUNT, activeKey)
        }
        editor.apply()
    }

    private fun migrateLegacyIfNeeded() {
        if (prefs.contains(KEY_ACCOUNTS_JSON)) return
        val legacyName = prefs.getString(KEY_DISPLAY_NAME, null).orEmpty()
        val legacyAccess = prefs.getString(KEY_ACCESS_TOKEN, null).orEmpty()
        val legacyRefresh = prefs.getString(KEY_REFRESH_TOKEN, null).orEmpty()
        if (legacyName.isBlank() && legacyAccess.isBlank() && legacyRefresh.isBlank()) return

        val channelId = prefs.getString(KEY_CHANNEL_ID, "").orEmpty()
        val key = channelId.ifBlank { UUID.randomUUID().toString() }
        val profile = AccountProfile(
            channelId = channelId,
            displayName = legacyName.ifBlank { "Google Account" },
            handle = prefs.getString(KEY_HANDLE, "").orEmpty(),
            avatarUrl = prefs.getString(KEY_AVATAR_URL, "").orEmpty(),
            subscriberCountText = prefs.getString(KEY_SUB_COUNT, "").orEmpty(),
            accountKey = key
        )
        val entry = StoredAccount(
            profile = profile,
            encryptedAccessToken = legacyAccess,
            encryptedRefreshToken = legacyRefresh,
            expiresAtMs = prefs.getLong(KEY_EXPIRES_AT_MS, 0L)
        )
        prefs.edit()
            .putString(KEY_ACCOUNTS_JSON, json.encodeToString(listOf(entry)))
            .putString(KEY_ACTIVE_ACCOUNT, key)
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_REFRESH_TOKEN)
            .remove(KEY_EXPIRES_AT_MS)
            .remove(KEY_CHANNEL_ID)
            .remove(KEY_DISPLAY_NAME)
            .remove(KEY_HANDLE)
            .remove(KEY_AVATAR_URL)
            .remove(KEY_SUB_COUNT)
            .apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        keyStore.getKey(KEY_ALIAS, null)?.let { return it as SecretKey }

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            KEYSTORE_PROVIDER
        )
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun encrypt(plainText: String): String {
        if (plainText.isEmpty()) return ""
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(1 + iv.size + encrypted.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(encrypted, 0, combined, 1 + iv.size, encrypted.size)
            Base64.encodeToString(combined, Base64.NO_WRAP)
        }.getOrDefault("")
    }

    private fun decrypt(encoded: String?): String {
        if (encoded.isNullOrBlank()) return ""
        return runCatching {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size < 2) return ""
            val ivLen = combined[0].toInt() and 0xFF
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val cipherBytes = combined.copyOfRange(1 + ivLen, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        }.getOrDefault("")
    }

    private companion object {
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val KEY_ALIAS = "opentube_tv_oauth_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val PREFS_NAME = "opentube_auth_store"
        const val KEY_CLIENT_ID = "client_id"
        const val KEY_CLIENT_SECRET = "client_secret"
        const val KEY_ACCOUNTS_JSON = "accounts_json"
        const val KEY_ACTIVE_ACCOUNT = "active_account_key"
        // Legacy single-account keys (migrated automatically)
        const val KEY_ACCESS_TOKEN = "access_token"
        const val KEY_REFRESH_TOKEN = "refresh_token"
        const val KEY_EXPIRES_AT_MS = "expires_at_ms"
        const val KEY_CHANNEL_ID = "channel_id"
        const val KEY_DISPLAY_NAME = "display_name"
        const val KEY_HANDLE = "handle"
        const val KEY_AVATAR_URL = "avatar_url"
        const val KEY_SUB_COUNT = "sub_count"
    }
}

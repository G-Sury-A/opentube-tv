package com.opentube.tv.core.config

/**
 * Configuration for Google OAuth 2.0 TV & Limited-Input Device Flow
 * and YouTube Data API v3 account endpoints.
 *
 * To enable Google account sign-in without hardcoding credentials in source:
 * 1. Open Google Cloud Console -> APIs & Services -> Enable "YouTube Data API v3".
 * 2. Credentials -> Create Credentials -> OAuth client ID -> "TVs and Limited Input devices".
 * 3. Paste your Client ID and Client Secret below OR enter them directly inside the
 *    app's Account -> Setup OAuth screen (stored encrypted via Android Keystore).
 */
object OAuthConfig {

    const val DEVICE_CODE_URL = "https://oauth2.googleapis.com/device/code"
    const val TOKEN_URL = "https://oauth2.googleapis.com/token"
    const val REVOKE_URL = "https://oauth2.googleapis.com/revoke"
    const val YOUTUBE_DATA_API_BASE = "https://www.googleapis.com/youtube/v3"

    // Broad readonly scope supported by Google's TV & Limited-Input Device flow.
    // (Note: youtube.force-ssl is NOT supported by the device flow.)
    const val SCOPES = "https://www.googleapis.com/auth/youtube.readonly"

    // Optional compile-time defaults (leave blank to configure inside the app UI).
    const val DEFAULT_CLIENT_ID = ""
    const val DEFAULT_CLIENT_SECRET = ""
}

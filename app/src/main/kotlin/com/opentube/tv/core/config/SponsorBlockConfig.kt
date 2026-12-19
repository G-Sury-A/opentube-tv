package com.opentube.tv.core.config

/**
 * Centralized SponsorBlock API and skip-category configuration.
 *
 * Modify [enabledCategories] to enable or disable auto-skipped segment types.
 */
object SponsorBlockConfig {

    const val API_BASE_URL = "https://sponsor.ajay.app/api/skipSegments"
    const val REQUEST_TIMEOUT_MS = 3_500L

    val enabledCategories: List<String> = listOf(
        "sponsor",
        "selfpromo",
        "interaction",
        "intro",
        "outro"
    )

    fun displayMessageForCategory(category: String): String = when (category) {
        "sponsor" -> "Skipped sponsor segment"
        "selfpromo" -> "Skipped self-promo segment"
        "interaction" -> "Skipped interaction reminder"
        "intro" -> "Skipped intro segment"
        "outro" -> "Skipped outro segment"
        else -> "Skipped $category segment"
    }
}

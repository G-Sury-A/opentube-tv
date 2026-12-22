package com.opentube.tv.core.config

/**
 * Centralized ranking, recommendation, search-weight, and Shorts discovery config.
 * Tune weights or curated reliable English channels here without touching UI/ViewModel code.
 */
object RecommendationConfig {

    // Search ranking weights — strictly Accuracy (highest) > Recommendation > Quality.
    const val SEARCH_WEIGHT_ACCURACY = 0.55
    const val SEARCH_WEIGHT_RECOMMENDATION = 0.25
    const val SEARCH_WEIGHT_QUALITY = 0.20

    // For You feed layout cadence: 2 video rows followed by 1 dedicated Shorts shelf, repeating endlessly.
    const val FOR_YOU_VIDEOS_PER_ROW = 3
    const val FOR_YOU_VIDEO_ROWS_BEFORE_SHORTS = 2
    const val FOR_YOU_SHORTS_PER_SHELF = 10

    // Shorts detection & quality thresholds
    const val SHORTS_MAX_DURATION_SECONDS = 180L
    const val SHORTS_STRONG_DURATION_SECONDS = 65L
    const val SHORTS_MIN_QUALITY_VIEWS = 25_000L

    // Time decay for channel & topic affinity (half-life in days)
    const val AFFINITY_HALF_LIFE_DAYS = 14.0

    // Recommendation scoring bonuses
    const val VIDEO_CHANNEL_AFFINITY_WEIGHT = 0.34
    const val VIDEO_TOPIC_OVERLAP_WEIGHT = 0.22
    const val VIDEO_SUBSCRIPTION_BOOST = 0.16
    const val VIDEO_QUALITY_WEIGHT = 0.22
    const val VIDEO_FRESHNESS_WEIGHT = 0.10

    // Shorts shelf scoring weights (subscribed & repeatedly watched get the bigger share,
    // mixed with trusted English legacy channels for discovery).
    const val SHORTS_SUBSCRIPTION_BOOST = 0.36
    const val SHORTS_USER_CHANNEL_AFFINITY_WEIGHT = 0.46
    const val SHORTS_REPEATED_WATCH_BOOST = 0.24
    const val SHORTS_PREFERENCE_RATIO_BOOST = 0.32
    const val SHORTS_LEGACY_CHANNEL_BOOST = 0.20
    const val SHORTS_QUALITY_WEIGHT = 0.24
    const val SHORTS_TOPIC_OVERLAP_WEIGHT = 0.14
    const val SHORTS_ENGLISH_BONUS = 0.08
    const val SHORTS_LOW_VIEW_PENALTY = 0.20
    // Interleave ratio on Shorts shelves when user/subscribed Shorts exist: 2 user/subbed : 1 legacy.
    const val SHORTS_USER_TO_LEGACY_INTERLEAVE_RATIO = 2

    // Diversity control: max cards from the same channel inside a rolling window
    const val MAX_PER_CHANNEL_IN_WINDOW = 2
    const val DIVERSITY_WINDOW_SIZE = 6

    // Highly reliable, legacy English channels prioritized on the opening Shorts shelves.
    val LEGACY_ENGLISH_RELIABLE_CHANNELS: Set<String> = setOf(
        "bbc news",
        "bbc earth",
        "bbc",
        "national geographic",
        "vox",
        "kurzgesagt",
        "kurzgesagt in a nutshell",
        "veritasium",
        "ted ed",
        "ted",
        "smartereveryday",
        "marques brownlee",
        "mkbhd",
        "crashcourse",
        "cnbc",
        "espn",
        "the verge",
        "wired",
        "pbs space time",
        "pbs eons",
        "scishow",
        "tom scott",
        "computerphile",
        "numberphile",
        "practical engineering",
        "real engineering",
        "nasa",
        "smithsonian channel",
        "bloomberg television",
        "financial times",
        "reuters",
        "associated press",
        "dw news",
        "history",
        "linus tech tips",
        "3blue1brown",
        "vsauce",
        "cleo abram",
        "johnny harris",
        "wendover productions",
        "half as interesting"
    )

    // Seed queries used to populate high-quality legacy English Shorts when cold-starting or rotating shelves.
    val LEGACY_ENGLISH_SHORTS_SEEDS: List<String> = listOf(
        "Veritasium shorts",
        "Kurzgesagt shorts",
        "BBC Earth shorts",
        "National Geographic shorts",
        "Vox shorts",
        "TED-Ed shorts",
        "Marques Brownlee shorts",
        "BBC News shorts",
        "SmarterEveryDay shorts",
        "NASA shorts"
    )

    // General high-engagement English video seeds for cold-start endless For You feeds.
    val COLD_START_VIDEO_SEEDS: List<String> = listOf(
        "science documentary explained",
        "technology review",
        "world news analysis",
        "engineering marvels",
        "space exploration update",
        "history deep dive"
    )
}

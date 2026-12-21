package com.opentube.tv.data.model

/**
 * Paginated stream/feed result with an opaque cursor token managed by the repository.
 */
data class PagedVideos(
    val items: List<VideoItem>,
    val nextPageToken: String? = null
)

/**
 * Section rows rendered inside the endless For You vertical feed:
 * two [VideoRow] layers followed by one scrollable horizontal [ShortsShelf], repeating endlessly.
 */
sealed interface ForYouSection {
    val key: String

    data class VideoRow(
        override val key: String,
        val videos: List<VideoItem>,
        val startIndex: Int
    ) : ForYouSection

    data class ShortsShelf(
        override val key: String,
        val title: String,
        val subtitle: String,
        val shorts: List<VideoItem>
    ) : ForYouSection
}

enum class SearchFilter(val label: String) {
    ALL("All"),
    VIDEOS("Videos"),
    SHORTS("Shorts")
}

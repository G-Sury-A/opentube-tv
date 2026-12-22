package com.opentube.tv.data.shorts

import com.opentube.tv.data.model.VideoItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-memory handoff for the vertical scrollable Shorts queue so navigation routes stay small
 * and the Shorts player can seamlessly append endless pages fetched from the repository.
 */
class ShortsQueueHolder {
    private val _items = MutableStateFlow<List<VideoItem>>(emptyList())
    val items: StateFlow<List<VideoItem>> = _items.asStateFlow()

    var sourceLabel: String = "Shorts"
        private set

    fun setQueue(shorts: List<VideoItem>, sourceLabel: String = "Shorts") {
        this.sourceLabel = sourceLabel
        _items.value = shorts.distinctBy { it.id }
    }

    fun appendShorts(more: List<VideoItem>, excludedIds: Set<String> = emptySet()) {
        if (more.isEmpty()) return
        val existingIds = _items.value.map { it.id }.toHashSet()
        val uniqueNew = more.filter { it.id !in excludedIds && existingIds.add(it.id) }
        if (uniqueNew.isNotEmpty()) {
            _items.value = _items.value + uniqueNew
        }
    }
}

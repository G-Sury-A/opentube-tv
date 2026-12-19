package com.opentube.tv.data.model

data class SponsorSegment(
    val uuid: String,
    val category: String,
    val startMs: Long,
    val endMs: Long,
    val displayMessage: String
)

package com.opentube.tv.data.model

enum class QualityOption(
    val label: String,
    val targetHeight: Int?
) {
    AUTO("Auto", null),
    P2160("4K", 2160),
    P1080("1080p", 1080),
    P720("720p", 720),
    P480("480p", 480)
}

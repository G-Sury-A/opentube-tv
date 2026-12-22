package com.opentube.tv.data.model

data class VideoTrackOption(
    val url: String,
    val height: Int,
    val fps: Int,
    val codec: String,
    val mimeType: String,
    val bitrate: Int,
    val isVideoOnly: Boolean
) {
    /**
     * Prioritizes H.264 (avc1) and VP9 (vp9/vp09) over AV1 (av01) so older
     * Android TV hardware decoders do not fall back to choppy software AV1 decoding.
     */
    fun codecPriority(): Int {
        val normalized = "${codec.lowercase()} ${mimeType.lowercase()}"
        return when {
            normalized.contains("avc") || normalized.contains("h264") -> 3
            normalized.contains("vp9") || normalized.contains("vp09") -> 2
            normalized.contains("av01") || normalized.contains("av1") -> 1
            else -> 0
        }
    }

    fun isHardwareFriendlyCodec(): Boolean = codecPriority() >= 2
}

data class AudioTrackOption(
    val url: String,
    val codec: String,
    val mimeType: String,
    val averageBitrate: Int
) {
    fun audioPriority(): Int {
        val normalized = "${codec.lowercase()} ${mimeType.lowercase()}"
        return when {
            normalized.contains("opus") -> 3
            normalized.contains("mp4a") || normalized.contains("aac") -> 2
            else -> 1
        }
    }
}

sealed interface SelectedPlaybackSource {
    data class MergedAdaptive(
        val video: VideoTrackOption,
        val audio: AudioTrackOption
    ) : SelectedPlaybackSource

    data class ProgressiveMuxed(
        val stream: VideoTrackOption
    ) : SelectedPlaybackSource

    data class Hls(
        val hlsUrl: String
    ) : SelectedPlaybackSource
}

data class VideoStreams(
    val videoId: String,
    val title: String,
    val channelName: String,
    val durationSeconds: Long,
    val isLive: Boolean,
    val videoOnlyTracks: List<VideoTrackOption>,
    val audioTracks: List<AudioTrackOption>,
    val muxedTracks: List<VideoTrackOption>,
    val hlsUrl: String? = null
) {
    fun selectSource(
        quality: QualityOption,
        maxAutoHeight: Int = 1080
    ): SelectedPlaybackSource? {
        if (isLive && !hlsUrl.isNullOrBlank()) {
            return SelectedPlaybackSource.Hls(hlsUrl)
        }

        val bestAudio = selectBestAudio()
        if (videoOnlyTracks.isNotEmpty() && bestAudio != null) {
            val selectedVideo = selectVideoTrack(videoOnlyTracks, quality, maxAutoHeight)
            if (selectedVideo != null) {
                return SelectedPlaybackSource.MergedAdaptive(
                    video = selectedVideo,
                    audio = bestAudio
                )
            }
        }

        val fallbackMuxed = selectVideoTrack(muxedTracks, quality, maxAutoHeight)
        if (fallbackMuxed != null) {
            return SelectedPlaybackSource.ProgressiveMuxed(fallbackMuxed)
        }

        if (!hlsUrl.isNullOrBlank()) {
            return SelectedPlaybackSource.Hls(hlsUrl)
        }

        return null
    }

    fun hasSeparateAdaptiveStreams(): Boolean =
        videoOnlyTracks.isNotEmpty() && audioTracks.isNotEmpty()

    /**
     * Selects a lightweight, muted preview stream (prefers 360p/480p H.264/VP9 video-only
     * so previews start quickly and stay light on 1.4 GB RAM Android TV hardware).
     */
    fun selectPreviewSource(): SelectedPlaybackSource? {
        if (isLive) return null

        val previewVideo = selectPreviewTrack(videoOnlyTracks)
        if (previewVideo != null) {
            return SelectedPlaybackSource.ProgressiveMuxed(previewVideo)
        }

        val previewMuxed = selectPreviewTrack(muxedTracks)
        if (previewMuxed != null) {
            return SelectedPlaybackSource.ProgressiveMuxed(previewMuxed)
        }

        if (!hlsUrl.isNullOrBlank()) {
            return SelectedPlaybackSource.Hls(hlsUrl)
        }

        return null
    }

    private fun selectPreviewTrack(candidates: List<VideoTrackOption>): VideoTrackOption? {
        if (candidates.isEmpty()) return null
        val preferredRange = candidates.filter { it.height in 240..480 }
        val pool = preferredRange.ifEmpty { candidates }
        val hwFriendly = pool.filter { it.isHardwareFriendlyCodec() }.ifEmpty { pool }
        return hwFriendly.maxWithOrNull(
            compareBy<VideoTrackOption> { it.codecPriority() }
                .thenBy { if (it.height in 320..480) 1 else 0 }
                .thenBy { -kotlin.math.abs(it.height - 360) }
                .thenBy { -it.bitrate }
        )
    }

    private fun selectBestAudio(): AudioTrackOption? =
        audioTracks.maxWithOrNull(
            compareBy<AudioTrackOption> { it.audioPriority() }
                .thenBy { it.averageBitrate }
        )

    private fun selectVideoTrack(
        candidates: List<VideoTrackOption>,
        quality: QualityOption,
        maxAutoHeight: Int
    ): VideoTrackOption? {
        if (candidates.isEmpty()) return null

        val targetHeight = quality.targetHeight ?: maxAutoHeight.coerceAtLeast(480)
        val exactOrLower = candidates.filter { it.height in 1..targetHeight }
        val matchingPool = if (exactOrLower.isNotEmpty()) {
            val highestAtOrBelow = exactOrLower.maxOf { it.height }
            exactOrLower.filter { it.height == highestAtOrBelow }
        } else {
            val lowestAbove = candidates.minOf { it.height }
            candidates.filter { it.height == lowestAbove }
        }

        // Prefer H.264 / VP9 hardware-friendly codecs over AV1 whenever available.
        val hwFriendly = matchingPool.filter { it.isHardwareFriendlyCodec() }
        val preferredPool = hwFriendly.ifEmpty { matchingPool }

        return preferredPool.maxWithOrNull(
            compareBy<VideoTrackOption> { it.height }
                .thenBy { it.codecPriority() }
                .thenBy { it.fps }
                .thenBy { it.bitrate }
        )
    }
}

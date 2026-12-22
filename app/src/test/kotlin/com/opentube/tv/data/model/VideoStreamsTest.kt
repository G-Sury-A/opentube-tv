package com.opentube.tv.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoStreamsTest {

    @Test
    fun `auto quality caps at display height and prioritizes H264 and VP9 over AV1`() {
        val streams = VideoStreams(
            videoId = "abc12345678",
            title = "Test Video",
            channelName = "Channel",
            durationSeconds = 120,
            isLive = false,
            videoOnlyTracks = listOf(
                VideoTrackOption("https://cdn/2160-vp9", 2160, 60, "vp9", "video/webm", 12_000_000, true),
                VideoTrackOption("https://cdn/1080-av1", 1080, 60, "av01.0.12M.08", "video/mp4", 4_500_000, true),
                VideoTrackOption("https://cdn/1080-vp9", 1080, 60, "vp9", "video/webm", 4_000_000, true),
                VideoTrackOption("https://cdn/1080-h264", 1080, 30, "avc1.640028", "video/mp4", 3_500_000, true)
            ),
            audioTracks = listOf(
                AudioTrackOption("https://cdn/audio-aac", "mp4a.40.2", "audio/mp4", 128_000),
                AudioTrackOption("https://cdn/audio-opus", "opus", "audio/webm", 160_000)
            ),
            muxedTracks = emptyList()
        )

        val auto1080 = streams.selectSource(QualityOption.AUTO, maxAutoHeight = 1080)
        assertTrue(auto1080 is SelectedPlaybackSource.MergedAdaptive)
        val merged1080 = auto1080 as SelectedPlaybackSource.MergedAdaptive
        assertEquals("https://cdn/1080-h264", merged1080.video.url)
        assertEquals("https://cdn/audio-opus", merged1080.audio.url)

        val explicit4k = streams.selectSource(QualityOption.P2160, maxAutoHeight = 1080) as SelectedPlaybackSource.MergedAdaptive
        assertEquals("https://cdn/2160-vp9", explicit4k.video.url)
    }

    @Test
    fun `specific quality selects matching resolution and closest lower fallback`() {
        val streams = VideoStreams(
            videoId = "abc12345678",
            title = "Test Video",
            channelName = "Channel",
            durationSeconds = 120,
            isLive = false,
            videoOnlyTracks = listOf(
                VideoTrackOption("https://cdn/1080-vp9", 1080, 30, "vp9", "video/webm", 3_000_000, true),
                VideoTrackOption("https://cdn/480-h264", 480, 30, "avc1.4d401f", "video/mp4", 900_000, true)
            ),
            audioTracks = listOf(
                AudioTrackOption("https://cdn/audio-opus", "opus", "audio/webm", 128_000)
            ),
            muxedTracks = emptyList()
        )

        val selected720 = streams.selectSource(QualityOption.P720) as SelectedPlaybackSource.MergedAdaptive
        assertEquals(480, selected720.video.height)

        val selected1080 = streams.selectSource(QualityOption.P1080) as SelectedPlaybackSource.MergedAdaptive
        assertEquals(1080, selected1080.video.height)
    }

    @Test
    fun `selectPreviewSource prefers lightweight hardware-friendly 360p stream and skips live`() {
        val vod = VideoStreams(
            videoId = "abc12345678",
            title = "Preview Test",
            channelName = "Channel",
            durationSeconds = 300,
            isLive = false,
            videoOnlyTracks = listOf(
                VideoTrackOption("https://cdn/1080-h264", 1080, 30, "avc1.640028", "video/mp4", 3_500_000, true),
                VideoTrackOption("https://cdn/360-av1", 360, 30, "av01.0.01M.08", "video/mp4", 250_000, true),
                VideoTrackOption("https://cdn/360-h264", 360, 30, "avc1.4d401e", "video/mp4", 400_000, true),
                VideoTrackOption("https://cdn/480-h264", 480, 30, "avc1.4d401f", "video/mp4", 700_000, true)
            ),
            audioTracks = emptyList(),
            muxedTracks = emptyList()
        )
        val preview = vod.selectPreviewSource() as SelectedPlaybackSource.ProgressiveMuxed
        assertEquals("https://cdn/360-h264", preview.stream.url)

        val live = vod.copy(isLive = true, hlsUrl = "https://cdn/live.m3u8")
        assertEquals(null, live.selectPreviewSource())
    }
}

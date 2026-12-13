package com.alonenitin.mytube.editor

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorStudioExportSupportTest {
    private fun clip(
        overlayText: String = "",
        x: Float = 0f,
        y: Float = 0.72f
    ) = StudioClip(
        id = "clip-1",
        trackId = "video-1",
        sourceUri = "content://media/video/1",
        mediaType = "video/mp4",
        timelineStartMs = 0L,
        sourceStartMs = 0L,
        sourceEndMs = 5_000L,
        overlayText = overlayText,
        overlayPositionX = x,
        overlayPositionY = y
    )

    private fun videoTrack(vararg clips: StudioClip) = StudioTrack(
        id = "video-1",
        kind = StudioTrackKind.VIDEO,
        name = "Video",
        clips = clips.toList()
    )

    @Test fun allowsVideoTrackWithLeadingAndInternalTimelineGaps() {
        val first = clip().copy(timelineStartMs = 500L, sourceEndMs = 2_000L)
        val second = clip().copy(id = "clip-2", timelineStartMs = 3_000L, sourceEndMs = 2_000L)
        assertTrue(studioVideoTrackCanBeComposed(videoTrack(first, second), 5_000L))
    }

    @Test fun allowsContiguousVideoTrackAndRejectsOverlaps() {
        val first = clip().copy(sourceEndMs = 2_000L)
        val second = clip().copy(id = "clip-2", timelineStartMs = 2_000L, sourceEndMs = 2_000L)
        assertTrue(studioVideoTrackCanBeComposed(videoTrack(first, second), 4_000L))
        assertFalse(studioVideoTrackCanBeComposed(
            videoTrack(first, second.copy(timelineStartMs = 1_500L)), 3_500L
        ))
    }

    @Test fun rejectsInvalidVideoTrackGapExportRequests() {
        val valid = clip().copy(timelineStartMs = 500L)
        assertFalse(studioVideoTrackCanBeComposed(videoTrack(valid), 4_000L))
        assertFalse(studioVideoTrackCanBeComposed(videoTrack(valid.copy(trackId = "other")), 5_500L))
        assertFalse(studioVideoTrackCanBeComposed(videoTrack(valid.copy(mediaType = "image/png")), 5_500L))
    }

    @Test fun allowsNoOverlayAndDefaultBottomCenterOverlay() {
        assertTrue(studioVideoOverlaysHaveExportablePosition(listOf(clip())))
        assertTrue(studioVideoOverlaysHaveExportablePosition(listOf(clip("Klyro"))))
    }

    @Test fun allowsCustomOverlayPositionsWithinNormalizedFrameBounds() {
        assertTrue(studioVideoOverlaysHaveExportablePosition(listOf(clip("Klyro", y = 0f))))
        assertTrue(studioVideoOverlaysHaveExportablePosition(listOf(clip("Klyro", x = 0.5f))))
        assertTrue(studioVideoOverlaysHaveExportablePosition(listOf(clip("Klyro", x = -1f, y = 1f))))
    }

    @Test fun rejectsNonFiniteOrOutOfRangeOverlayPositions() {
        assertFalse(studioVideoOverlaysHaveExportablePosition(listOf(clip("Klyro", x = Float.NaN))))
        assertFalse(studioVideoOverlaysHaveExportablePosition(listOf(clip("Klyro", y = 1.01f))))
    }

    @Test fun ignoresPositionForClipsWithoutOverlayText() {
        assertTrue(studioVideoOverlaysHaveExportablePosition(listOf(clip(x = 0.5f, y = -0.5f))))
    }

    @Test fun allowsFiniteOpacityAcrossTheSupportedAlphaRange() {
        assertTrue(studioClipsHaveExportableOpacity(emptyList()))
        assertTrue(studioClipsHaveExportableOpacity(listOf(clip())))
        assertTrue(studioClipsHaveExportableOpacity(listOf(clip().copy(opacity = 0.5f))))
        assertTrue(studioClipsHaveExportableOpacity(listOf(clip().copy(opacity = 0f))))
        assertTrue(studioClipsHaveExportableOpacity(listOf(clip().copy(opacity = 1f))))
    }

    @Test fun rejectsNonFiniteOrOutOfRangeClipOpacity() {
        assertFalse(studioClipsHaveExportableOpacity(listOf(clip().copy(opacity = Float.NaN))))
        assertFalse(studioClipsHaveExportableOpacity(listOf(clip().copy(opacity = Float.POSITIVE_INFINITY))))
        assertFalse(studioClipsHaveExportableOpacity(listOf(clip().copy(opacity = -0.01f))))
        assertFalse(studioClipsHaveExportableOpacity(listOf(clip().copy(opacity = 1.01f))))
    }
}

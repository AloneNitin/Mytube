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

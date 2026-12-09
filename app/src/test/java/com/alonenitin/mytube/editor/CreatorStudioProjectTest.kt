package com.alonenitin.mytube.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CreatorStudioProjectTest {
    private fun clip(speed: Float = 1f) = StudioClip(
        id = "clip-1", trackId = "video-1", sourceUri = "content://media/video/1",
        mediaType = "video/mp4", timelineStartMs = 0L, sourceStartMs = 0L,
        sourceEndMs = 10_000L, playbackSpeed = speed
    )

    @Test fun acceptsAValidMultiTrackProject() {
        val video = StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(clip()))
        val music = StudioTrack("music-1", StudioTrackKind.AUDIO, "Music")
        val project = StudioProject("project-1", "My edit", tracks = listOf(video, music))
        assertTrue(project.validationErrors().isEmpty())
        assertEquals(10_000L, project.durationMs())
    }

    @Test fun rejectsDuplicateIdsAndMissingTrackReferences() {
        val first = clip()
        val duplicate = first.copy(trackId = "missing-track")
        val project = StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(first, duplicate))
        ))
        val errors = project.validationErrors().joinToString(" ")
        assertTrue(errors.contains("unique"))
        assertTrue(errors.contains("missing track"))
    }

    @Test fun rejectsInvalidSpeedAndTiming() {
        val project = StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(clip(5f).copy(sourceEndMs = 0L)))
        ))
        assertTrue(project.validationErrors().isNotEmpty())
    }

    @Test fun splitsAtTimelinePositionAndMapsSpeedToSourceTime() {
        val split = splitStudioClip(clip(speed = 2f), 2_000L)
        val result = split ?: error("Expected a valid split")
        assertNotNull(result)
        assertEquals(4_000L, result.first.sourceEndMs)
        assertEquals(4_000L, result.second.sourceStartMs)
        assertEquals(2_000L, result.second.timelineStartMs)
        assertEquals(2_000L, result.first.timelineDurationMs)
    }

    @Test fun refusesSplitsAtEdgesOrOutsideClip() {
        assertNull(splitStudioClip(clip(), 0L))
        assertNull(splitStudioClip(clip(), 10_000L))
        assertNull(splitStudioClip(clip(), 20_000L))
    }
}

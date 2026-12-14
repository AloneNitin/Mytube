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

    @Test fun visualCompositionLayersPreserveTrackOrderAndTimelineOrder() {
        val baseLater = clip().copy(id = "base-later", timelineStartMs = 5_000L)
        val baseEarlier = clip().copy(id = "base-earlier", timelineStartMs = 0L)
        val overlay = clip().copy(
            id = "overlay-1", trackId = "overlay-track", timelineStartMs = 2_000L,
            opacity = 0.5f
        )
        val music = StudioTrack(
            "music", StudioTrackKind.AUDIO, "Music",
            clips = listOf(clip().copy(id = "audio", trackId = "music"))
        )
        val project = StudioProject("p", "Layers", tracks = listOf(
            StudioTrack("base", StudioTrackKind.VIDEO, "Base", clips = listOf(baseLater, baseEarlier)),
            music,
            StudioTrack("overlay-track", StudioTrackKind.OVERLAY, "Overlay", clips = listOf(overlay))
        ))

        val layers = studioVisualLayersForComposition(project)

        assertEquals(listOf("base-earlier", "base-later", "overlay-1"), layers.map { it.clip.id })
        assertEquals(listOf(0, 0, 2), layers.map { it.layerOrder })
        assertEquals(listOf("base", "base", "overlay-track"), layers.map { it.trackId })
        assertEquals(StudioTrackKind.OVERLAY, layers.last().trackKind)
    }

    @Test fun resolvesActiveVisualLayersWithHalfOpenBoundariesAndOpacity() {
        val base = clip().copy(sourceEndMs = 5_000L)
        val overlay = clip().copy(
            id = "overlay", trackId = "overlay-track",
            timelineStartMs = 2_000L, sourceEndMs = 3_000L, opacity = 0.5f
        )
        val invisible = clip().copy(
            id = "invisible", trackId = "overlay-track",
            timelineStartMs = 1_000L, sourceEndMs = 4_000L, opacity = 0f
        )
        val project = StudioProject("p", "Layers", tracks = listOf(
            StudioTrack("base", StudioTrackKind.VIDEO, "Base", clips = listOf(base)),
            StudioTrack("overlay-track", StudioTrackKind.OVERLAY, "Overlay",
                clips = listOf(overlay, invisible))
        ))

        assertEquals(emptyList<String>(), studioVisualLayersAt(project, -1L).map { it.clip.id })
        assertEquals(listOf("clip-1"), studioVisualLayersAt(project, 0L).map { it.clip.id })
        assertEquals(listOf("clip-1", "overlay"),
            studioVisualLayersAt(project, 2_000L).map { it.clip.id })
        assertEquals(listOf("clip-1", "overlay"),
            studioVisualLayersAt(project, 4_999L).map { it.clip.id })
        assertEquals(emptyList<String>(), studioVisualLayersAt(project, 5_000L).map { it.clip.id })
    }

    @Test fun visualCompositionSegmentsPartitionOverlapsAndKeepTransparentGaps() {
        val first = clip().copy(id = "first", sourceEndMs = 2_000L)
        val second = clip().copy(
            id = "second", timelineStartMs = 4_000L,
            sourceStartMs = 0L, sourceEndMs = 2_000L
        )
        val overlay = clip().copy(
            id = "overlay", trackId = "overlay-track", timelineStartMs = 1_000L,
            sourceStartMs = 0L, sourceEndMs = 2_000L, opacity = 0.5f
        )
        val project = StudioProject("p", "Segments", tracks = listOf(
            StudioTrack("video", StudioTrackKind.VIDEO, "Video", clips = listOf(first, second)),
            StudioTrack("overlay-track", StudioTrackKind.OVERLAY, "Overlay", clips = listOf(overlay))
        ))

        val segments = studioVisualCompositionSegments(project)

        assertEquals(listOf(0L, 1_000L, 2_000L, 3_000L, 4_000L, 6_000L),
            segments.flatMap { listOf(it.startMs, it.endMs) }.distinct().sorted())
        assertEquals(listOf("first"), segments[0].layers.map { it.clip.id })
        assertEquals(listOf("first", "overlay"), segments[1].layers.map { it.clip.id })
        assertEquals(listOf("overlay"), segments[2].layers.map { it.clip.id })
        assertTrue(segments[3].layers.isEmpty())
        assertEquals(listOf("second"), segments[4].layers.map { it.clip.id })
        assertTrue(segments.all { it.endMs > it.startMs })
    }

    @Test fun visualCompositionSegmentsAreEmptyWhenThereAreNoVisibleClips() {
        val invisible = clip().copy(opacity = 0f)
        val project = StudioProject("p", "Empty", tracks = listOf(
            StudioTrack("video", StudioTrackKind.VIDEO, "Video", clips = listOf(invisible))
        ))
        assertTrue(studioVisualCompositionSegments(project).isEmpty())
    }

    @Test fun visualTrackAlphaUsesTimelineOpacityAndClearsTrackGaps() {
        val base = clip().copy(id = "base", trackId = "base", sourceEndMs = 10_000L)
        val overlay = clip().copy(
            id = "overlay", trackId = "overlay", timelineStartMs = 2_000L,
            sourceStartMs = 2_000L, sourceEndMs = 5_000L, opacity = 0.4f
        )
        val project = StudioProject("p", "Compositor", tracks = listOf(
            StudioTrack("base", StudioTrackKind.VIDEO, "Base", clips = listOf(base)),
            StudioTrack("overlay", StudioTrackKind.OVERLAY, "Overlay", clips = listOf(overlay))
        ))

        assertEquals(1f, studioVisualTrackAlphaAt(project, "base", 0L), 0.001f)
        assertEquals(0f, studioVisualTrackAlphaAt(project, "overlay", 0L), 0.001f)
        assertEquals(0.4f, studioVisualTrackAlphaAt(project, "overlay", 2_500L), 0.001f)
        assertEquals(0f, studioVisualTrackAlphaAt(project, "overlay", 5_000L), 0.001f)
        assertEquals(0f, studioVisualTrackAlphaAt(project, "missing", 2_500L), 0.001f)
        assertEquals(0f, studioVisualTrackAlphaAt(project, "overlay", -1L), 0.001f)
    }

    @Test fun visualTrackAlphaSelectsTopmostOverlappingClipOnTrack() {
        val earlier = clip().copy(
            id = "earlier", trackId = "overlay", timelineStartMs = 0L,
            sourceEndMs = 8_000L, opacity = 0.25f
        )
        val later = clip().copy(
            id = "later", trackId = "overlay", timelineStartMs = 2_000L,
            sourceStartMs = 2_000L, sourceEndMs = 5_000L, opacity = 0.75f
        )
        val project = StudioProject("p", "Overlap", tracks = listOf(
            StudioTrack("base", StudioTrackKind.VIDEO, "Base",
                clips = listOf(clip().copy(sourceEndMs = 8_000L))),
            StudioTrack("overlay", StudioTrackKind.OVERLAY, "Overlay",
                clips = listOf(earlier, later))
        ))

        assertEquals(0.75f, studioVisualTrackAlphaAt(project, "overlay", 3_000L), 0.001f)
        assertEquals(0.25f, studioVisualTrackAlphaAt(project, "overlay", 6_000L), 0.001f)
    }

    @Test fun visualTrackAlphaHidesMutedVisualTrack() {
        val base = clip().copy(id = "base", trackId = "base", sourceEndMs = 8_000L)
        val overlay = clip().copy(
            id = "overlay", trackId = "overlay", sourceEndMs = 8_000L, opacity = 0.8f
        )
        val project = StudioProject("p", "Muted layer", tracks = listOf(
            StudioTrack("base", StudioTrackKind.VIDEO, "Base", clips = listOf(base)),
            StudioTrack("overlay", StudioTrackKind.OVERLAY, "Overlay",
                muted = true, clips = listOf(overlay))
        ))

        assertEquals(1f, studioVisualTrackAlphaAt(project, "base", 1_000L), 0.001f)
        assertEquals(0f, studioVisualTrackAlphaAt(project, "overlay", 1_000L), 0.001f)
    }

    @Test fun visualTrackSequenceMappingIsStableAndRejectsWrongOrder() {
        val project = StudioProject("p", "Track map", tracks = listOf(
            StudioTrack("base", StudioTrackKind.VIDEO, "Base", clips = listOf(clip())),
            StudioTrack("empty", StudioTrackKind.OVERLAY, "Empty"),
            StudioTrack("music", StudioTrackKind.AUDIO, "Music", clips = listOf(
                clip().copy(id = "music-clip", trackId = "music", mediaType = "audio/mp4")
            )),
            StudioTrack("overlay", StudioTrackKind.OVERLAY, "Overlay", clips = listOf(
                clip().copy(id = "overlay-clip", trackId = "overlay")
            ))
        ))

        val ids = studioVisualTrackIdsForComposition(project)
        assertEquals(listOf("base", "overlay"), ids)
        assertTrue(studioVisualTrackMappingIsValid(project, ids))
        assertTrue(!studioVisualTrackMappingIsValid(project, ids.reversed()))
        assertTrue(!studioVisualTrackMappingIsValid(project, listOf("base", "base")))
        assertTrue(!studioVisualTrackMappingIsValid(project, listOf("overlay")))
    }

    @Test fun timedOverlayAndCaptionTracksRequireRenderableNonOverlappingText() {
        val first = clip().copy(
            id = "text-1", trackId = "captions", timelineStartMs = 1_000L,
            sourceEndMs = 2_000L, overlayText = "Hello"
        )
        val second = clip().copy(
            id = "text-2", trackId = "captions", timelineStartMs = 3_000L,
            sourceEndMs = 4_000L, overlayText = "World"
        )
        val captions = StudioTrack("captions", StudioTrackKind.CAPTION, "Captions",
            clips = listOf(second, first))
        assertTrue(studioTimedVisualTrackCanBeComposed(captions, 10_000L))
        assertTrue(!studioTimedVisualTrackCanBeComposed(
            captions.copy(clips = listOf(first, second.copy(timelineStartMs = 2_000L))),
            10_000L
        ))
        assertTrue(!studioTimedVisualTrackCanBeComposed(
            captions.copy(clips = listOf(first.copy(overlayText = "  "))), 10_000L
        ))
        assertTrue(!studioTimedVisualTrackCanBeComposed(captions, 3_500L))
        assertTrue(!studioTimedVisualTrackCanBeComposed(captions, 0L))
    }

    @Test fun timedGraphicTracksAcceptOnlyImageClipsWithinExportRange() {
        val graphic = clip().copy(
            id = "graphic-1", trackId = "graphics", mediaType = "image/png",
            sourceUri = "content://media/image/1", timelineStartMs = 500L,
            sourceEndMs = 2_000L
        )
        val track = StudioTrack("graphics", StudioTrackKind.GRAPHIC, "Graphics",
            clips = listOf(graphic))
        assertTrue(studioTimedVisualTrackCanBeComposed(track, 5_000L))
        assertTrue(!studioTimedVisualTrackCanBeComposed(
            track.copy(clips = listOf(graphic.copy(mediaType = "video/mp4"))), 5_000L
        ))
        assertTrue(!studioTimedVisualTrackCanBeComposed(
            track.copy(clips = listOf(graphic.copy(opacity = Float.NaN))), 5_000L
        ))
        assertTrue(!studioTimedVisualTrackCanBeComposed(
            track.copy(clips = listOf(graphic.copy(timelineStartMs = 4_000L))), 5_000L
        ))
    }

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

    @Test fun rejectsClipWhoseTrackReferenceDoesNotMatchItsContainingTrack() {
        val misplaced = clip().copy(trackId = "music-1")
        val project = StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(misplaced)),
            StudioTrack("music-1", StudioTrackKind.AUDIO, "Music")
        ))
        assertTrue(project.validationErrors().any { it.contains("stored on video-1") })
    }

    @Test fun rejectsMediaTypeThatDoesNotMatchItsTrackKind() {
        val audioOnVideo = clip().copy(mediaType = "audio/mpeg")
        val project = StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(audioOnVideo))
        ))
        assertTrue(project.validationErrors().any { it.contains("not video media") })
    }

    @Test fun rejectsInvalidSpeedAndTiming() {
        val project = StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(clip(5f).copy(sourceEndMs = 0L)))
        ))
        assertTrue(project.validationErrors().isNotEmpty())
    }

    @Test fun rejectsTimelineEndOverflow() {
        val overflowing = clip().copy(
            timelineStartMs = Long.MAX_VALUE - 5_000L,
            sourceEndMs = 10_000L
        )
        val project = StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(overflowing))
        ))
        assertTrue(project.validationErrors().any { it.contains("timeline end exceeds") })
    }

    @Test fun videoExportRequiresExactCompleteUniqueTrackClips() {
        val first = clip()
        val second = first.copy(id = "clip-2", timelineStartMs = 10_000L, sourceStartMs = 10_000L, sourceEndMs = 20_000L)
        val track = StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(first, second))
        assertTrue(studioVideoExportClipsMatchTrack(track, listOf(first, second)))
        assertTrue(!studioVideoExportClipsMatchTrack(track, listOf(first)))
        assertTrue(!studioVideoExportClipsMatchTrack(track, listOf(first, first)))
        assertTrue(!studioVideoExportClipsMatchTrack(track, listOf(first, second.copy(volume = 0.5f))))
        assertTrue(!studioVideoExportClipsMatchTrack(
            track.copy(kind = StudioTrackKind.AUDIO), listOf(first, second)
        ))
    }

    @Test fun audioExportSelectionSkipsMutedAndNonAudioTracks() {
        val active = StudioTrack("music", StudioTrackKind.AUDIO, "Music", clips = listOf(
            StudioClip("a", "music", "content://audio/1", "audio/mp4", 0L, 0L, 2_000L)
        ))
        val muted = active.copy(id = "muted", muted = true, clips = active.clips.map { it.copy(id = "m", trackId = "muted") })
        val voice = active.copy(id = "voice", kind = StudioTrackKind.VOICEOVER, clips = active.clips.map { it.copy(id = "v", trackId = "voice") })
        val photo = active.copy(id = "photo", kind = StudioTrackKind.PHOTO, clips = active.clips.map { it.copy(id = "p", trackId = "photo") })
        val afterEnd = active.copy(id = "late", clips = active.clips.map { it.copy(id = "late-clip", trackId = "late", timelineStartMs = 5_000L) })
        assertEquals(listOf("music", "voice"), studioAudioTracksForExport(listOf(active, muted, voice, photo, afterEnd), 3_000L).map { it.id })
        assertTrue(studioAudioTracksForExport(listOf(muted), 3_000L).isEmpty())
        assertTrue(studioAudioTracksForExport(listOf(active), 0L).isEmpty())
    }

    @Test fun audioExportEligibilityIncludesOnlyTracksWithClipsBeforeExportEnd() {
        val activeAudio = StudioTrack("music", StudioTrackKind.AUDIO, "Music", clips = listOf(
            StudioClip("a", "music", "content://audio/1", "audio/mp4", 9_000L, 0L, 2_000L)
        ))
        val activeVoiceover = activeAudio.copy(
            id = "voice", kind = StudioTrackKind.VOICEOVER,
            clips = listOf(activeAudio.clips.single().copy(id = "v", trackId = "voice"))
        )
        val startsAtEnd = activeAudio.copy(
            clips = listOf(activeAudio.clips.single().copy(timelineStartMs = 10_000L))
        )
        val startsAfterEnd = activeAudio.copy(
            clips = listOf(activeAudio.clips.single().copy(timelineStartMs = 12_000L))
        )
        val video = activeAudio.copy(kind = StudioTrackKind.VIDEO)
        assertTrue(studioAudioTrackHasExportableClips(activeAudio, 10_000L))
        assertTrue(studioAudioTrackHasExportableClips(activeVoiceover, 10_000L))
        assertTrue(!studioAudioTrackHasExportableClips(startsAtEnd, 10_000L))
        assertTrue(!studioAudioTrackHasExportableClips(startsAfterEnd, 10_000L))
        assertTrue(!studioAudioTrackHasExportableClips(video, 10_000L))
        assertTrue(!studioAudioTrackHasExportableClips(activeAudio, 0L))
    }

    @Test fun audioExportRangeClipsTheTailToVideoDuration() {
        val audio = StudioClip(
            id = "audio", trackId = "music", sourceUri = "content://media/audio/1",
            mediaType = "audio/mp4", timelineStartMs = 8_000L, sourceStartMs = 2_000L,
            sourceEndMs = 12_000L
        )
        val range = studioAudioExportRange(audio, 10_000L) ?: error("Expected clipped audio range")
        assertEquals(2_000L, range.sourceStartMs)
        assertEquals(4_000L, range.sourceEndMs)
        assertEquals(2_000L, range.timelineDurationMs)
    }

    @Test fun audioExportRangeDoesNotOverflowNearMaximumSourceTimestamp() {
        val audio = StudioClip(
            id = "audio", trackId = "music", sourceUri = "content://media/audio/edge",
            mediaType = "audio/mp4", timelineStartMs = 0L,
            sourceStartMs = Long.MAX_VALUE - 1_000L, sourceEndMs = Long.MAX_VALUE
        )
        val range = studioAudioExportRange(audio, 5_000L) ?: error("Expected a valid bounded range")
        assertEquals(Long.MAX_VALUE - 1_000L, range.sourceStartMs)
        assertEquals(Long.MAX_VALUE, range.sourceEndMs)
        assertEquals(1_000L, range.timelineDurationMs)
    }

    @Test fun audioExportRangeRejectsClipsOutsideDurationAndUnsupportedSpeed() {
        val audio = StudioClip(
            id = "audio", trackId = "music", sourceUri = "content://media/audio/1",
            mediaType = "audio/mp4", timelineStartMs = 10_000L, sourceStartMs = 0L,
            sourceEndMs = 5_000L
        )
        assertNull(studioAudioExportRange(audio, 10_000L))
        assertNull(studioAudioExportRange(audio.copy(timelineStartMs = 0L, playbackSpeed = 2f), 10_000L))
    }

    @Test fun overlayTextWrappingBreaksLongTokensWithoutSplittingSurrogatePairs() {
        val lines = studioWrapTextLines("Klyro extraordinarilylongword 🎬 edit", 6f) { it.length.toFloat() }
        assertEquals(listOf("Klyro", "extrao", "rdinar", "ilylon", "gword", "🎬", "edit"), lines)
    }

    @Test fun overlayTextWrappingHandlesWhitespaceAndEmptyText() {
        assertTrue(studioWrapTextLines("  ", 10f) { it.length.toFloat() }.isEmpty())
        assertEquals(listOf("one", "two", "thr", "ee"),
            studioWrapTextLines("one    two\nthree", 3f) { it.length.toFloat() })
        assertIllegalArgument { studioWrapTextLines("text", 0f) { it.length.toFloat() } }
    }

    @Test fun pcmSilencePayloadIsAlignedToCompleteStereoSampleFrames() {
        listOf(1L, 17L, 1_001L, 60_000L).forEach { duration ->
            val bytes = studioPcmSilenceDataBytes(duration)
            assertTrue(bytes > 0L)
            assertEquals(0L, bytes % 4L)
        }
    }

    @Test fun pcmSilencePayloadRejectsInvalidOrUnrepresentableDurations() {
        assertIllegalArgument { studioPcmSilenceDataBytes(0L) }
        assertIllegalArgument { studioPcmSilenceDataBytes(-1L) }
        assertIllegalArgument { studioPcmSilenceDataBytes(Long.MAX_VALUE) }
    }

    private inline fun assertIllegalArgument(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test fun mergeAdjacentClipsRefusesDifferentOverlayAppearance() {
        val first = clip().copy(
            sourceEndMs = 5_000L, overlayText = "Opening title",
            overlayColorArgb = 0xFFFF0000.toInt(), overlayPositionY = -0.5f
        )
        val second = first.copy(
            id = "clip-2", timelineStartMs = 5_000L,
            sourceStartMs = 5_000L, sourceEndMs = 10_000L,
            overlayText = "Closing title"
        )
        val project = StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(first, second))
        ))
        assertNull(mergeAdjacentStudioClips(project, first.id, second.id))
        assertNotNull(mergeAdjacentStudioClips(
            project.copy(tracks = listOf(project.tracks.first().copy(clips = listOf(first, second.copy(overlayText = first.overlayText))))),
            first.id, second.id
        ))
    }

    @Test fun mergeAdjacentClipsRefusesDifferentOverlayColorPositionAndScale() {
        val first = clip().copy(sourceEndMs = 5_000L, overlayText = "Title")
        val baseSecond = first.copy(
            id = "clip-2", timelineStartMs = 5_000L,
            sourceStartMs = 5_000L, sourceEndMs = 10_000L
        )
        val variants = listOf(
            baseSecond.copy(overlayColorArgb = 0xFF00FF00.toInt()),
            baseSecond.copy(overlayPositionX = 0.5f),
            baseSecond.copy(overlayPositionY = -0.5f),
            baseSecond.copy(overlayScale = 1.5f)
        )
        variants.forEach { second ->
            val project = StudioProject("p", "Edit", tracks = listOf(
                StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(first, second))
            ))
            assertNull(mergeAdjacentStudioClips(project, first.id, second.id))
        }
    }

    @Test fun timelineDurationRetainsMillisecondPrecisionForLongClips() {
        val longClip = clip().copy(sourceEndMs = 30_000_001L)
        assertEquals(30_000_001L, longClip.timelineDurationMs)
        assertEquals(60_000_002L, longClip.copy(playbackSpeed = 0.5f).timelineDurationMs)
    }

    @Test fun timelineEndNeverWrapsToANegativeValue() {
        val overflowing = clip().copy(
            timelineStartMs = Long.MAX_VALUE - 100L,
            sourceEndMs = 10_000L
        )
        assertEquals(Long.MAX_VALUE, overflowing.timelineEndMs)
        assertEquals(Long.MAX_VALUE, StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(overflowing))
        )).durationMs())
    }

    @Test fun rearrangeRejectsInvalidClipSpeedAndSourceRange() {
        val invalidSpeed = clip().copy(playbackSpeed = Float.NaN)
        val invalidSource = clip().copy(id = "bad-source", sourceEndMs = 0L)
        listOf(invalidSpeed, invalidSource).forEach { invalid ->
            val project = StudioProject("p", "Edit", tracks = listOf(
                StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(invalid))
            ))
            assertNull(rearrangeStudioClip(project, invalid.id, 0))
        }
    }

    @Test fun rippleDeleteRejectsInvalidFollowingClipInsteadOfReturningCorruptProject() {
        val target = clip().copy(id = "target", sourceEndMs = 1_000L)
        val invalidLater = clip().copy(
            id = "later", timelineStartMs = 1_000L, sourceEndMs = 0L
        )
        val project = StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(target, invalidLater))
        ))
        assertNull(rippleDeleteStudioClip(project, target.id))
    }

    @Test fun clipEditsRefuseAnAlreadyOverflowingTimelineRange() {
        val invalid = clip().copy(
            timelineStartMs = Long.MAX_VALUE - 100L,
            sourceEndMs = 10_000L
        )
        assertNull(splitStudioClip(invalid, Long.MAX_VALUE - 50L))
        assertNull(trimStudioClip(invalid, 0L, 5_000L))
        val project = StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(invalid))
        ))
        assertNull(duplicateStudioClip(project, invalid.id))
        assertNull(rippleDeleteStudioClip(project, invalid.id))
    }

    @Test fun safeTimelineEndRejectsInvalidRangesAndOverflow() {
        assertEquals(5_000L, studioSafeTimelineEndMs(2_000L, 3_000L))
        assertNull(studioSafeTimelineEndMs(-1L, 1L))
        assertNull(studioSafeTimelineEndMs(1L, 0L))
        assertNull(studioSafeTimelineEndMs(Long.MAX_VALUE - 2L, 3L))
        assertEquals(Long.MAX_VALUE, studioSafeTimelineEndMs(Long.MAX_VALUE - 1L, 1L))
    }

    @Test fun trimRejectsInvalidOriginalSourceRangeAndPlaybackSpeed() {
        assertNull(trimStudioClip(clip().copy(sourceStartMs = -1L), 0L, 5_000L))
        assertNull(trimStudioClip(clip().copy(sourceEndMs = 0L), 0L, 5_000L))
        assertNull(trimStudioClip(clip().copy(playbackSpeed = Float.POSITIVE_INFINITY), 0L, 5_000L))
        assertEquals(5_000L, trimStudioClip(clip(), 0L, 5_000L)?.sourceEndMs)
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

    @Test fun trimsWithinOriginalSourceRange() {
        val trimmed = trimStudioClip(clip(), 1_000L, 8_000L)
        assertNotNull(trimmed)
        assertEquals(1_000L, trimmed!!.sourceStartMs)
        assertEquals(8_000L, trimmed.sourceEndMs)
        assertNull(trimStudioClip(clip(), 0L, 11_000L))
    }

    @Test fun movesClipWithoutChangingSourceSelection() {
        val moved = moveStudioClip(clip(), 5_000L)
        assertNotNull(moved)
        assertEquals(5_000L, moved!!.timelineStartMs)
        assertEquals(0L, moved.sourceStartMs)
        assertNull(moveStudioClip(clip(), -1L))
    }

    @Test fun moveRefusesTimelineEndOverflowAndInvalidSpeed() {
        val nearLimit = clip().copy(sourceEndMs = 1_000L)
        assertNull(moveStudioClip(nearLimit, Long.MAX_VALUE - 999L))
        assertNull(moveStudioClip(nearLimit.copy(playbackSpeed = Float.NaN), 1_000L))
        assertEquals(1_000L, moveStudioClip(nearLimit, 1_000L)?.timelineStartMs)
    }

    @Test fun splitMapsLargeTimelineOffsetsWithoutFloatPrecisionLoss() {
        val large = StudioClip(
            id = "large", trackId = "video-1", sourceUri = "content://media/video/large",
            mediaType = "video/mp4", timelineStartMs = 0L, sourceStartMs = 0L,
            sourceEndMs = 30_000_000L, playbackSpeed = 1f
        )
        val split = splitStudioClip(large, 20_000_000L) ?: error("Expected safe large split")
        assertEquals(20_000_000L, split.first.sourceEndMs)
        assertEquals(20_000_000L, split.second.sourceStartMs)
    }

    @Test fun splitRejectsInvalidSourceRangesAndTinySourceRemainders() {
        val base = clip()
        assertNull(splitStudioClip(base.copy(sourceStartMs = -1L), 2_000L))
        assertNull(splitStudioClip(base.copy(sourceEndMs = 100L), 2_000L))
        assertNull(splitStudioClip(base.copy(sourceEndMs = 2_049L), 2_000L))
    }

    @Test fun duplicateClipInsertsAfterOriginalAndShiftsLaterClips() {
        val first = clip().copy(id = "first", sourceEndMs = 2_000L)
        val later = clip().copy(id = "later", timelineStartMs = 2_000L, sourceEndMs = 2_000L)
        val project = StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(first, later))
        ))
        val duplicated = duplicateStudioClip(project, "first") ?: error("Expected duplicate")
        val clips = duplicated.tracks.single().clips
        assertEquals(3, clips.size)
        assertEquals(0L, clips.first { it.id == "first" }.timelineStartMs)
        assertEquals(2_000L, clips.first { it.id != "first" && it.id != "later" }.timelineStartMs)
        assertEquals(4_000L, clips.first { it.id == "later" }.timelineStartMs)
        assertEquals(2_000L, project.tracks.single().clips.first { it.id == "later" }.timelineStartMs)
    }

    @Test fun duplicateClipRefusesLockedTrackAndUnknownClip() {
        val locked = StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", locked = true, clips = listOf(clip()))
        ))
        assertNull(duplicateStudioClip(locked, "clip-1"))
        assertNull(duplicateStudioClip(locked, "missing"))
    }

    @Test fun rearrangesClipsAndPreservesTheirDurations() {
        val first = clip().copy(id = "first", sourceEndMs = 2_000L)
        val second = clip().copy(id = "second", sourceUri = "content://media/video/2",
            timelineStartMs = 2_000L, sourceEndMs = 3_000L)
        val third = clip().copy(id = "third", sourceUri = "content://media/video/3",
            timelineStartMs = 5_000L, sourceEndMs = 4_000L)
        val project = StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(first, second, third))
        ))
        val reordered = rearrangeStudioClip(project, "third", 0) ?: error("Expected reorder")
        val clips = reordered.tracks.single().clips.associateBy { it.id }
        assertEquals(0L, clips.getValue("third").timelineStartMs)
        assertEquals(4_000L, clips.getValue("first").timelineStartMs)
        assertEquals(6_000L, clips.getValue("second").timelineStartMs)
        assertEquals(0L, project.tracks.single().clips.first { it.id == "first" }.timelineStartMs)
    }

    @Test fun refusesRearrangeOnLockedTrack() {
        val project = StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", locked = true, clips = listOf(clip()))
        ))
        assertNull(rearrangeStudioClip(project, "clip-1", 0))
    }

    @Test fun mergesAdjacentPiecesOfSameSourceWithoutChangingOriginalProject() {
        val first = clip().copy(id = "first", sourceEndMs = 5_000L)
        val second = clip().copy(id = "second", timelineStartMs = 5_000L,
            sourceStartMs = 5_000L, sourceEndMs = 10_000L)
        val project = StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(first, second))
        ))
        val merged = mergeAdjacentStudioClips(project, "first", "second") ?: error("Expected merge")
        val result = merged.tracks.single().clips.single()
        assertEquals("first", result.id)
        assertEquals(10_000L, result.sourceEndMs)
        assertEquals(10_000L, result.timelineEndMs)
        assertEquals(2, project.tracks.single().clips.size)
    }

    @Test fun mergeRefusesOverflowingOrInvalidClipRanges() {
        val first = clip().copy(
            id = "first", timelineStartMs = Long.MAX_VALUE - 5_000L,
            sourceEndMs = 5_000L
        )
        val second = first.copy(
            id = "second", timelineStartMs = Long.MAX_VALUE,
            sourceStartMs = 5_000L, sourceEndMs = 10_000L
        )
        val project = StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(first, second))
        ))
        assertNull(mergeAdjacentStudioClips(project, first.id, second.id))
    }

    @Test fun refusesMergeWhenSourceOrTimelineIsNotAdjacent() {
        val first = clip().copy(id = "first", sourceEndMs = 5_000L)
        val second = clip().copy(id = "second", sourceUri = "content://media/video/2",
            timelineStartMs = 5_000L, sourceStartMs = 5_000L)
        val project = StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(first, second))
        ))
        assertNull(mergeAdjacentStudioClips(project, "first", "second"))
    }

    @Test fun customTextOverlayPositionsAreExportableAndMapToPreviewMatchedNdc() {
        val clips = listOf(
            clip().copy(overlayText = "Top", overlayPositionX = 0f, overlayPositionY = -0.72f),
            clip().copy(id = "right", overlayText = "Right", overlayPositionX = 1f, overlayPositionY = 0f),
            clip().copy(id = "bottom", overlayText = "Bottom", overlayPositionX = 0f, overlayPositionY = 0.72f)
        )
        assertTrue(studioVideoOverlaysHaveExportablePosition(clips))
        assertEquals(0f, studioOverlayPositionToNdc(0f), 0f)
        assertEquals(-0.648f, studioOverlayPositionToNdc(0.72f), 0.0001f)
        assertEquals(0.648f, studioOverlayPositionToNdc(-0.72f), 0.0001f)
        assertEquals(-0.9f, studioOverlayPositionToNdc(1f), 0.0001f)
        assertTrue(!studioVideoOverlaysHaveExportablePosition(
            listOf(clip().copy(overlayText = "Invalid", overlayPositionX = Float.NaN))
        ))
    }

    @Test fun validatesCaptionAndStickerOverlayProperties() {
        val valid = clip().copy(
            overlayText = "Klyro creator",
            overlayPositionX = 0.5f,
            overlayPositionY = -0.5f,
            overlayScale = 1.5f
        )
        val validProject = StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(valid))
        ))
        assertTrue(validProject.validationErrors().isEmpty())

        val invalid = valid.copy(overlayPositionX = Float.NaN, overlayScale = 4f)
        val invalidProject = validProject.copy(tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(invalid))
        ))
        val errors = invalidProject.validationErrors().joinToString(" ")
        assertTrue(errors.contains("overlay position"))
        assertTrue(errors.contains("overlay scale"))
    }

    @Test fun projectValidationRejectsNonNormalizedClipRotation() {
        val invalid = clip().copy(rotationDegrees = Float.MAX_VALUE)
        val project = StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(invalid))
        ))
        assertTrue(project.validationErrors().any { it.contains("rotation must be normalized") })
        assertTrue(project.copy(tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video",
                clips = listOf(invalid.copy(rotationDegrees = 360f)))
        )).validationErrors().isEmpty())
    }

    @Test fun rotatesClipAndNormalizesAngle() {
        val rotated = rotateStudioClip(clip().copy(rotationDegrees = 270f), 90f)
        assertNotNull(rotated)
        assertEquals(0f, rotated!!.rotationDegrees)
        assertEquals(270f, rotateStudioClip(clip(), -90f)!!.rotationDegrees)
        val hugeRotation = rotateStudioClip(clip().copy(rotationDegrees = Float.MAX_VALUE), Float.MAX_VALUE)!!
        val expectedHugeRotation = (((Float.MAX_VALUE.toDouble() * 2.0) % 360.0 + 360.0) % 360.0).toFloat()
        assertEquals(expectedHugeRotation, hugeRotation.rotationDegrees)
        assertNull(rotateStudioClip(clip().copy(rotationDegrees = Float.NaN), 90f))
        assertNull(rotateStudioClip(clip(), Float.POSITIVE_INFINITY))
    }

    @Test fun partialOpacityIsValidAndResolvedForVideoComposition() {
        val base = clip().copy(id = "base", trackId = "base", sourceEndMs = 5_000L)
        val translucent = clip().copy(
            id = "translucent", trackId = "overlay", timelineStartMs = 1_000L,
            sourceStartMs = 1_000L, sourceEndMs = 3_000L, opacity = 0.5f
        )
        val project = StudioProject("p", "Opacity export", tracks = listOf(
            StudioTrack("base", StudioTrackKind.VIDEO, "Base", clips = listOf(base)),
            StudioTrack("overlay", StudioTrackKind.OVERLAY, "Overlay", clips = listOf(translucent))
        ))

        assertTrue(project.validationErrors().isEmpty())
        assertEquals(1f, studioVisualTrackAlphaAt(project, "base", 1_500L), 0.001f)
        assertEquals(0.5f, studioVisualTrackAlphaAt(project, "overlay", 1_500L), 0.001f)
        assertEquals(0f, studioVisualTrackAlphaAt(project, "overlay", 3_000L), 0.001f)
    }

    @Test fun rippleDeleteClosesGapOnlyOnTheSameTrack() {
        val first = clip().copy(id = "first", sourceEndMs = 2_000L)
        val removed = clip().copy(id = "removed", timelineStartMs = 2_000L, sourceStartMs = 2_000L, sourceEndMs = 3_000L)
        val later = clip().copy(id = "later", timelineStartMs = 3_000L, sourceEndMs = 2_000L)
        val musicClip = clip().copy(id = "music", trackId = "music-1", timelineStartMs = 3_000L)
        val project = StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", clips = listOf(first, removed, later)),
            StudioTrack("music-1", StudioTrackKind.AUDIO, "Music", clips = listOf(musicClip))
        ))
        val updated = rippleDeleteStudioClip(project, "removed") ?: error("Expected project update")
        val video = updated.tracks.first { it.id == "video-1" }.clips
        val music = updated.tracks.first { it.id == "music-1" }.clips
        assertEquals(2, video.size)
        assertEquals(2_000L, video.first { it.id == "later" }.timelineStartMs)
        assertEquals(3_000L, music.single().timelineStartMs)
    }

    @Test fun rippleDeleteRefusesLockedTracksAndUnknownClips() {
        val locked = StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video-1", StudioTrackKind.VIDEO, "Video", locked = true, clips = listOf(clip()))
        ))
        assertNull(rippleDeleteStudioClip(locked, "clip-1"))
        assertNull(rippleDeleteStudioClip(locked, "missing"))
    }

    @Test fun editHistorySupportsUndoRedoAndClearsRedoAfterNewEdit() {
        val original = StudioProject("p", "Original")
        val edited = original.copy(title = "Edited")
        val second = edited.copy(title = "Second")
        val firstEdit = recordStudioEdit(StudioEditHistory(original), edited)
        assertEquals("Edited", firstEdit.present.title)
        val undone = undoStudioEdit(firstEdit) ?: error("Undo should be available")
        assertEquals("Original", undone.present.title)
        val redone = redoStudioEdit(undone) ?: error("Redo should be available")
        assertEquals("Edited", redone.present.title)
        val branched = recordStudioEdit(redone, second)
        assertEquals("Second", branched.present.title)
        assertTrue(branched.future.isEmpty())
        assertEquals("Edited", undoStudioEdit(branched)?.present?.title)
    }

    @Test fun editHistoryIsBoundedToFiftyUndoSteps() {
        var history = StudioEditHistory(StudioProject("p", "0"))
        repeat(60) { index ->
            history = recordStudioEdit(history, history.present.copy(title = (index + 1).toString()))
        }
        assertEquals(50, history.past.size)
    }

    @Test fun trackLockAndMuteControlsUpdateOnlyTheSelectedTrack() {
        val video = StudioTrack("video", StudioTrackKind.VIDEO, "Video")
        val music = StudioTrack("music", StudioTrackKind.AUDIO, "Music")
        val project = StudioProject("p", "Edit", tracks = listOf(video, music))

        val locked = setStudioTrackLocked(project, "video", true)!!
        assertTrue(locked.tracks.first { it.id == "video" }.locked)
        assertTrue(!locked.tracks.first { it.id == "music" }.locked)
        assertTrue(!project.tracks.first { it.id == "video" }.locked)

        val muted = setStudioTrackMuted(locked, "music", true)!!
        assertTrue(muted.tracks.first { it.id == "music" }.muted)
        assertTrue(!muted.tracks.first { it.id == "video" }.muted)
        assertTrue(!project.tracks.first { it.id == "music" }.muted)
    }

    @Test fun trackControlsRejectUnknownOrBlankTrackIds() {
        val project = StudioProject("p", "Edit", tracks = listOf(
            StudioTrack("video", StudioTrackKind.VIDEO, "Video")
        ))
        assertNull(setStudioTrackLocked(project, "missing", true))
        assertNull(setStudioTrackLocked(project, "", true))
        assertNull(setStudioTrackMuted(project, "missing", true))
        assertNull(setStudioTrackMuted(project, "", true))
    }

    @Test fun photoTrackCompositionAllowsOrderedImagesAndTimelineGaps() {
        val first = StudioClip(
            "photo-1", "photos", "content://media/photo/1", "image/jpeg",
            1_000L, 0L, 3_000L
        )
        val second = first.copy(
            id = "photo-2", sourceUri = "content://media/photo/2",
            timelineStartMs = 5_000L
        )
        val track = StudioTrack("photos", StudioTrackKind.PHOTO, "Photos", clips = listOf(second, first))
        assertTrue(studioPhotoTrackCanBeComposed(track, 10_000L))
    }

    @Test fun photoTrackCompositionRejectsOverlapsWrongMediaAndOutOfRangeClips() {
        val first = StudioClip(
            "photo-1", "photos", "content://media/photo/1", "image/jpeg",
            1_000L, 0L, 3_000L
        )
        val overlapping = first.copy(id = "photo-2", timelineStartMs = 3_000L)
        val track = StudioTrack("photos", StudioTrackKind.PHOTO, "Photos", clips = listOf(first, overlapping))
        assertTrue(!studioPhotoTrackCanBeComposed(track, 10_000L))
        assertTrue(!studioPhotoTrackCanBeComposed(
            track.copy(clips = listOf(first.copy(mediaType = "video/mp4"))), 10_000L
        ))
        assertTrue(!studioPhotoTrackCanBeComposed(
            track.copy(clips = listOf(first.copy(timelineStartMs = 9_000L))), 10_000L
        ))
        assertTrue(!studioPhotoTrackCanBeComposed(
            track.copy(kind = StudioTrackKind.OVERLAY), 10_000L
        ))
    }

    @Test fun exportableOpacityAcceptsValidPartialAndTransparentAlpha() {
        assertTrue(studioClipsHaveExportableOpacity(listOf(
            clip().copy(opacity = 1f),
            clip().copy(id = "half", opacity = 0.5f),
            clip().copy(id = "transparent", opacity = 0f)
        )))
    }

    @Test fun exportableOpacityRejectsNonFiniteAndOutOfRangeAlpha() {
        listOf(Float.NaN, Float.POSITIVE_INFINITY, -0.01f, 1.01f).forEach { opacity ->
            assertTrue(!studioClipsHaveExportableOpacity(listOf(clip().copy(opacity = opacity))))
        }
        assertTrue(studioClipsHaveExportableOpacity(emptyList()))
    }

}

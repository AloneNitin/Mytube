package com.alonenitin.mytube.editor

import java.util.UUID

/** Platform-neutral Creator Studio project model. Media remains referenced by URI. */
enum class StudioTrackKind { VIDEO, PHOTO, OVERLAY, AUDIO, VOICEOVER, CAPTION, GRAPHIC }

enum class StudioTransitionType { NONE, FADE_IN, FADE_OUT, FADE_IN_OUT }

data class StudioClip(
    val id: String, val trackId: String, val sourceUri: String, val mediaType: String,
    val timelineStartMs: Long, val sourceStartMs: Long, val sourceEndMs: Long,
    val playbackSpeed: Float = 1f, val volume: Float = 1f, val muted: Boolean = false,
    val opacity: Float = 1f, val rotationDegrees: Float = 0f,
    val overlayText: String = "", val overlayColorArgb: Int = -1,
    val overlayPositionX: Float = 0f, val overlayPositionY: Float = 0.72f,
    val overlayScale: Float = 1f,
    val transitionType: StudioTransitionType = StudioTransitionType.NONE,
    val transitionDurationMs: Long = 0L
) {
    val sourceDurationMs: Long get() = sourceEndMs - sourceStartMs
    val timelineDurationMs: Long get() =
        (sourceDurationMs.toDouble() / playbackSpeed.toDouble()).toLong().coerceAtLeast(1L)
    /** Saturates invalid/overflowing ends so callers never observe a wrapped negative timestamp. */
    val timelineEndMs: Long get() =
        studioSafeTimelineEndMs(timelineStartMs, timelineDurationMs) ?: Long.MAX_VALUE
}

data class StudioTrack(
    val id: String, val kind: StudioTrackKind, val name: String,
    val muted: Boolean = false, val locked: Boolean = false, val clips: List<StudioClip> = emptyList()
)

/** A visual clip paired with its stable project track order for compositing. */
data class StudioVisualLayer(
    val trackId: String,
    val trackKind: StudioTrackKind,
    val layerOrder: Int,
    val clip: StudioClip
)

/**
 * Returns visual clips in deterministic back-to-front track order, then timeline order.
 * This is a pure timeline description; it does not imply that the current MP4 exporter
 * can composite these layers yet.
 */
fun studioVisualLayersForComposition(project: StudioProject): List<StudioVisualLayer> =
    project.tracks.mapIndexedNotNull { index, track ->
        if (track.kind !in setOf(
                StudioTrackKind.VIDEO, StudioTrackKind.PHOTO,
                StudioTrackKind.OVERLAY, StudioTrackKind.GRAPHIC, StudioTrackKind.CAPTION
            )) return@mapIndexedNotNull null
        track.clips.sortedWith(compareBy<StudioClip> { it.timelineStartMs }.thenBy { it.id })
            .map { clip -> StudioVisualLayer(track.id, track.kind, index, clip) }
    }.flatten()

/**
 * Returns populated visual track IDs in deterministic back-to-front project order.
 * Audio and empty tracks are omitted; the first populated video track is the base layer.
 */
fun studioVisualTrackIdsForComposition(project: StudioProject): List<String> =
    project.tracks
        .filter { track ->
            track.clips.isNotEmpty() && track.kind in setOf(
                StudioTrackKind.VIDEO,
                StudioTrackKind.PHOTO,
                StudioTrackKind.OVERLAY,
                StudioTrackKind.GRAPHIC,
                StudioTrackKind.CAPTION
            )
        }
        .map { it.id }

/** True when a photo track can be represented as one non-overlapping image sequence. */
fun studioPhotoTrackCanBeComposed(track: StudioTrack, exportDurationMs: Long): Boolean {
    if (track.kind != StudioTrackKind.PHOTO || track.clips.isEmpty() || exportDurationMs <= 0L) return false
    val ordered = track.clips.sortedBy { it.timelineStartMs }
    var previousEnd = 0L
    for (clip in ordered) {
        if (clip.trackId != track.id || !clip.mediaType.lowercase().startsWith("image/")) return false
        if (clip.timelineStartMs < 0L || clip.timelineStartMs < previousEnd) return false
        val end = studioSafeTimelineEndMs(clip.timelineStartMs, clip.timelineDurationMs) ?: return false
        if (end > exportDurationMs) return false
        previousEnd = end
    }
    return true
}

/** True when a timed text/graphic layer can be rendered as one synchronized visual sequence. */
fun studioTimedVisualTrackCanBeComposed(track: StudioTrack, exportDurationMs: Long): Boolean {
    if (track.kind !in setOf(StudioTrackKind.OVERLAY, StudioTrackKind.CAPTION, StudioTrackKind.GRAPHIC) ||
        track.clips.isEmpty() || exportDurationMs <= 0L) return false
    val ordered = track.clips.sortedWith(compareBy<StudioClip> { it.timelineStartMs }.thenBy { it.id })
    var previousEnd = 0L
    for (clip in ordered) {
        if (clip.trackId != track.id || clip.timelineStartMs < 0L ||
            clip.timelineStartMs < previousEnd || !clip.opacity.isFinite() ||
            clip.opacity !in 0f..1f || clip.opacity == 0f) return false
        if (track.kind == StudioTrackKind.GRAPHIC) {
            if (!clip.mediaType.lowercase().startsWith("image/")) return false
        } else if (clip.overlayText.isBlank() || clip.overlayText.length > 2_000) {
            return false
        }
        val end = studioSafeTimelineEndMs(clip.timelineStartMs, clip.timelineDurationMs) ?: return false
        if (end > exportDurationMs) return false
        previousEnd = end
    }
    return true
}

/** Validates a compositor mapping against the project's exact populated visual-track order. */
fun studioVisualTrackMappingIsValid(project: StudioProject, trackIds: List<String>): Boolean =
    trackIds.isNotEmpty() &&
        trackIds.distinct().size == trackIds.size &&
        trackIds == studioVisualTrackIdsForComposition(project) &&
        project.tracks.firstOrNull { it.id == trackIds.first() }?.kind == StudioTrackKind.VIDEO

data class StudioProject(
    val id: String, val title: String, val aspectRatio: String = "9:16",
    val frameRate: Int = 30, val tracks: List<StudioTrack> = emptyList(),
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    fun validationErrors(): List<String> {
        val errors = mutableListOf<String>()
        if (id.isBlank()) errors += "Project ID is required."
        if (title.isBlank()) errors += "Project title is required."
        if (aspectRatio !in setOf("9:16", "16:9", "1:1", "4:5", "3:4")) errors += "Unsupported aspect ratio."
        if (frameRate !in setOf(24, 25, 30, 50, 60, 120)) errors += "Unsupported frame rate."
        if (tracks.any { it.id.isBlank() } || tracks.map { it.id }.distinct().size != tracks.size) errors += "Track IDs must be present and unique."
        val clips = tracks.flatMap { it.clips }
        if (clips.any { it.id.isBlank() } || clips.map { it.id }.distinct().size != clips.size) errors += "Clip IDs must be present and unique."
        val trackIds = tracks.map { it.id }.toSet()
        clips.forEach { clip ->
            if (clip.trackId !in trackIds) errors += "Clip ${clip.id} references a missing track."
            val containingTrack = tracks.firstOrNull { track -> track.clips.any { it.id == clip.id } }
            if (containingTrack != null && clip.trackId != containingTrack.id) {
                errors += "Clip ${clip.id} is stored on ${containingTrack.id} but references ${clip.trackId}."
            }
            val owningKind = tracks.firstOrNull { track -> track.clips.any { it.id == clip.id } }?.kind
            val mediaType = clip.mediaType.lowercase()
            if (owningKind == StudioTrackKind.VIDEO && !mediaType.startsWith("video/")) {
                errors += "Clip ${clip.id} is not video media for its video track."
            }
            if ((owningKind == StudioTrackKind.AUDIO || owningKind == StudioTrackKind.VOICEOVER) &&
                !mediaType.startsWith("audio/")) {
                errors += "Clip ${clip.id} is not audio media for its audio track."
            }
            if (owningKind == StudioTrackKind.PHOTO && !mediaType.startsWith("image/")) {
                errors += "Clip ${clip.id} is not image media for its photo track."
            }
            if (clip.sourceUri.isBlank()) errors += "Clip ${clip.id} has no media URI."
            if (clip.timelineStartMs < 0L || clip.sourceStartMs < 0L || clip.sourceEndMs <= clip.sourceStartMs) {
                errors += "Clip ${clip.id} has invalid timing."
            } else {
                val timelineDuration = clip.timelineDurationMs
                if (timelineDuration <= 0L || clip.timelineStartMs > Long.MAX_VALUE - timelineDuration) {
                    errors += "Clip ${clip.id} timeline end exceeds the supported time range."
                }
            }
            if (!clip.playbackSpeed.isFinite() || clip.playbackSpeed !in 0.25f..4f) errors += "Clip ${clip.id} has an unsupported playback speed."
            if (!clip.volume.isFinite() || clip.volume !in 0f..2f) errors += "Clip ${clip.id} has invalid volume."
            if (!clip.opacity.isFinite() || clip.opacity !in 0f..1f) errors += "Clip ${clip.id} has invalid opacity."
            if (!clip.rotationDegrees.isFinite() || clip.rotationDegrees !in 0f..360f) {
                errors += "Clip ${clip.id} rotation must be normalized between 0 and 360 degrees."
            }
            if (clip.overlayText.length > 2_000) errors += "Clip ${clip.id} overlay text is too long."
            if (!clip.overlayPositionX.isFinite() || clip.overlayPositionX !in -1f..1f ||
                !clip.overlayPositionY.isFinite() || clip.overlayPositionY !in -1f..1f) {
                errors += "Clip ${clip.id} has invalid overlay position."
            }
            if (!clip.overlayScale.isFinite() || clip.overlayScale !in 0.25f..3f) {
                errors += "Clip ${clip.id} has invalid overlay scale."
            }
            val transitionNeedsDuration = clip.transitionType != StudioTransitionType.NONE
            if ((!transitionNeedsDuration && clip.transitionDurationMs != 0L) ||
                (transitionNeedsDuration && (clip.transitionDurationMs !in 100L..2_000L ||
                    clip.transitionDurationMs > clip.timelineDurationMs ||
                    (clip.transitionType == StudioTransitionType.FADE_IN_OUT &&
                        clip.transitionDurationMs > clip.timelineDurationMs / 2L)))) {
                errors += "Clip ${clip.id} has an invalid transition duration."
            }
        }
        return errors.distinct()
    }
    fun requireValid(): StudioProject {
        val errors = validationErrors()
        require(errors.isEmpty()) { errors.joinToString(" ") }
        return this
    }
    fun durationMs(): Long = tracks.flatMap { it.clips }.maxOfOrNull { it.timelineEndMs } ?: 0L
}

/** Update track lock state without mutating the original project; unknown tracks are rejected. */
fun setStudioTrackLocked(project: StudioProject, trackId: String, locked: Boolean): StudioProject? {
    if (trackId.isBlank()) return null
    val track = project.tracks.firstOrNull { it.id == trackId } ?: return null
    if (track.locked == locked) return project
    return project.copy(tracks = project.tracks.map { candidate ->
        if (candidate.id == trackId) candidate.copy(locked = locked) else candidate
    })
}

/** Update track mute state without mutating the original project; unknown tracks are rejected. */
fun setStudioTrackMuted(project: StudioProject, trackId: String, muted: Boolean): StudioProject? {
    if (trackId.isBlank()) return null
    val track = project.tracks.firstOrNull { it.id == trackId } ?: return null
    if (track.muted == muted) return project
    return project.copy(tracks = project.tracks.map { candidate ->
        if (candidate.id == trackId) candidate.copy(muted = muted) else candidate
    })
}

/** Export accepts the full normalized overlay range; project validation rejects non-finite/out-of-range values. */
fun studioVideoOverlaysHaveExportablePosition(clips: List<StudioClip>): Boolean =
    clips.all { clip ->
        clip.overlayText.isBlank() ||
            (clip.overlayPositionX.isFinite() && clip.overlayPositionX in -1f..1f &&
                clip.overlayPositionY.isFinite() && clip.overlayPositionY in -1f..1f)
    }

/** Maps preview offsets (45% of frame per position unit) to Media3's NDC anchor. */
fun studioOverlayPositionToNdc(position: Float): Float = -position * 0.9f

/**
 * Returns true when every clip opacity is finite and inside the supported alpha range.
 * Video composition applies partial alpha through StudioVideoCompositorSettings; this
 * helper validates values rather than incorrectly requiring fully opaque clips.
 */
fun studioClipsHaveExportableOpacity(clips: List<StudioClip>): Boolean =
    clips.all { it.opacity.isFinite() && it.opacity in 0f..1f }

/**
 * True when a base video track can be emitted as a sequential Media3 sequence.
 * Empty timeline ranges are allowed and filled with black stills by the exporter;
 * overlapping clips remain unsupported because this is not a multi-layer video track.
 */
fun studioVideoTrackCanBeComposed(track: StudioTrack, exportDurationMs: Long): Boolean {
    if (track.kind != StudioTrackKind.VIDEO || track.clips.isEmpty() || exportDurationMs <= 0L) return false
    val ordered = track.clips.sortedWith(compareBy<StudioClip> { it.timelineStartMs }.thenBy { it.id })
    var previousEnd = 0L
    for (clip in ordered) {
        if (clip.trackId != track.id || !clip.mediaType.lowercase().startsWith("video/") ||
            clip.sourceUri.isBlank() || clip.timelineStartMs < previousEnd ||
            clip.sourceStartMs < 0L || clip.sourceEndMs <= clip.sourceStartMs ||
            !clip.playbackSpeed.isFinite() || clip.playbackSpeed !in 0.25f..4f) return false
        val end = studioSafeTimelineEndMs(clip.timelineStartMs, clip.timelineDurationMs) ?: return false
        if (end > exportDurationMs) return false
        previousEnd = end
    }
    return ordered.last().timelineEndMs == exportDurationMs
}

/**
 * Confirms that an export request contains exactly the clips owned by one video track.
 * Prevents callers from exporting stale, substituted, duplicated or partial clip lists.
 */
fun studioVideoExportClipsMatchTrack(track: StudioTrack, clips: List<StudioClip>): Boolean {
    if (track.kind != StudioTrackKind.VIDEO || clips.isEmpty()) return false
    if (clips.size != track.clips.size || clips.map { it.id }.distinct().size != clips.size) return false
    val ownedById = track.clips.associateBy { it.id }
    return clips.all { requested -> ownedById[requested.id] == requested }
}

/** True only when an audio/voiceover track has at least one clip intersecting the export timeline. */
fun studioAudioTrackHasExportableClips(track: StudioTrack, exportDurationMs: Long): Boolean {
    if (exportDurationMs <= 0L) return false
    if (track.kind != StudioTrackKind.AUDIO && track.kind != StudioTrackKind.VOICEOVER) return false
    return track.clips.any { it.timelineStartMs >= 0L && it.timelineStartMs < exportDurationMs }
}

/** Selects only audible audio/voiceover tracks that intersect the export range. */
fun studioAudioTracksForExport(tracks: List<StudioTrack>, exportDurationMs: Long): List<StudioTrack> =
    tracks.filter { !it.muted && studioAudioTrackHasExportableClips(it, exportDurationMs) }

/** Exact source/timeline range for an audio clip clipped to the export duration. */
data class StudioAudioExportRange(
    val sourceStartMs: Long,
    val sourceEndMs: Long,
    val timelineDurationMs: Long
)

fun studioAudioExportRange(clip: StudioClip, exportDurationMs: Long): StudioAudioExportRange? {
    if (exportDurationMs <= 0L || clip.timelineStartMs < 0L || clip.timelineStartMs >= exportDurationMs) return null
    if (clip.playbackSpeed != 1f || clip.sourceStartMs < 0L || clip.sourceEndMs <= clip.sourceStartMs) return null
    val visibleDurationMs = minOf(clip.timelineDurationMs, exportDurationMs - clip.timelineStartMs)
    if (visibleDurationMs <= 0L) return null
    // Subtract the already-validated bounds before adding: sourceStartMs + visibleDurationMs
    // can overflow even when the clip's actual source range is valid.
    val availableSourceDurationMs = clip.sourceEndMs - clip.sourceStartMs
    val exportedSourceDurationMs = minOf(availableSourceDurationMs, visibleDurationMs)
    if (exportedSourceDurationMs <= 0L) return null
    val sourceEndMs = clip.sourceStartMs + exportedSourceDurationMs
    return StudioAudioExportRange(clip.sourceStartMs, sourceEndMs, visibleDurationMs)
}

/**
 * Wraps text to a measured width and breaks unusually long unspaced tokens instead
 * of allowing URLs or long words to run off the exported canvas.
 */
internal fun studioWrapTextLines(
    text: String,
    maxLineWidth: Float,
    measureText: (String) -> Float
): List<String> {
    require(maxLineWidth.isFinite() && maxLineWidth > 0f) { "Text line width must be positive." }
    if (text.isBlank()) return emptyList()

    val chunks = mutableListOf<String>()
    text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.forEach { word ->
        var chunk = ""
        var offset = 0
        while (offset < word.length) {
            val codePoint = word.codePointAt(offset)
            val glyph = String(Character.toChars(codePoint))
            val candidate = chunk + glyph
            if (chunk.isNotEmpty() && measureText(candidate) > maxLineWidth) {
                chunks += chunk
                chunk = glyph
            } else {
                chunk = candidate
            }
            offset += Character.charCount(codePoint)
        }
        if (chunk.isNotEmpty()) chunks += chunk
    }

    val lines = mutableListOf<String>()
    var line = ""
    chunks.forEach { chunk ->
        val candidate = if (line.isEmpty()) chunk else "$line $chunk"
        if (line.isNotEmpty() && measureText(candidate) > maxLineWidth) {
            lines += line
            line = chunk
        } else {
            line = candidate
        }
    }
    if (line.isNotEmpty()) lines += line
    return lines
}

/** Safely computes a clip end without allowing negative durations or Long overflow. */
fun studioSafeTimelineEndMs(startMs: Long, durationMs: Long): Long? {
    if (startMs < 0L || durationMs <= 0L || startMs > Long.MAX_VALUE - durationMs) return null
    return startMs + durationMs
}

/** Split at timeline time while preserving source-time accuracy at non-1x speed. */
fun splitStudioClip(clip: StudioClip, splitAtTimelineMs: Long): Pair<StudioClip, StudioClip>? {
    if (!clip.playbackSpeed.isFinite() || clip.playbackSpeed !in 0.25f..4f) return null
    if (clip.timelineStartMs < 0L || clip.sourceStartMs < 0L || clip.sourceEndMs <= clip.sourceStartMs) return null
    val timelineEnd = studioSafeTimelineEndMs(clip.timelineStartMs, clip.timelineDurationMs) ?: return null
    if (splitAtTimelineMs <= clip.timelineStartMs || splitAtTimelineMs >= timelineEnd) return null
    val elapsedTimeline = splitAtTimelineMs - clip.timelineStartMs
    val sourceOffset = (elapsedTimeline.toDouble() * clip.playbackSpeed.toDouble()).toLong()
    val sourceDuration = clip.sourceEndMs - clip.sourceStartMs
    if (sourceOffset < 50L || sourceOffset > sourceDuration - 50L) return null
    val sourceSplit = clip.sourceStartMs + sourceOffset
    val left = clip.copy(sourceEndMs = sourceSplit)
    val right = clip.copy(id = "${clip.id}_split_${splitAtTimelineMs}", timelineStartMs = splitAtTimelineMs, sourceStartMs = sourceSplit)
    return left to right
}

/** Non-destructive trim: source bounds change while the clip keeps its timeline start. */
fun trimStudioClip(clip: StudioClip, newSourceStartMs: Long, newSourceEndMs: Long): StudioClip? {
    if (clip.sourceStartMs < 0L || clip.sourceEndMs <= clip.sourceStartMs) return null
    if (!clip.playbackSpeed.isFinite() || clip.playbackSpeed !in 0.25f..4f) return null
    if (studioSafeTimelineEndMs(clip.timelineStartMs, clip.timelineDurationMs) == null) return null
    if (newSourceStartMs < 0L || newSourceEndMs <= newSourceStartMs) return null
    if (newSourceStartMs < clip.sourceStartMs || newSourceEndMs > clip.sourceEndMs) return null
    if (newSourceEndMs - newSourceStartMs < 50L) return null
    return clip.copy(sourceStartMs = newSourceStartMs, sourceEndMs = newSourceEndMs)
}

/** Move a clip without changing its source selection. */
fun moveStudioClip(clip: StudioClip, newTimelineStartMs: Long): StudioClip? {
    if (newTimelineStartMs < 0L || clip.sourceEndMs <= clip.sourceStartMs) return null
    if (!clip.playbackSpeed.isFinite() || clip.playbackSpeed !in 0.25f..4f) return null
    val duration = clip.timelineDurationMs
    if (duration <= 0L || newTimelineStartMs > Long.MAX_VALUE - duration) return null
    return clip.copy(timelineStartMs = newTimelineStartMs)
}

/**
 * Reorders a clip within its own unlocked track. Clips are laid out sequentially from
 * the earliest existing timeline position, preserving each clip's duration and source.
 */
fun rearrangeStudioClip(project: StudioProject, clipId: String, targetIndex: Int): StudioProject? {
    val track = project.tracks.firstOrNull { candidate -> candidate.clips.any { it.id == clipId } }
        ?: return null
    if (track.locked) return null
    val ordered = track.clips.sortedBy { it.timelineStartMs }.toMutableList()
    val fromIndex = ordered.indexOfFirst { it.id == clipId }
    if (fromIndex < 0 || targetIndex !in ordered.indices) return null
    val moved = ordered.removeAt(fromIndex)
    ordered.add(targetIndex, moved)
    if (ordered.any { it.sourceStartMs < 0L || it.sourceEndMs <= it.sourceStartMs ||
            !it.playbackSpeed.isFinite() || it.playbackSpeed !in 0.25f..4f }) return null
    var cursor = track.clips.minOfOrNull { it.timelineStartMs } ?: 0L
    val repositioned = ordered.map { clip ->
        val updated = clip.copy(timelineStartMs = cursor)
        val next = studioSafeTimelineEndMs(cursor, updated.timelineDurationMs) ?: return null
        cursor = next
        updated
    }
    return project.copy(
        tracks = project.tracks.map { if (it.id == track.id) it.copy(clips = repositioned) else it },
        updatedAtMs = System.currentTimeMillis()
    )
}

/**
 * Joins two directly adjacent pieces of the same source when their edit properties match.
 * This is a lossless timeline merge; it never re-encodes media or crosses track boundaries.
 */
fun mergeAdjacentStudioClips(project: StudioProject, firstClipId: String, secondClipId: String): StudioProject? {
    if (firstClipId == secondClipId) return null
    val track = project.tracks.firstOrNull { candidate ->
        candidate.clips.any { it.id == firstClipId } && candidate.clips.any { it.id == secondClipId }
    } ?: return null
    if (track.locked) return null
    val first = track.clips.first { it.id == firstClipId }
    val second = track.clips.first { it.id == secondClipId }
    val sameEditProperties = first.trackId == second.trackId &&
        first.sourceUri == second.sourceUri && first.mediaType == second.mediaType &&
        first.playbackSpeed == second.playbackSpeed && first.volume == second.volume &&
        first.muted == second.muted && first.opacity == second.opacity &&
        first.rotationDegrees == second.rotationDegrees &&
        first.overlayText == second.overlayText &&
        first.overlayColorArgb == second.overlayColorArgb &&
        first.overlayPositionX == second.overlayPositionX &&
        first.overlayPositionY == second.overlayPositionY &&
        first.overlayScale == second.overlayScale
    val firstTimelineEnd = studioSafeTimelineEndMs(first.timelineStartMs, first.timelineDurationMs) ?: return null
    if (studioSafeTimelineEndMs(second.timelineStartMs, second.timelineDurationMs) == null) return null
    if (first.sourceStartMs < 0L || first.sourceEndMs <= first.sourceStartMs ||
        second.sourceStartMs < 0L || second.sourceEndMs <= second.sourceStartMs) return null
    if (!sameEditProperties || firstTimelineEnd != second.timelineStartMs ||
        first.sourceEndMs != second.sourceStartMs) return null
    val merged = first.copy(sourceEndMs = second.sourceEndMs)
    if (studioSafeTimelineEndMs(merged.timelineStartMs, merged.timelineDurationMs) == null) return null
    return project.copy(
        tracks = project.tracks.map { current ->
            if (current.id != track.id) current
            else current.copy(clips = current.clips.filterNot { it.id == secondClipId }
                .map { if (it.id == firstClipId) merged else it })
        },
        updatedAtMs = System.currentTimeMillis()
    )
}

/** Rotate a clip in quarter-turn steps while keeping the stored angle normalized. */
fun rotateStudioClip(clip: StudioClip, deltaDegrees: Float): StudioClip? {
    if (!clip.rotationDegrees.isFinite() || !deltaDegrees.isFinite()) return null
    // Promote before addition: two finite Float values can overflow when added as Float.
    val combined = (clip.rotationDegrees.toDouble() + deltaDegrees.toDouble()) % 360.0
    val normalized = ((combined + 360.0) % 360.0).toFloat()
    return clip.copy(rotationDegrees = if (normalized == 0f) 0f else normalized)
}

/**
 * Duplicates a clip directly after itself and shifts later clips on the same track.
 * Refuses locked tracks and overlapping placements rather than silently overwriting media.
 */
fun duplicateStudioClip(project: StudioProject, clipId: String): StudioProject? {
    val target = project.tracks.asSequence().flatMap { it.clips.asSequence() }
        .firstOrNull { it.id == clipId } ?: return null
    val track = project.tracks.firstOrNull { it.id == target.trackId } ?: return null
    if (track.locked) return null
    if (target.sourceStartMs < 0L || target.sourceEndMs <= target.sourceStartMs ||
        !target.playbackSpeed.isFinite() || target.playbackSpeed !in 0.25f..4f) return null
    val insertAt = studioSafeTimelineEndMs(target.timelineStartMs, target.timelineDurationMs) ?: return null
    val duration = target.timelineDurationMs
    if (studioSafeTimelineEndMs(insertAt, duration) == null) return null
    if (track.clips.any { it.id != target.id && it.timelineStartMs < insertAt && it.timelineEndMs > insertAt }) return null
    val duplicate = target.copy(
        id = UUID.randomUUID().toString(),
        timelineStartMs = insertAt
    )
    val updatedTracks = project.tracks.map { current ->
        if (current.id != track.id) current
        else current.copy(clips = current.clips.flatMap { clip ->
            when {
                clip.id == target.id -> listOf(clip, duplicate)
                clip.timelineStartMs >= insertAt -> {
                    val shiftedStart = studioSafeTimelineEndMs(clip.timelineStartMs, duration) ?: return null
                    if (studioSafeTimelineEndMs(shiftedStart, clip.timelineDurationMs) == null) return null
                    listOf(clip.copy(timelineStartMs = shiftedStart))
                }
                else -> listOf(clip)
            }
        })
    }
    return project.copy(tracks = updatedTracks, updatedAtMs = System.currentTimeMillis())
}

/**
 * Removes one clip and closes the gap on its own track. Other tracks are untouched,
 * which is the expected ripple-delete behaviour for a single-track edit.
 */
fun rippleDeleteStudioClip(project: StudioProject, clipId: String): StudioProject? {
    val target = project.tracks.asSequence().flatMap { it.clips.asSequence() }.firstOrNull { it.id == clipId }
        ?: return null
    val owningTrack = project.tracks.firstOrNull { it.id == target.trackId } ?: return null
    if (owningTrack.locked) return null
    if (target.sourceStartMs < 0L || target.sourceEndMs <= target.sourceStartMs ||
        !target.playbackSpeed.isFinite() || target.playbackSpeed !in 0.25f..4f) return null
    val gapEnd = studioSafeTimelineEndMs(target.timelineStartMs, target.timelineDurationMs) ?: return null
    val gapDuration = target.timelineDurationMs
    val updatedTracks = project.tracks.map { track ->
        if (track.id != target.trackId) track
        else track.copy(clips = track.clips.filterNot { it.id == clipId }.map { clip ->
            if (clip.timelineStartMs >= gapEnd) {
                if (clip.sourceStartMs < 0L || clip.sourceEndMs <= clip.sourceStartMs ||
                    !clip.playbackSpeed.isFinite() || clip.playbackSpeed !in 0.25f..4f) return null
                val shifted = clip.copy(timelineStartMs = clip.timelineStartMs - gapDuration)
                if (studioSafeTimelineEndMs(shifted.timelineStartMs, shifted.timelineDurationMs) == null) return null
                shifted
            } else clip
        })
    }
    return project.copy(tracks = updatedTracks, updatedAtMs = System.currentTimeMillis())
}


/** Bounded non-destructive edit history for reliable undo and redo. */
data class StudioEditHistory(
    val present: StudioProject,
    val past: List<StudioProject> = emptyList(),
    val future: List<StudioProject> = emptyList()
)

private const val MAX_STUDIO_HISTORY = 50

fun recordStudioEdit(history: StudioEditHistory, next: StudioProject): StudioEditHistory =
    history.copy(
        present = next,
        past = (history.past + history.present).takeLast(MAX_STUDIO_HISTORY),
        future = emptyList()
    )

fun undoStudioEdit(history: StudioEditHistory): StudioEditHistory? {
    val previous = history.past.lastOrNull() ?: return null
    return history.copy(
        present = previous,
        past = history.past.dropLast(1),
        future = (history.future + history.present).takeLast(MAX_STUDIO_HISTORY)
    )
}

fun redoStudioEdit(history: StudioEditHistory): StudioEditHistory? {
    val next = history.future.lastOrNull() ?: return null
    return history.copy(
        present = next,
        past = (history.past + history.present).takeLast(MAX_STUDIO_HISTORY),
        future = history.future.dropLast(1)
    )
}

/**
 * Resolves the visible visual clips at a timeline instant in back-to-front order.
 * Clip intervals are half-open [start, end); zero-opacity and invalid/overflowing
 * intervals are omitted so adjacent clips never both own the same boundary frame.
 */
fun studioVisualLayersAt(
    project: StudioProject,
    timelineTimeMs: Long
): List<StudioVisualLayer> {
    if (timelineTimeMs < 0L) return emptyList()
    return studioVisualLayersForComposition(project)
        .filter { layer ->
            val clip = layer.clip
            val endMs = studioSafeTimelineEndMs(clip.timelineStartMs, clip.timelineDurationMs)
                ?: return@filter false
            clip.opacity.isFinite() && clip.opacity > 0f &&
                timelineTimeMs >= clip.timelineStartMs && timelineTimeMs < endMs
        }
        .sortedWith(compareBy<StudioVisualLayer> { it.layerOrder }
            .thenBy { it.clip.timelineStartMs }
            .thenBy { it.clip.id })
}


/**
 * Resolves a clip's fade transition alpha at a timeline timestamp.
 * The duration is applied independently to the requested fade-in and fade-out edges.
 */
fun studioClipTransitionAlphaAt(clip: StudioClip, timelineTimeMs: Long): Float {
    if (timelineTimeMs < clip.timelineStartMs || timelineTimeMs >= clip.timelineEndMs) return 0f
    val duration = clip.transitionDurationMs
    if (clip.transitionType == StudioTransitionType.NONE || duration <= 0L) return 1f
    val elapsed = timelineTimeMs - clip.timelineStartMs
    val remaining = clip.timelineEndMs - timelineTimeMs
    val fadeIn = clip.transitionType == StudioTransitionType.FADE_IN ||
        clip.transitionType == StudioTransitionType.FADE_IN_OUT
    val fadeOut = clip.transitionType == StudioTransitionType.FADE_OUT ||
        clip.transitionType == StudioTransitionType.FADE_IN_OUT
    val incomingAlpha = if (fadeIn) (elapsed.toFloat() / duration.toFloat()).coerceIn(0f, 1f) else 1f
    val outgoingAlpha = if (fadeOut) (remaining.toFloat() / duration.toFloat()).coerceIn(0f, 1f) else 1f
    return minOf(incomingAlpha, outgoingAlpha)
}

/**
 * Returns the opacity for one visual sequence at a timeline instant.
 * This pure resolver is shared by the Media3 adapter and JVM unit tests.
 */
fun studioVisualTrackAlphaAt(
    project: StudioProject,
    trackId: String,
    timelineTimeMs: Long
): Float {
    if (trackId.isBlank() || timelineTimeMs < 0L) return 0f
    val track = project.tracks.firstOrNull { it.id == trackId } ?: return 0f
    if (track.muted) return 0f
    val clip = studioVisualLayersAt(project, timelineTimeMs)
        .lastOrNull { it.trackId == trackId }?.clip ?: return 0f
    return (clip.opacity.coerceIn(0f, 1f) *
        studioClipTransitionAlphaAt(clip, timelineTimeMs)).coerceIn(0f, 1f)
}

/** A constant-visibility interval for a future frame compositor. Empty layers mean transparent output. */
data class StudioVisualCompositionSegment(
    val startMs: Long,
    val endMs: Long,
    val layers: List<StudioVisualLayer>
) {
    init {
        require(startMs >= 0L && endMs > startMs) {
            "Composition segment must have a positive, non-negative timeline range."
        }
    }
}

/**
 * Partitions the visual timeline at every visible clip boundary. Empty intervals are
 * retained deliberately: a compositor must clear/hide all visual inputs there rather
 * than leaking a previous frame or showing Media3's opaque gap placeholder.
 */
fun studioVisualCompositionSegments(project: StudioProject): List<StudioVisualCompositionSegment> {
    val visibleClips = studioVisualLayersForComposition(project).filter { layer ->
        val clip = layer.clip
        clip.opacity.isFinite() && clip.opacity > 0f &&
            studioSafeTimelineEndMs(clip.timelineStartMs, clip.timelineDurationMs) != null
    }
    if (visibleClips.isEmpty()) return emptyList()

    val boundaries = visibleClips.flatMap { layer ->
        val clip = layer.clip
        listOf(clip.timelineStartMs, clip.timelineEndMs)
    }.distinct().sorted()

    return boundaries.zipWithNext().mapNotNull { (startMs, endMs) ->
        if (endMs <= startMs) return@mapNotNull null
        StudioVisualCompositionSegment(
            startMs = startMs,
            endMs = endMs,
            layers = studioVisualLayersAt(project, startMs)
        )
    }
}

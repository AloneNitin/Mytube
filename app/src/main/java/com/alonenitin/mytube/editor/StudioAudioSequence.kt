package com.alonenitin.mytube.editor

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import java.util.Locale

/**
 * Builds one audio-only sequence for a timeline track.
 * Clips are placed with explicit silent gaps; separate tracks become separate
 * Composition sequences and are mixed by Media3 during export.
 */
@UnstableApi
internal fun buildStudioAudioSequence(track: StudioTrack, videoDurationMs: Long): EditedMediaItemSequence {
    require(track.kind == StudioTrackKind.AUDIO || track.kind == StudioTrackKind.VOICEOVER) {
        "Only audio and voiceover tracks can be mixed with video."
    }
    val clips = track.clips.sortedBy { it.timelineStartMs }
        .filter { it.timelineStartMs < videoDurationMs }
    require(clips.isNotEmpty()) { "Audio track ${track.name} has no clips inside the video duration." }

    val sequence = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
    var cursorMs = 0L
    clips.forEach { clip ->
        require(clip.mediaType.lowercase(Locale.ROOT).startsWith("audio/")) {
            "Clip ${clip.id} is not audio media."
        }
        require(clip.playbackSpeed == 1f) {
            "Audio-track speed changes are not supported in this export yet."
        }
        require(clip.timelineStartMs >= cursorMs) {
            "Audio clips on track ${track.name} overlap. Split them across separate audio tracks to mix them."
        }
        val startMs = clip.timelineStartMs
        if (startMs > cursorMs) sequence.addGap((startMs - cursorMs) * 1_000L)
        if (startMs < videoDurationMs) {
            val visibleDurationMs = minOf(clip.timelineDurationMs, videoDurationMs - startMs)
            if (visibleDurationMs > 0L) {
                val sourceEndMs = minOf(clip.sourceEndMs, clip.sourceStartMs + visibleDurationMs)
                val mediaItem = MediaItem.Builder()
                    .setUri(android.net.Uri.parse(clip.sourceUri))
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(clip.sourceStartMs)
                            .setEndPositionMs(sourceEndMs)
                            .build()
                    )
                    .build()
                val gain = if (track.muted || clip.muted) 0f else clip.volume
                val processors = if (gain == 1f) emptyList() else listOf(createStudioGainProcessor(gain))
                sequence.addItem(
                    EditedMediaItem.Builder(mediaItem)
                        .setRemoveVideo(true)
                        .setEffects(Effects(processors, emptyList()))
                        .build()
                )
                cursorMs = startMs + visibleDurationMs
            }
        }
    }
    return sequence.build()
}

private fun createStudioGainProcessor(gain: Float): AudioProcessor {
    val processor = ChannelMixingAudioProcessor()
    for (channels in 1..8) {
        val coefficients = FloatArray(channels * channels) { index ->
            if (index / channels == index % channels) gain else 0f
        }
        processor.putChannelMixingMatrix(ChannelMixingMatrix(channels, channels, coefficients))
    }
    return processor
}

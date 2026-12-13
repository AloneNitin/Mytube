package com.alonenitin.mytube.editor

import android.util.Size
import androidx.media3.common.OverlaySettings
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.StaticOverlaySettings

/**
 * Applies timeline opacity to each visual sequence in a Media3 composition.
 *
 * [visualTrackIds] must be in the same order as the visual EditedMediaItemSequences
 * passed to Composition.Builder. Audio-only sequences must not be included.
 * The first visual sequence determines output dimensions.
 *
 * A sequence with no active clip is made transparent, preventing a generated blank
 * frame in a gap from covering lower visual layers.
 */
@UnstableApi
class StudioVideoCompositorSettings(
    private val project: StudioProject,
    private val visualTrackIds: List<String>
) : VideoCompositorSettings {

    init {
        require(visualTrackIds.isNotEmpty()) { "At least one visual sequence is required." }
        require(visualTrackIds.distinct().size == visualTrackIds.size) {
            "Each visual track must have exactly one compositor sequence."
        }
        val validVisualTrackIds = project.tracks
            .filter { it.kind in VISUAL_TRACK_KINDS }
            .map { it.id }
            .toSet()
        require(visualTrackIds.all { it in validVisualTrackIds }) {
            "A compositor sequence references a missing or non-visual track."
        }
    }

    override fun getOutputSize(inputSizes: List<Size>): Size {
        require(inputSizes.isNotEmpty()) { "Media3 supplied no visual input sizes." }
        return inputSizes.first()
    }

    override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
        val trackId = visualTrackIds.getOrNull(inputId)
            ?: return StaticOverlaySettings.Builder().setAlphaScale(0f).build()
        if (presentationTimeUs < 0L) {
            return StaticOverlaySettings.Builder().setAlphaScale(0f).build()
        }
        val timeMs = presentationTimeUs / 1_000L
        val activeClip = studioVisualLayersAt(project, timeMs)
            .firstOrNull { it.trackId == trackId }?.clip
        val alpha = activeClip?.opacity?.coerceIn(0f, 1f) ?: 0f
        return StaticOverlaySettings.Builder().setAlphaScale(alpha).build()
    }

    private companion object {
        val VISUAL_TRACK_KINDS = setOf(
            StudioTrackKind.VIDEO,
            StudioTrackKind.PHOTO,
            StudioTrackKind.OVERLAY,
            StudioTrackKind.GRAPHIC,
            StudioTrackKind.CAPTION
        )
    }
}

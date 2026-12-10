package com.alonenitin.mytube.editor

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Exports one video clip to MP4, applying trim, speed, clip/track gain, rotation and project crop.
 * Multi-clip composition, audio mixing and project overlays are not handled here.
 */
@OptIn(UnstableApi::class)
object StudioVideoExporter {
    suspend fun export(context: Context, project: StudioProject, clip: StudioClip): File {
        project.requireValid()
        require(clip.mediaType.startsWith("video/")) { "Choose a video clip to export." }
        require(project.tracks.flatMap { it.clips }.size == 1) {
            "Video export currently supports one clip only."
        }
        require(clip.sourceEndMs > clip.sourceStartMs) { "The selected video trim range is invalid." }

        val safeId = (project.id + "_" + clip.id).replace(Regex("[^A-Za-z0-9_-]"), "_").take(100)
        val output = File(context.cacheDir, "klyro_creator_$safeId.mp4")
        if (output.exists()) check(output.delete()) { "Could not replace the previous export." }

        val clipping = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(clip.sourceStartMs)
            .setEndPositionMs(clip.sourceEndMs)
            .build()
        val mediaItem = MediaItem.Builder()
            .setUri(Uri.parse(clip.sourceUri))
            .setClippingConfiguration(clipping)
            .build()

        val audioProcessors = mutableListOf<AudioProcessor>()
        val videoEffects = mutableListOf<Effect>()

        if (clip.playbackSpeed != 1f) {
            val speedProvider = object : SpeedProvider {
                override fun getSpeed(timeUs: Long): Float = clip.playbackSpeed
                override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
            }
            // MediaMetadataRetriever may block while resolving a cloud-backed/content URI.
            // Keep that probe off the UI thread before starting Transformer on the main looper.
            val hasAudio = withContext(Dispatchers.IO) {
                runCatching {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(context, Uri.parse(clip.sourceUri))
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
                    } finally {
                        retriever.release()
                    }
                }.getOrDefault(true)
            }

            if (hasAudio) {
                // Media3 1.5.1 synchronizes audio and video speed changes through this API.
                @Suppress("DEPRECATION")
                val speedEffects = Effects.createExperimentalSpeedChangingEffect(speedProvider)
                audioProcessors += speedEffects.first
                videoEffects += speedEffects.second
            } else {
                videoEffects += SpeedChangeEffect(speedProvider)
            }
        }

        val trackMuted = project.tracks.firstOrNull { it.id == clip.trackId }?.muted == true
        val gain = if (clip.muted || trackMuted) 0f else clip.volume
        if (gain != 1f) {
            // ChannelMixingAudioProcessor works with 16-bit PCM. Register diagonal gain
            // matrices for common mono through 7.1 channel layouts without changing routing.
            val gainProcessor = ChannelMixingAudioProcessor()
            for (channelCount in 1..8) {
                val coefficients = FloatArray(channelCount * channelCount) { index ->
                    if (index / channelCount == index % channelCount) gain else 0f
                }
                gainProcessor.putChannelMixingMatrix(
                    ChannelMixingMatrix(channelCount, channelCount, coefficients)
                )
            }
            audioProcessors += gainProcessor
        }

        if (clip.rotationDegrees % 360f != 0f) {
            videoEffects += ScaleAndRotateTransformation.Builder()
                .setRotationDegrees(clip.rotationDegrees)
                .build()
        }

        val targetAspectRatio = project.aspectRatio.split(":").let { parts ->
            require(parts.size == 2) { "The project aspect ratio is invalid." }
            parts[0].toFloat() / parts[1].toFloat()
        }
        videoEffects += Presentation.createForAspectRatio(
            targetAspectRatio,
            Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
        )

        val edited = EditedMediaItem.Builder(mediaItem)
            .setEffects(Effects(audioProcessors, videoEffects))
            .build()

        return suspendCancellableCoroutine { continuation ->
            val transformer = Transformer.Builder(context.applicationContext)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: androidx.media3.transformer.Composition, exportResult: ExportResult) {
                        if (continuation.isActive) {
                            if (output.isFile && output.length() > 0L) continuation.resume(output)
                            else continuation.resumeWithException(IllegalStateException("Video export produced an empty file."))
                        }
                    }

                    override fun onError(
                        composition: androidx.media3.transformer.Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        output.delete()
                        if (continuation.isActive) {
                            continuation.resumeWithException(IllegalStateException(
                                exportException.localizedMessage ?: "Video export failed."
                            ))
                        }
                    }
                })
                .build()

            continuation.invokeOnCancellation {
                Handler(Looper.getMainLooper()).post {
                    transformer.cancel()
                    output.delete()
                }
            }
            try {
                transformer.start(edited, output.absolutePath)
            } catch (exception: Exception) {
                output.delete()
                if (continuation.isActive) continuation.resumeWithException(exception)
            }
        }
    }
}

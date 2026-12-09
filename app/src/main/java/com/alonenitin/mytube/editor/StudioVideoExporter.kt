package com.alonenitin.mytube.editor

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Exports one video clip to an MP4 file, applying source trim and clip rotation.
 * Multi-clip composition, audio mixing, speed changes and project overlays are not handled here.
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

        val videoEffects = if (clip.rotationDegrees % 360f == 0f) {
            emptyList()
        } else {
            listOf(ScaleAndRotateTransformation.Builder()
                .setRotationDegrees(clip.rotationDegrees)
                .build())
        }
        val edited = EditedMediaItem.Builder(mediaItem)
            .setEffects(Effects(emptyList(), videoEffects))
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

package com.alonenitin.mytube.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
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
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Exports one or more contiguous video clips from a single video track.
 * Applies per-clip trim, speed, gain and rotation, plus the project canvas crop.
 * Photo, timed text, caption and graphic tracks are composed as synchronized visual sequences;
 * music and voiceover tracks use generated silence for timeline gaps. Per-clip fade alpha and
 * video-track gaps are supported; overlapping clips and clip-to-clip cross-dissolves are not.
 */

/** Creates a tiny black still used to preserve empty timeline ranges in photo sequences. */
private fun createStudioBlackGapImage(
    context: Context,
    durationMs: Long,
    frameRate: Int,
    temporaryFiles: MutableList<File>
): EditedMediaItem {
    require(durationMs > 0L) { "Photo timeline gap must be positive." }
    require(frameRate in 1..60) { "Photo gap frame rate must be between 1 and 60 fps." }
    val file = File.createTempFile("klyro_photo_gap_", ".png", context.cacheDir)
    try {
        val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.BLACK)
            FileOutputStream(file).use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    "Could not create a black photo-track gap."
                }
            }
        } finally {
            bitmap.recycle()
        }
        temporaryFiles += file
        val mediaItem = MediaItem.Builder()
            .setUri(Uri.fromFile(file))
            .setImageDurationMs(durationMs)
            .build()
        return EditedMediaItem.Builder(mediaItem).setFrameRate(frameRate).build()
    } catch (exception: Exception) {
        runCatching { file.delete() }
        throw exception
    }
}

/** Writes a transparent still used for empty time ranges on a timed visual track. */
private fun createStudioTransparentGapImage(
    context: Context,
    durationMs: Long,
    frameRate: Int,
    temporaryFiles: MutableList<File>
): EditedMediaItem {
    require(durationMs > 0L)
    val file = File.createTempFile("klyro_visual_gap_", ".png", context.cacheDir)
    try {
        val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.TRANSPARENT)
            FileOutputStream(file).use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    "Could not create a transparent visual-track gap."
                }
            }
        } finally {
            bitmap.recycle()
        }
        temporaryFiles += file
        val item = MediaItem.Builder().setUri(Uri.fromFile(file))
            .setImageDurationMs(durationMs).build()
        return EditedMediaItem.Builder(item).setFrameRate(frameRate).build()
    } catch (exception: Exception) {
        runCatching { file.delete() }
        throw exception
    }
}

/** Renders one text/caption clip into a full-canvas transparent PNG for Media3 composition. */
private fun renderStudioTextClip(
    context: Context,
    clip: StudioClip,
    project: StudioProject,
    temporaryFiles: MutableList<File>
): EditedMediaItem {
    val ratio = project.aspectRatio.split(":").let { it[0].toFloat() / it[1].toFloat() }
    val width = if (ratio >= 1f) 1920 else (1080f * ratio).toInt().coerceAtLeast(480)
    val height = if (ratio >= 1f) (1920f / ratio).toInt().coerceAtLeast(480) else 1920
    val file = File.createTempFile("klyro_text_layer_", ".png", context.cacheDir)
    try {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.TRANSPARENT)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = clip.overlayColorArgb
                // Opacity and fade alpha are applied once by StudioVideoCompositorSettings.
                alpha = Color.alpha(clip.overlayColorArgb)
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textSize = (height * 0.045f * clip.overlayScale).coerceIn(24f, 180f)
                setShadowLayer(height * 0.003f, 0f, height * 0.002f, Color.BLACK)
            }
            val maxWidth = width * 0.88f
            val lines = mutableListOf<String>()
            clip.overlayText.split('\n').forEach { paragraph ->
                var line = ""
                paragraph.split(Regex("\\s+")).filter { it.isNotEmpty() }.forEach { word ->
                    val candidate = if (line.isEmpty()) word else "$line $word"
                    if (line.isNotEmpty() && paint.measureText(candidate) > maxWidth) {
                        lines += line
                        line = word
                    } else line = candidate
                }
                lines += line
            }
            val lineHeight = paint.fontMetrics.let { it.descent - it.ascent } * 1.15f
            val centerX = width * (0.5f + studioOverlayPositionToNdc(clip.overlayPositionX) * 0.5f)
            val centerY = height * (0.5f - studioOverlayPositionToNdc(clip.overlayPositionY) * 0.5f)
            val firstBaseline = centerY - (lines.size - 1) * lineHeight * 0.5f -
                (paint.fontMetrics.ascent + paint.fontMetrics.descent) * 0.5f
            lines.forEachIndexed { index, line ->
                canvas.drawText(line, centerX.coerceIn(0f, width.toFloat()),
                    firstBaseline + index * lineHeight, paint)
            }
            FileOutputStream(file).use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    "Could not render the text overlay."
                }
            }
        } finally {
            bitmap.recycle()
        }
        temporaryFiles += file
        val item = MediaItem.Builder().setUri(Uri.fromFile(file))
            .setImageDurationMs(clip.timelineDurationMs).build()
        val effects = listOf<Effect>(
            Presentation.createForAspectRatio(
                ratio, Presentation.LAYOUT_SCALE_TO_FIT
            )
        )
        return EditedMediaItem.Builder(item)
            .setFrameRate(project.frameRate)
            .setEffects(Effects(emptyList(), effects))
            .build()
    } catch (exception: Exception) {
        runCatching { file.delete() }
        throw exception
    }
}

/** Renders a graphic into a transparent full-canvas image so position, scale and opacity
 * match the editor preview instead of exporting the source image as a centered full-frame layer.
 */
private fun renderStudioGraphicClip(
    context: Context,
    clip: StudioClip,
    project: StudioProject,
    temporaryFiles: MutableList<File>
): EditedMediaItem {
    val ratio = project.aspectRatio.split(":").let { it[0].toFloat() / it[1].toFloat() }
    val width = if (ratio >= 1f) 1920 else (1080f * ratio).toInt().coerceAtLeast(480)
    val height = if (ratio >= 1f) (1920f / ratio).toInt().coerceAtLeast(480) else 1920
    val uri = Uri.parse(clip.sourceUri)
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        ?: error("Could not open the selected graphic.")
    require(options.outWidth > 0 && options.outHeight > 0) { "Selected graphic is not a valid image." }
    var sampleSize = 1
    while (options.outWidth / sampleSize > 2048 || options.outHeight / sampleSize > 2048) {
        sampleSize *= 2
    }
    val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    val source = context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, decodeOptions)
    } ?: error("Could not decode the selected graphic.")
    val file = File.createTempFile("klyro_graphic_layer_", ".png", context.cacheDir)
    try {
        val canvasBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            canvasBitmap.eraseColor(Color.TRANSPARENT)
            val canvas = Canvas(canvasBitmap)
            val maxGraphicWidth = width * 0.42f * clip.overlayScale.coerceIn(0.25f, 3f)
            val maxGraphicHeight = height * 0.42f * clip.overlayScale.coerceIn(0.25f, 3f)
            val fit = minOf(maxGraphicWidth / source.width, maxGraphicHeight / source.height)
            val drawWidth = source.width * fit
            val drawHeight = source.height * fit
            val centerX = width * (0.5f + studioOverlayPositionToNdc(clip.overlayPositionX) * 0.5f)
            val centerY = height * (0.5f - studioOverlayPositionToNdc(clip.overlayPositionY) * 0.5f)
            val destination = RectF(
                centerX - drawWidth / 2f, centerY - drawHeight / 2f,
                centerX + drawWidth / 2f, centerY + drawHeight / 2f
            )
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                // Opacity and fade alpha are applied once by StudioVideoCompositorSettings.
                alpha = 255
            }
            canvas.drawBitmap(source, null, destination, paint)
            FileOutputStream(file).use { output ->
                check(canvasBitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    "Could not render the graphic overlay."
                }
            }
        } finally {
            canvasBitmap.recycle()
        }
        temporaryFiles += file
        val mediaItem = MediaItem.Builder().setUri(Uri.fromFile(file))
            .setImageDurationMs(clip.timelineDurationMs).build()
        return EditedMediaItem.Builder(mediaItem)
            .setFrameRate(project.frameRate)
            .setEffects(Effects(emptyList(), listOf(
                Presentation.createForAspectRatio(ratio, Presentation.LAYOUT_SCALE_TO_FIT)
            )))
            .build()
    } catch (exception: Exception) {
        runCatching { file.delete() }
        throw exception
    } finally {
        source.recycle()
    }
}

/** Builds a synchronized overlay/caption/graphic sequence with transparent timeline gaps. */
private fun buildStudioTimedVisualSequence(
    context: Context,
    track: StudioTrack,
    exportDurationMs: Long,
    project: StudioProject,
    temporaryFiles: MutableList<File>
): EditedMediaItemSequence {
    require(studioTimedVisualTrackCanBeComposed(track, exportDurationMs)) {
        "${track.name} must contain non-overlapping, visible clips fully inside the video export range."
    }
    val items = mutableListOf<EditedMediaItem>()
    var cursorMs = 0L
    track.clips.sortedBy { it.timelineStartMs }.forEach { clip ->
        if (clip.timelineStartMs > cursorMs) {
            items += createStudioTransparentGapImage(
                context, clip.timelineStartMs - cursorMs, project.frameRate, temporaryFiles
            )
        }
        if (track.kind == StudioTrackKind.GRAPHIC) {
            items += renderStudioGraphicClip(context, clip, project, temporaryFiles)
        } else {
            items += renderStudioTextClip(context, clip, project, temporaryFiles)
        }
        cursorMs = clip.timelineEndMs
    }
    if (cursorMs < exportDurationMs) {
        items += createStudioTransparentGapImage(
            context, exportDurationMs - cursorMs, project.frameRate, temporaryFiles
        )
    }
    @Suppress("DEPRECATION")
    return EditedMediaItemSequence(items)
}

/** Builds one synchronized video-only sequence for a photo track, preserving timeline gaps. */
@OptIn(UnstableApi::class)
private fun buildStudioPhotoSequence(
    context: Context,
    track: StudioTrack,
    exportDurationMs: Long,
    project: StudioProject,
    targetAspectRatio: Float,
    temporaryFiles: MutableList<File>
): EditedMediaItemSequence {
    require(studioPhotoTrackCanBeComposed(track, exportDurationMs)) {
        "Photo track is outside the export range or contains overlapping clips."
    }
    val items = mutableListOf<EditedMediaItem>()
    var cursorMs = 0L
    track.clips.sortedBy { it.timelineStartMs }.forEach { clip ->
        if (clip.timelineStartMs > cursorMs) {
            items += createStudioBlackGapImage(context, clip.timelineStartMs - cursorMs, project.frameRate, temporaryFiles)
        }
        val mediaItem = MediaItem.Builder()
            .setUri(Uri.parse(clip.sourceUri))
            .setImageDurationMs(clip.timelineDurationMs)
            .build()
        val effects = mutableListOf<Effect>()
        if (clip.rotationDegrees % 360f != 0f) {
            effects += ScaleAndRotateTransformation.Builder()
                .setRotationDegrees(clip.rotationDegrees)
                .build()
        }
        effects += Presentation.createForAspectRatio(
            targetAspectRatio,
            Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
        )
        if (clip.overlayText.isNotBlank()) {
            val styledText = SpannableString(clip.overlayText)
            styledText.setSpan(
                ForegroundColorSpan(
                    Color.argb(
                        (Color.alpha(clip.overlayColorArgb) * clip.opacity.coerceIn(0f, 1f)).toInt(),
                        Color.red(clip.overlayColorArgb),
                        Color.green(clip.overlayColorArgb),
                        Color.blue(clip.overlayColorArgb)
                    )
                ), 0, styledText.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            styledText.setSpan(
                RelativeSizeSpan(clip.overlayScale), 0, styledText.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            val overlaySettings = StaticOverlaySettings.Builder()
                .setBackgroundFrameAnchor(
                    studioOverlayPositionToNdc(clip.overlayPositionX),
                    studioOverlayPositionToNdc(clip.overlayPositionY)
                )
                .setOverlayFrameAnchor(0f, 0f)
                .build()
            effects += OverlayEffect(
                listOf(TextOverlay.createStaticTextOverlay(styledText, overlaySettings))
            )
        }
        items += EditedMediaItem.Builder(mediaItem)
            .setFrameRate(project.frameRate)
            .setEffects(Effects(emptyList(), effects))
            .build()
        cursorMs = clip.timelineEndMs
    }
    if (cursorMs < exportDurationMs) {
        items += createStudioBlackGapImage(context, exportDurationMs - cursorMs, project.frameRate, temporaryFiles)
    }
    @Suppress("DEPRECATION")
    return EditedMediaItemSequence(items)
}

@OptIn(UnstableApi::class)
object StudioVideoExporter {
    suspend fun export(context: Context, project: StudioProject, clip: StudioClip): File =
        export(context, project, listOf(clip))

    suspend fun export(context: Context, project: StudioProject, clips: List<StudioClip>): File {
        project.requireValid()
        require(clips.isNotEmpty()) { "Add at least one video clip to export." }
        // The compositor resolves per-clip opacity at export presentation timestamps.
        require(studioVideoOverlaysHaveExportablePosition(clips)) {
            "Video export received an invalid text position. Reset the overlay position before exporting."
        }
        val videoTracks = project.tracks.filter { it.kind == StudioTrackKind.VIDEO }
        require(videoTracks.size == 1) {
            "Export currently requires exactly one base video track."
        }
        require(videoTracks.sumOf { it.clips.size } == clips.size &&
            videoTracks.flatMap { it.clips }.all { it.mediaType.startsWith("video/") }) {
            "Export requires all video clips to belong to the selected video track."
        }
        val trackIds = clips.map { it.trackId }.distinct()
        require(trackIds.size == 1) { "Sequential export requires all video clips on the same track." }
        val track = project.tracks.singleOrNull { it.id == trackIds.single() }
            ?: error("The video track could not be found.")
        require(studioVideoExportClipsMatchTrack(track, clips)) {
            "Export requires the exact, complete clip list from one video track. Refresh the project before exporting."
        }

        val ordered = clips.sortedBy { it.timelineStartMs }
        val exportDurationMs = ordered.last().timelineEndMs
        require(studioVideoTrackCanBeComposed(track, exportDurationMs)) {
            "Video clips must have valid source ranges and must not overlap on the timeline."
        }
        val audioTracks = studioAudioTracksForExport(project.tracks, exportDurationMs)

        val safeId = (project.id + "_" + ordered.joinToString("_") { it.id })
            .replace(Regex("[^A-Za-z0-9_-]"), "_").take(120)
        // Each export owns a unique cache target. A stable project/clip-only filename lets
        // two rapid exports race: the second can delete or overwrite the first export's file.
        val exportToken = UUID.randomUUID().toString().replace("-", "")
        val output = File(context.cacheDir, "klyro_creator_${safeId}_${exportToken}.mp4")
        if (output.exists()) check(output.delete()) { "Could not replace the previous export." }

        val targetAspectRatio = project.aspectRatio.split(":").let { parts ->
            require(parts.size == 2) { "The project aspect ratio is invalid." }
            parts[0].toFloat() / parts[1].toFloat()
        }
        val temporaryAudioFiles = mutableListOf<File>()
        val editedItems = mutableListOf<EditedMediaItem>()
        var videoCursorMs = 0L
        try {
            ordered.forEach { clip ->
                if (clip.timelineStartMs > videoCursorMs) {
                    editedItems += createStudioBlackGapImage(
                        context, clip.timelineStartMs - videoCursorMs, project.frameRate, temporaryAudioFiles
                    )
                }
            val mediaItem = MediaItem.Builder()
                .setUri(Uri.parse(clip.sourceUri))
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.sourceStartMs)
                        .setEndPositionMs(clip.sourceEndMs)
                        .build()
                )
                .build()

            val audioProcessors = mutableListOf<AudioProcessor>()
            val videoEffects = mutableListOf<Effect>()
            if (clip.playbackSpeed != 1f) {
                val speedProvider = object : SpeedProvider {
                    override fun getSpeed(timeUs: Long): Float = clip.playbackSpeed
                    override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
                }
                val hasAudio = withContext(Dispatchers.IO) {
                    runCatching {
                        val retriever = MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(context, Uri.parse(clip.sourceUri))
                            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
                        } finally {
                            runCatching { retriever.release() }
                        }
                    }.getOrDefault(true)
                }
                if (hasAudio) {
                    @Suppress("DEPRECATION")
                    val speedEffects = Effects.createExperimentalSpeedChangingEffect(speedProvider)
                    audioProcessors += speedEffects.first
                    videoEffects += speedEffects.second
                } else {
                    videoEffects += SpeedChangeEffect(speedProvider)
                }
            }

            val gain = if (clip.muted || track.muted) 0f else clip.volume
            if (gain != 1f) {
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
            videoEffects += Presentation.createForAspectRatio(
                targetAspectRatio,
                Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
            )
            if (clip.overlayText.isNotBlank()) {
                val styledText = SpannableString(clip.overlayText)
                styledText.setSpan(
                    ForegroundColorSpan(
                    Color.argb(
                        (Color.alpha(clip.overlayColorArgb) * clip.opacity.coerceIn(0f, 1f)).toInt(),
                        Color.red(clip.overlayColorArgb),
                        Color.green(clip.overlayColorArgb),
                        Color.blue(clip.overlayColorArgb)
                    )
                ),
                    0,
                    styledText.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                styledText.setSpan(
                    RelativeSizeSpan(clip.overlayScale),
                    0,
                    styledText.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                val overlaySettings = StaticOverlaySettings.Builder()
                    .setBackgroundFrameAnchor(
                        studioOverlayPositionToNdc(clip.overlayPositionX),
                        studioOverlayPositionToNdc(clip.overlayPositionY)
                    )
                    .setOverlayFrameAnchor(0f, 0f)
                    .build()
                videoEffects += OverlayEffect(
                    listOf(TextOverlay.createStaticTextOverlay(styledText, overlaySettings))
                )
            }
            editedItems += EditedMediaItem.Builder(mediaItem)
                .setEffects(Effects(audioProcessors, videoEffects))
                .build()
                videoCursorMs = clip.timelineEndMs
            }
        } catch (exception: Exception) {
            cleanupStudioAudioTemporaryFiles(temporaryAudioFiles)
            throw exception
        }

        @Suppress("DEPRECATION")
        val sequence = EditedMediaItemSequence(editedItems)
        val audioSequences = try {
            audioTracks.map { audioTrack ->
                buildStudioAudioSequence(
                    context, audioTrack, ordered.last().timelineEndMs, temporaryAudioFiles
                )
            }
        } catch (exception: Exception) {
            cleanupStudioAudioTemporaryFiles(temporaryAudioFiles)
            throw exception
        }
        val composition = try {
            // Build and validate every visual sequence inside the cleanup boundary:
            // photo-gap PNGs may already exist if a later photo track is rejected.
            val visualTrackIds = studioVisualTrackIdsForComposition(project)
            require(visualTrackIds.firstOrNull() == track.id) {
                "The base video track must be the first populated visual track."
            }
            val visualSequences = listOf(sequence) + visualTrackIds.drop(1).map { id ->
                val visualTrack = project.tracks.single { it.id == id }
                when (visualTrack.kind) {
                    StudioTrackKind.PHOTO -> {
                        require(studioPhotoTrackCanBeComposed(visualTrack, ordered.last().timelineEndMs)) {
                            "Photo tracks must contain non-overlapping image clips fully inside the video export range."
                        }
                        buildStudioPhotoSequence(
                            context, visualTrack, ordered.last().timelineEndMs, project,
                            targetAspectRatio, temporaryAudioFiles
                        )
                    }
                    StudioTrackKind.OVERLAY, StudioTrackKind.CAPTION, StudioTrackKind.GRAPHIC ->
                        buildStudioTimedVisualSequence(
                            context, visualTrack, ordered.last().timelineEndMs, project, temporaryAudioFiles
                        )
                    else -> error("Unsupported visual track kind: ${visualTrack.kind}")
                }
            }
            Composition.Builder(visualSequences + audioSequences)
                .setVideoCompositorSettings(StudioVideoCompositorSettings(project, visualTrackIds))
                .build()
        } catch (exception: Exception) {
            cleanupStudioAudioTemporaryFiles(temporaryAudioFiles)
            throw exception
        }
        return suspendCancellableCoroutine { continuation ->
            val transformer = Transformer.Builder(context.applicationContext)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        // Always release generated silence files, even if the caller cancelled
                        // while Transformer was finishing its completion callback.
                        cleanupStudioAudioTemporaryFiles(temporaryAudioFiles)
                        if (continuation.isActive) {
                            if (output.isFile && output.length() > 0L) continuation.resume(output)
                            else {
                                output.delete()
                                continuation.resumeWithException(IllegalStateException("Video export produced an empty file."))
                            }
                        }
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        output.delete()
                        cleanupStudioAudioTemporaryFiles(temporaryAudioFiles)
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
                    cleanupStudioAudioTemporaryFiles(temporaryAudioFiles)
                }
            }
            try {
                transformer.start(composition, output.absolutePath)
            } catch (exception: Exception) {
                output.delete()
                cleanupStudioAudioTemporaryFiles(temporaryAudioFiles)
                if (continuation.isActive) continuation.resumeWithException(exception)
            }
        }
    }
}

package com.alonenitin.mytube.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * On-device still-image export for a single photo clip.
 * Applies the project's aspect-ratio crop and clip rotation; leaves the source untouched.
 */
object StudioPhotoExporter {
    fun export(context: Context, project: StudioProject, clip: StudioClip): File {
        project.requireValid()
        require(clip.mediaType.startsWith("image/")) { "Only still photos can be exported by this exporter." }
        val sourceUri = Uri.parse(clip.sourceUri)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(sourceUri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        } ?: error("Could not read the selected photo.")
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "The selected photo has invalid image dimensions." }
        // Decode at a bounded working size so very large camera photos do not exhaust app memory.
        val decodeOptions = BitmapFactory.Options().apply {
            var sample = 1
            while (max(bounds.outWidth / (sample * 2), bounds.outHeight / (sample * 2)) >= 4320) {
                sample *= 2
            }
            inSampleSize = sample
        }
        val decoded = context.contentResolver.openInputStream(sourceUri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOptions)
        } ?: error("Could not decode the selected photo.")
        // Respect the camera orientation tag before applying the user's own rotation.
        val exifRotation = runCatching {
            context.contentResolver.openInputStream(sourceUri)?.use { ExifInterface(it).rotationDegrees }
        }.getOrNull() ?: 0

        val destination = File(context.cacheDir, "klyro_creator_${project.id}_${clip.id}.jpg")
        var exportSucceeded = false
        var working: Bitmap = decoded
        var croppedForCleanup: Bitmap? = null
        var outputForCleanup: Bitmap? = null
        try {
            val rotation = ((exifRotation + clip.rotationDegrees) % 360f + 360f) % 360f
            if (rotation != 0f) {
                val matrix = Matrix().apply { postRotate(rotation) }
                val rotated = Bitmap.createBitmap(working, 0, 0, working.width, working.height, matrix, true)
                if (rotated !== working) {
                    if (working !== decoded) working.recycle()
                    working = rotated
                }
            }

            val ratioParts = project.aspectRatio.split(":")
            val targetRatio = ratioParts[0].toFloat() / ratioParts[1].toFloat()
            val sourceRatio = working.width.toFloat() / working.height.toFloat()
            val cropWidth: Int
            val cropHeight: Int
            if (sourceRatio > targetRatio) {
                cropHeight = working.height
                cropWidth = max(1, (cropHeight * targetRatio).toInt()).coerceAtMost(working.width)
            } else {
                cropWidth = working.width
                cropHeight = max(1, (cropWidth / targetRatio).toInt()).coerceAtMost(working.height)
            }
            val left = (working.width - cropWidth) / 2
            val top = (working.height - cropHeight) / 2
            val cropped = Bitmap.createBitmap(working, left, top, cropWidth, cropHeight)
            croppedForCleanup = cropped
            val output = if (cropped.width > 2160 || cropped.height > 2160) {
                val scale = min(2160f / cropped.width, 2160f / cropped.height)
                Bitmap.createScaledBitmap(cropped, (cropped.width * scale).toInt(), (cropped.height * scale).toInt(), true)
            } else cropped
            outputForCleanup = output

            if (clip.overlayText.isNotBlank()) {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = clip.overlayColorArgb
                    textSize = 64f * clip.overlayScale
                    textAlign = Paint.Align.CENTER
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    setShadowLayer(5f, 1f, 2f, 0x99000000.toInt())
                }
                val maxLineWidth = output.width * 0.86f
                val words = clip.overlayText.split(Regex("\\s+")).filter { it.isNotEmpty() }
                val lines = mutableListOf<String>()
                var line = ""
                words.forEach { word ->
                    val candidate = if (line.isEmpty()) word else "$line $word"
                    if (line.isNotEmpty() && paint.measureText(candidate) > maxLineWidth) {
                        lines += line
                        line = word
                    } else line = candidate
                }
                if (line.isNotEmpty()) lines += line
                val lineHeight = paint.fontSpacing
                val centerX = output.width * (0.5f + clip.overlayPositionX * 0.45f)
                val centerY = output.height * (0.5f + clip.overlayPositionY * 0.45f)
                var baseline = centerY - (lines.size * lineHeight) / 2f - paint.ascent()
                val canvas = Canvas(output)
                lines.forEach { textLine ->
                    canvas.drawText(textLine, centerX, baseline, paint)
                    baseline += lineHeight
                }
            }

            FileOutputStream(destination).use { stream ->
                check(output.compress(Bitmap.CompressFormat.JPEG, 94, stream)) { "Photo export failed." }
                stream.flush()
            }
            exportSucceeded = true
            return destination
        } finally {
            if (!exportSucceeded && destination.exists()) destination.delete()
            outputForCleanup?.let { if (it !== croppedForCleanup && it !== working && it !== decoded) it.recycle() }
            croppedForCleanup?.let { if (it !== working && it !== decoded) it.recycle() }
            if (working !== decoded) working.recycle()
            decoded.recycle()
        }
    }
}

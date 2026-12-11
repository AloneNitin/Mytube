package com.alonenitin.mytube.editor

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale

/**
 * Builds an audio-only sequence. Timeline gaps are represented by valid silent
 * PCM WAV items because Media3 1.5.1 sequences concatenate EditedMediaItems.
 */
@UnstableApi
internal fun buildStudioAudioSequence(
    context: Context,
    track: StudioTrack,
    videoDurationMs: Long,
    temporaryFiles: MutableList<File>
): EditedMediaItemSequence {
    require(track.kind == StudioTrackKind.AUDIO || track.kind == StudioTrackKind.VOICEOVER) {
        "Only audio and voiceover tracks can be mixed with video."
    }
    val clips = track.clips.sortedBy { it.timelineStartMs }
        .filter { it.timelineStartMs < videoDurationMs }
    require(clips.isNotEmpty()) { "Audio track ${track.name} has no clips inside the video duration." }

    val items = mutableListOf<EditedMediaItem>()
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
        if (startMs > cursorMs) {
            val gapFile = createSilentWav(context, startMs - cursorMs)
            temporaryFiles += gapFile
            items += EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(gapFile)))
                .setRemoveVideo(true)
                .build()
        }
        val exportRange = studioAudioExportRange(clip, videoDurationMs)
            ?: error("Audio clip ${clip.id} has no valid source range inside the export duration.")
        val mediaItem = MediaItem.Builder()
            .setUri(Uri.parse(clip.sourceUri))
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(exportRange.sourceStartMs)
                    .setEndPositionMs(exportRange.sourceEndMs)
                    .build()
            )
            .build()
        val gain = if (track.muted || clip.muted) 0f else clip.volume
        val processors = if (gain == 1f) emptyList() else listOf(createStudioGainProcessor(gain))
        items += EditedMediaItem.Builder(mediaItem)
            .setRemoveVideo(true)
            .setEffects(Effects(processors, emptyList()))
            .build()
        cursorMs = startMs + exportRange.timelineDurationMs
    }
    require(items.isNotEmpty()) { "Audio track ${track.name} has no exportable audio." }
    @Suppress("DEPRECATION")
    return EditedMediaItemSequence(items)
}

/**
 * Computes a PCM WAV payload size aligned to a complete sample frame.
 * WAV block alignment is channels * bytesPerSample; an unaligned data chunk can
 * be rejected by media parsers for otherwise valid timeline gaps.
 */
internal fun studioPcmSilenceDataBytes(durationMs: Long): Long {
    require(durationMs > 0L) { "Audio timeline gap must be positive." }
    val sampleRate = 44_100L
    val blockAlign = 2L * 2L
    val rawBytes = try {
        Math.multiplyExact(Math.multiplyExact(durationMs, sampleRate), blockAlign) / 1_000L
    } catch (_: ArithmeticException) {
        throw IllegalArgumentException("Audio timeline gap is too long to represent as a WAV silence segment.")
    }
    val alignedBytes = rawBytes - rawBytes % blockAlign
    require(alignedBytes in blockAlign..(Int.MAX_VALUE.toLong() - 36L)) {
        "Audio timeline gap is too long to represent as a WAV silence segment."
    }
    return alignedBytes
}

/** Creates a small-header, sparse PCM silence file for an exact timeline gap. */
private fun createSilentWav(context: Context, durationMs: Long): File {
    val sampleRate = 44_100
    val channels = 2
    val bytesPerSample = 2
    val dataBytesLong = studioPcmSilenceDataBytes(durationMs)
    require(dataBytesLong in 1L..(Int.MAX_VALUE.toLong() - 36L)) {
        "Audio timeline gap is too long to represent as a WAV silence segment."
    }
    val dataBytes = dataBytesLong.toInt()
    val file = File.createTempFile("klyro_silence_", ".wav", context.cacheDir)
    try {
        RandomAccessFile(file, "rw").use { wav ->
            wav.writeBytes("RIFF")
            wav.writeIntLE(36 + dataBytes)
            wav.writeBytes("WAVE")
            wav.writeBytes("fmt ")
            wav.writeIntLE(16)
            wav.writeShortLE(1)
            wav.writeShortLE(channels)
            wav.writeIntLE(sampleRate)
            wav.writeIntLE(sampleRate * channels * bytesPerSample)
            wav.writeShortLE(channels * bytesPerSample)
            wav.writeShortLE(bytesPerSample * 8)
            wav.writeBytes("data")
            wav.writeIntLE(dataBytes)
            wav.setLength(44L + dataBytes)
        }
        return file
    } catch (exception: Exception) {
        // Do not leave a corrupt partial WAV in the cache if header creation or sizing fails.
        runCatching { file.delete() }
        throw exception
    }
}

private fun RandomAccessFile.writeIntLE(value: Int) {
    write(value and 0xff)
    write((value ushr 8) and 0xff)
    write((value ushr 16) and 0xff)
    write((value ushr 24) and 0xff)
}

private fun RandomAccessFile.writeShortLE(value: Int) {
    write(value and 0xff)
    write((value ushr 8) and 0xff)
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


/** Removes temporary silence WAVs after the Transformer no longer needs them. */
internal fun cleanupStudioAudioTemporaryFiles(files: List<File>) {
    files.forEach { file -> runCatching { if (file.exists()) file.delete() } }
}

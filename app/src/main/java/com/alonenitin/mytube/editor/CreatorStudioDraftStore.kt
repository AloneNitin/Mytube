package com.alonenitin.mytube.editor

import android.content.Context
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.OutputStream

/** Small versioned, atomic local store for non-destructive Creator Studio projects. */
object CreatorStudioDraftStore {
    private const val FORMAT_VERSION = 3
    private const val MAX_TRACKS = 100
    private const val MAX_CLIPS_PER_TRACK = 2_000
    private const val MAX_STRING_LENGTH = 16_384
    private const val MAX_WRITE_UTF_BYTES = 65_535
    private const val MAX_DRAFT_FILE_BYTES = 64L * 1024L * 1024L

    /** Stops oversized drafts while serializing, rather than after consuming disk space. */
    private class LimitedOutputStream(
        output: OutputStream,
        private val limitBytes: Long
    ) : FilterOutputStream(output) {
        private var writtenBytes = 0L

        private fun reserve(byteCount: Int) {
            require(byteCount >= 0 && byteCount.toLong() <= limitBytes - writtenBytes) {
                "Draft is larger than the supported local storage limit."
            }
            writtenBytes += byteCount.toLong()
        }

        override fun write(value: Int) {
            reserve(1)
            out.write(value)
        }

        override fun write(buffer: ByteArray, offset: Int, length: Int) {
            require(offset >= 0 && length >= 0 && offset <= buffer.size - length) {
                "Invalid draft write range."
            }
            reserve(length)
            out.write(buffer, offset, length)
        }
    }

    private fun validateDraftString(value: String, label: String) {
        require(value.length <= MAX_STRING_LENGTH) { "$label is too long to save in this draft." }
        require(value.toByteArray(Charsets.UTF_8).size <= MAX_WRITE_UTF_BYTES) {
            "$label exceeds the draft storage limit."
        }
    }

    private fun validateSerializedStrings(project: StudioProject) {
        validateDraftString(project.id, "Project ID")
        validateDraftString(project.title, "Project title")
        validateDraftString(project.aspectRatio, "Aspect ratio")
        project.tracks.forEach { track ->
            validateDraftString(track.id, "Track ID")
            validateDraftString(track.kind.name, "Track type")
            validateDraftString(track.name, "Track name")
            track.clips.forEach { clip ->
                validateDraftString(clip.id, "Clip ID")
                validateDraftString(clip.trackId, "Clip track ID")
                validateDraftString(clip.sourceUri, "Media URI")
                validateDraftString(clip.mediaType, "Media type")
                validateDraftString(clip.overlayText, "Overlay text")
                validateDraftString(clip.transitionType.name, "Transition type")
            }
        }
    }

    data class DraftInfo(val id: String, val title: String, val updatedAtMs: Long)

    private fun directory(context: Context): File {
        val directory = File(context.filesDir, "creator_studio_drafts")
        if (!directory.exists() && !directory.mkdirs()) {
            error("Could not create the Creator Studio draft directory.")
        }
        require(directory.isDirectory) { "Creator Studio draft storage is not a directory." }
        return directory
    }

    private fun fileFor(context: Context, id: String): File {
        require(id.matches(Regex("[A-Za-z0-9_-]{1,120}"))) { "Invalid draft ID." }
        return File(directory(context), "$id.kstudio")
    }

    @Synchronized
    fun save(context: Context, project: StudioProject) {
        project.requireValid()
        validateSerializedStrings(project)
        val target = fileFor(context, project.id)
        val temporary = File(target.parentFile, target.name + ".tmp")
        try {
            DataOutputStream(BufferedOutputStream(LimitedOutputStream(FileOutputStream(temporary), MAX_DRAFT_FILE_BYTES))).use { out ->
                out.writeInt(FORMAT_VERSION)
                out.writeUTF(project.id)
                out.writeUTF(project.title)
                out.writeUTF(project.aspectRatio)
                out.writeInt(project.frameRate)
                out.writeLong(project.updatedAtMs)
                require(project.tracks.size <= MAX_TRACKS) { "Too many tracks in this draft." }
                out.writeInt(project.tracks.size)
                project.tracks.forEach { track ->
                    out.writeUTF(track.id)
                    out.writeUTF(track.kind.name)
                    out.writeUTF(track.name)
                    out.writeBoolean(track.muted)
                    out.writeBoolean(track.locked)
                    require(track.clips.size <= MAX_CLIPS_PER_TRACK) { "Too many clips in this draft." }
                    out.writeInt(track.clips.size)
                    track.clips.forEach { clip ->
                        out.writeUTF(clip.id)
                        out.writeUTF(clip.trackId)
                        out.writeUTF(clip.sourceUri)
                        out.writeUTF(clip.mediaType)
                        out.writeLong(clip.timelineStartMs)
                        out.writeLong(clip.sourceStartMs)
                        out.writeLong(clip.sourceEndMs)
                        out.writeFloat(clip.playbackSpeed)
                        out.writeFloat(clip.volume)
                        out.writeBoolean(clip.muted)
                        out.writeFloat(clip.opacity)
                        out.writeFloat(clip.rotationDegrees)
                        out.writeUTF(clip.overlayText)
                        out.writeInt(clip.overlayColorArgb)
                        out.writeFloat(clip.overlayPositionX)
                        out.writeFloat(clip.overlayPositionY)
                        out.writeFloat(clip.overlayScale)
                        out.writeUTF(clip.transitionType.name)
                        out.writeLong(clip.transitionDurationMs)
                    }
                }
                out.flush()
            }
            require(temporary.length() in 1L..MAX_DRAFT_FILE_BYTES) {
                "Draft is larger than the supported local storage limit."
            }
            // Resolve an interrupted earlier save without discarding the only known-good copy.
            val backup = File(target.parentFile, target.name + ".bak")
            if (backup.exists()) {
                if (target.exists()) {
                    val primaryIsValid = runCatching { readDraftFile(target, project.id) }.isSuccess
                    if (primaryIsValid) {
                        if (!backup.delete()) error("Could not clear the previous draft backup.")
                    } else {
                        val backupIsValid = runCatching { readDraftFile(backup, project.id) }.isSuccess
                        if (!backupIsValid) {
                            error("Both the saved draft and its backup are damaged; neither was overwritten.")
                        }
                        val corrupt = File(target.parentFile, target.name + ".corrupt")
                        if (corrupt.exists() && !corrupt.delete()) {
                            error("Could not preserve the damaged draft before recovery.")
                        }
                        if (!target.renameTo(corrupt)) error("Could not move the damaged draft aside.")
                        if (!backup.renameTo(target)) {
                            corrupt.renameTo(target)
                            error("Could not restore the last good draft backup.")
                        }
                    }
                } else {
                    val backupIsValid = runCatching { readDraftFile(backup, project.id) }.isSuccess
                    if (!backupIsValid || !backup.renameTo(target)) {
                        error("The interrupted draft backup could not be safely restored.")
                    }
                }
            }
            val hadPreviousDraft = target.exists()
            if (hadPreviousDraft && !target.renameTo(backup)) {
                error("Could not preserve the previous draft before saving.")
            }
            if (!temporary.renameTo(target)) {
                if (hadPreviousDraft && backup.exists()) backup.renameTo(target)
                error("Could not finish saving the draft; the previous draft was restored when possible.")
            }
            if (backup.exists()) backup.delete()
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    private fun readDraftFile(file: File, expectedId: String): StudioProject {
        require(file.isFile && file.length() in 1L..MAX_DRAFT_FILE_BYTES) {
            "Draft file is missing, empty, or larger than the supported limit."
        }
        return DataInputStream(BufferedInputStream(FileInputStream(file))).use { input ->
            val formatVersion = input.readInt()
            require(formatVersion in 1..FORMAT_VERSION) { "This draft uses an unsupported format." }
            val projectId = input.readUTF()
            require(projectId == expectedId) { "Draft ID does not match its file name." }
            val title = input.readUTF()
            val ratio = input.readUTF()
            val frameRate = input.readInt()
            val updatedAt = input.readLong()
            val trackCount = input.readInt()
            require(trackCount in 0..MAX_TRACKS) { "Draft track count is invalid." }
            val tracks = List(trackCount) {
                val trackId = input.readUTF()
                val kind = StudioTrackKind.valueOf(input.readUTF())
                val name = input.readUTF()
                val muted = input.readBoolean()
                val locked = input.readBoolean()
                val clipCount = input.readInt()
                require(clipCount in 0..MAX_CLIPS_PER_TRACK) { "Draft clip count is invalid." }
                val clips = List(clipCount) {
                    StudioClip(
                        id = input.readUTF(),
                        trackId = input.readUTF(),
                        sourceUri = input.readUTF(),
                        mediaType = input.readUTF(),
                        timelineStartMs = input.readLong(),
                        sourceStartMs = input.readLong(),
                        sourceEndMs = input.readLong(),
                        playbackSpeed = input.readFloat(),
                        volume = input.readFloat(),
                        muted = input.readBoolean(),
                        opacity = input.readFloat(),
                        rotationDegrees = input.readFloat(),
                        overlayText = if (formatVersion >= 2) input.readUTF() else "",
                        overlayColorArgb = if (formatVersion >= 2) input.readInt() else -1,
                        overlayPositionX = if (formatVersion >= 2) input.readFloat() else 0f,
                        overlayPositionY = if (formatVersion >= 2) input.readFloat() else 0.72f,
                        overlayScale = if (formatVersion >= 2) input.readFloat() else 1f,
                        transitionType = if (formatVersion >= 3) StudioTransitionType.valueOf(input.readUTF()) else StudioTransitionType.NONE,
                        transitionDurationMs = if (formatVersion >= 3) input.readLong() else 0L
                    )
                }
                StudioTrack(trackId, kind, name, muted, locked, clips)
            }
            require(input.read() == -1) { "Draft contains unexpected trailing data." }
            val project = StudioProject(projectId, title, ratio, frameRate, tracks, updatedAt).requireValid()
            validateSerializedStrings(project)
            project
        }
    }

    @Synchronized
    fun load(context: Context, id: String): StudioProject? {
        val file = fileFor(context, id)
        val backup = File(file.parentFile, file.name + ".bak")
        val primary = runCatching { readDraftFile(file, id) }
        if (primary.isSuccess) return primary.getOrThrow()
        if (!backup.isFile) {
            if (!file.exists()) return null
            throw primary.exceptionOrNull() ?: IllegalStateException("Draft could not be read.")
        }

        // A completed backup is more valuable than a corrupt or truncated primary.
        val recovered = runCatching { readDraftFile(backup, id) }
        if (recovered.isFailure) {
            throw primary.exceptionOrNull() ?: recovered.exceptionOrNull()
                ?: IllegalStateException("Draft and backup could not be read.")
        }
        if (file.exists()) {
            val corrupt = File(file.parentFile, file.name + ".corrupt")
            if (corrupt.exists()) corrupt.delete()
            if (!file.renameTo(corrupt)) return recovered.getOrThrow()
        }
        if (!backup.renameTo(file)) {
            val corrupt = File(file.parentFile, file.name + ".corrupt")
            if (corrupt.exists() && !file.exists()) corrupt.renameTo(file)
        }
        return recovered.getOrThrow()
    }

    @Synchronized
    fun list(context: Context): List<DraftInfo> {
        val files = directory(context).listFiles().orEmpty()
        // A process may stop after moving the previous draft to .bak. Recover it
        // before filtering the visible draft list, otherwise it would disappear.
        files.filter { it.isFile && it.name.endsWith(".kstudio.bak") }.forEach { backup ->
            val id = backup.name.removeSuffix(".kstudio.bak")
            val target = runCatching { fileFor(context, id) }.getOrNull() ?: return@forEach
            if (!target.exists()) backup.renameTo(target)
            // Keep the backup when a primary exists: load() validates it and can
            // restore it if the primary is corrupt or truncated.
        }
        return directory(context).listFiles().orEmpty()
            .filter { it.isFile && it.extension == "kstudio" }
            .mapNotNull { file ->
                runCatching { load(context, file.nameWithoutExtension) }.getOrNull()?.let {
                    DraftInfo(it.id, it.title, it.updatedAtMs)
                }
            }
            .sortedByDescending { it.updatedAtMs }
    }

    @Synchronized
    fun delete(context: Context, id: String): Boolean {
        val file = fileFor(context, id)
        val backup = File(file.parentFile, file.name + ".bak")
        val temporary = File(file.parentFile, file.name + ".tmp")
        val corrupt = File(file.parentFile, file.name + ".corrupt")
        val results = listOf(file, backup, temporary, corrupt).map { candidate ->
            !candidate.exists() || candidate.delete()
        }
        return results.all { it }
    }
}

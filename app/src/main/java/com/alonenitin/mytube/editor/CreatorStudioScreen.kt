package com.alonenitin.mytube.editor

import android.content.Intent
import android.media.MediaMetadataRetriever
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.runtime.DisposableEffect
import androidx.media3.common.MediaItem
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * First interactive native Creator Studio surface.
 *
 * Editing operations update the in-memory project and are returned through onProjectChange.
 * This screen deliberately does not publish or overwrite the source media.
 */
@Composable
fun CreatorStudioScreen(
    project: StudioProject,
    onProjectChange: (StudioProject) -> Unit,
    onCancel: () -> Unit,
    onSaveDraft: (StudioProject) -> Unit,
    onContinue: (StudioProject) -> Unit,
    modifier: Modifier = Modifier
) {
    var working by remember(project.id) { mutableStateOf(project) }
    var history by remember(project.id) { mutableStateOf(StudioEditHistory(project)) }
    var selectedClipId by remember(project.id) {
        mutableStateOf(project.tracks.flatMap { it.clips }.firstOrNull()?.id)
    }
    var notice by remember(project.id) { mutableStateOf("Edits are non-destructive until you export.") }
    var timelineZoom by remember(project.id) { mutableStateOf(1f) }
    var playheadMs by remember(project.id) { mutableStateOf(0L) }
    var pendingAddKind by remember(project.id) { mutableStateOf(StudioTrackKind.VIDEO) }
    val appContext = LocalContext.current
    val scope = rememberCoroutineScope()
    fun update(next: StudioProject, message: String) {
        working = next.copy(updatedAtMs = System.currentTimeMillis())
        history = recordStudioEdit(history, working)
        onProjectChange(working)
        notice = message
    }

    val mediaAddPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            val kind = pendingAddKind
            val current = working
            val existingTrack = current.tracks.firstOrNull { it.kind == kind }
            if (existingTrack?.locked == true) {
                notice = "Unlock the $kind track before adding media."
                return@launch
            }
            val trackId = existingTrack?.id ?: "track_${UUID.randomUUID()}"
            var cursorMs = existingTrack?.clips?.maxOfOrNull { it.timelineEndMs } ?: 0L
            val addedClips = mutableListOf<StudioClip>()
            var skippedForTimeline = 0
            for (uri in uris) {
                runCatching {
                    appContext.contentResolver.takePersistableUriPermission(
                        uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                val mime = runCatching { appContext.contentResolver.getType(uri).orEmpty() }.getOrDefault("")
                val accepted = when (kind) {
                    StudioTrackKind.VIDEO -> mime.startsWith("video/")
                    StudioTrackKind.AUDIO, StudioTrackKind.VOICEOVER -> mime.startsWith("audio/")
                    StudioTrackKind.PHOTO, StudioTrackKind.GRAPHIC -> mime.startsWith("image/")
                    else -> false
                }
                if (!accepted) continue
                val durationMs = if (kind == StudioTrackKind.PHOTO) 5_000L else withContext(Dispatchers.IO) {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(appContext, uri)
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                            ?.toLongOrNull()?.coerceAtLeast(1_000L) ?: 5_000L
                    } catch (_: Exception) {
                        5_000L
                    } finally {
                        runCatching { retriever.release() }
                    }
                }
                val safeEndMs = studioSafeTimelineEndMs(cursorMs, durationMs)
                if (safeEndMs == null) {
                    skippedForTimeline++
                    continue
                }
                val clip = StudioClip(
                    id = "clip_${UUID.randomUUID()}",
                    trackId = trackId,
                    sourceUri = uri.toString(),
                    mediaType = mime,
                    timelineStartMs = cursorMs,
                    sourceStartMs = 0L,
                    sourceEndMs = durationMs
                )
                addedClips += clip
                cursorMs = safeEndMs
            }
            if (addedClips.isEmpty()) {
                notice = "No compatible media was selected for the $kind track."
                return@launch
            }
            val updatedTracks = if (existingTrack == null) {
                current.tracks + StudioTrack(
                    id = trackId,
                    kind = kind,
                    name = when (kind) {
                        StudioTrackKind.VIDEO -> "Video"
                        StudioTrackKind.AUDIO -> "Music"
                        StudioTrackKind.VOICEOVER -> "Voiceover"
                        StudioTrackKind.PHOTO -> "Photos"
                        StudioTrackKind.GRAPHIC -> "Graphics"
                        else -> kind.name
                    },
                    clips = addedClips
                )
            } else {
                current.tracks.map { track ->
                    if (track.id == trackId) track.copy(clips = track.clips + addedClips) else track
                }
            }
            val skippedMessage = if (skippedForTimeline > 0) " Skipped $skippedForTimeline item(s) because the timeline limit was reached." else ""
            update(current.copy(tracks = updatedTracks), "Added ${addedClips.size} item(s) to the $kind track.$skippedMessage")
            if (kind == StudioTrackKind.VIDEO || kind == StudioTrackKind.PHOTO ||
                kind == StudioTrackKind.GRAPHIC) {
                selectedClipId = addedClips.first().id
            } else if (selectedClipId == null || updatedTracks.none { track ->
                    track.clips.any { it.id == selectedClipId } &&
                        (track.kind == StudioTrackKind.VIDEO || track.kind == StudioTrackKind.PHOTO ||
                            track.kind == StudioTrackKind.GRAPHIC)
                }) {
                selectedClipId = updatedTracks.firstOrNull {
                    it.kind == StudioTrackKind.VIDEO || it.kind == StudioTrackKind.PHOTO
                }?.clips?.firstOrNull()?.id
            }
        }
    }
    val selectedClip = working.tracks.asSequence().flatMap { it.clips.asSequence() }
        .firstOrNull { it.id == selectedClipId }
    val selectedTrack = working.tracks.firstOrNull { it.id == selectedClip?.trackId }
    val timelineBaseClip = working.tracks
        .filter { it.kind == StudioTrackKind.VIDEO || it.kind == StudioTrackKind.PHOTO }
        .asSequence().flatMap { it.clips.asSequence() }
        .firstOrNull { playheadMs >= it.timelineStartMs && playheadMs < it.timelineEndMs }
    val firstBaseClip = working.tracks.firstOrNull { it.kind == StudioTrackKind.VIDEO }?.clips?.firstOrNull()
        ?: working.tracks.firstOrNull { it.kind == StudioTrackKind.PHOTO }?.clips?.firstOrNull()
    val previewClip = timelineBaseClip ?: firstBaseClip
    val activeTimedVisualClips = working.tracks
        .filter { it.kind == StudioTrackKind.OVERLAY ||
            it.kind == StudioTrackKind.CAPTION || it.kind == StudioTrackKind.GRAPHIC }
        .flatMap { track -> track.clips.filter {
            it.opacity > 0f && playheadMs >= it.timelineStartMs && playheadMs < it.timelineEndMs
        }.map { clip -> track.kind to clip } }
    val activeTextOverlays = activeTimedVisualClips
        .filter { it.first == StudioTrackKind.OVERLAY || it.first == StudioTrackKind.CAPTION }
        .map { it.second }
        .filter { it.overlayText.isNotBlank() }
    val activeGraphicOverlays = activeTimedVisualClips
        .filter { it.first == StudioTrackKind.GRAPHIC }
        .map { it.second }
    val baseClipTextOverlay = timelineBaseClip?.takeIf {
        it.opacity > 0f && it.overlayText.isNotBlank() &&
            playheadMs >= it.timelineStartMs && playheadMs < it.timelineEndMs
    }
    fun addTextLayer(kind: StudioTrackKind) {
        val existing = working.tracks.firstOrNull { it.kind == kind }
        if (existing?.locked == true) {
            notice = "Unlock the $kind track before adding text."
            return
        }
        val trackId = existing?.id ?: "track_${UUID.randomUUID()}"
        val startMs = existing?.clips?.maxOfOrNull { it.timelineEndMs } ?: 0L
        if (studioSafeTimelineEndMs(startMs, 3_000L) == null) {
            notice = "The timeline limit was reached."
            return
        }
        val clipId = "clip_${UUID.randomUUID()}"
        val clip = StudioClip(
            id = clipId, trackId = trackId,
            sourceUri = "klyro://studio-text/$clipId", mediaType = "text/plain",
            timelineStartMs = startMs, sourceStartMs = 0L, sourceEndMs = 3_000L,
            overlayText = if (kind == StudioTrackKind.CAPTION) "Your caption" else "Your text",
            overlayPositionY = if (kind == StudioTrackKind.CAPTION) 0.72f else 0f
        )
        val nextTracks = if (existing == null) {
            working.tracks + StudioTrack(
                id = trackId, kind = kind,
                name = if (kind == StudioTrackKind.CAPTION) "Captions" else "Text overlays",
                clips = listOf(clip)
            )
        } else working.tracks.map { track ->
            if (track.id == trackId) track.copy(clips = track.clips + clip) else track
        }
        update(working.copy(tracks = nextTracks), "Added a 3-second $kind layer. Select it on the timeline to edit.")
        selectedClipId = clipId
    }
    val previewAspectRatio = working.aspectRatio.split(":").let { it[0].toFloat() / it[1].toFloat() }

    fun undo() {
        val previous = undoStudioEdit(history) ?: return
        history = previous
        working = previous.present
        onProjectChange(working)
        notice = "Last edit undone."
    }

    fun redo() {
        val next = redoStudioEdit(history) ?: return
        history = next
        working = next.present
        onProjectChange(working)
        notice = "Edit restored."
    }

    fun resizeTimedVisualClip(deltaMs: Long) {
        val clip = selectedClip ?: return
        val track = selectedTrack ?: return
        if (track.kind !in setOf(StudioTrackKind.OVERLAY, StudioTrackKind.CAPTION, StudioTrackKind.GRAPHIC)) return
        if (track.locked) {
            notice = "Unlock the ${track.name} track before changing layer duration."
            return
        }
        val nextStart = track.clips.asSequence()
            .filter { it.id != clip.id && it.timelineStartMs >= clip.timelineEndMs }
            .minOfOrNull { it.timelineStartMs }
        val baseEnd = working.tracks.firstOrNull { it.kind == StudioTrackKind.VIDEO }
            ?.clips?.maxOfOrNull { it.timelineEndMs }
            ?: working.tracks.firstOrNull { it.kind == StudioTrackKind.PHOTO }
                ?.clips?.maxOfOrNull { it.timelineEndMs }
            ?: clip.timelineEndMs
        val availableEnd = minOf(nextStart ?: baseEnd, baseEnd)
        val maxDuration = (availableEnd - clip.timelineStartMs).coerceAtLeast(500L)
        val nextDuration = (clip.timelineDurationMs + deltaMs).coerceIn(500L, maxDuration)
        if (nextDuration == clip.timelineDurationMs) {
            notice = "Layer duration cannot change beyond the adjacent clip or base video."
            return
        }
        val nextSourceDuration = (nextDuration.toDouble() * clip.playbackSpeed.toDouble())
            .toLong().coerceAtLeast(1L)
        val updatedClip = clip.copy(sourceEndMs = clip.sourceStartMs + nextSourceDuration)
        val updatedTracks = working.tracks.map { currentTrack ->
            currentTrack.copy(clips = currentTrack.clips.map { currentClip ->
                if (currentClip.id == updatedClip.id) updatedClip else currentClip
            })
        }
        update(
            working.copy(tracks = updatedTracks),
            "Layer duration set to ${formatStudioTime(nextDuration)}."
        )
    }

    fun replaceClip(updated: StudioClip, message: String) {
        val owner = working.tracks.firstOrNull { track -> track.clips.any { it.id == updated.id } }
        if (owner?.locked == true) {
            notice = "Unlock the ${owner.name} track before editing its clips."
            return
        }
        val tracks = working.tracks.map { track ->
            track.copy(clips = track.clips.map { if (it.id == updated.id) updated else it })
        }
        update(working.copy(tracks = tracks), message)
    }

    Column(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onCancel) { Text("Close") }
            Spacer(Modifier.weight(1f))
            Text("CREATOR STUDIO", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { undo() }, enabled = history.past.isNotEmpty()) { Text("Undo") }
            OutlinedButton(onClick = { redo() }, enabled = history.future.isNotEmpty()) { Text("Redo") }
            Spacer(Modifier.weight(1f))
            Text("${history.past.size}/50", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(working.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Preview", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF151922))
        ) {
            BoxWithConstraints(
                Modifier.fillMaxWidth().height(250.dp).padding(8.dp),
                contentAlignment = Alignment.Center
            ) {
                if (previewClip != null && previewClip.mediaType.startsWith("image")) {
                    AsyncImage(
                        model = previewClip.sourceUri,
                        contentDescription = "Selected media preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxHeight().aspectRatio(previewAspectRatio)
                            .graphicsLayer { rotationZ = previewClip.rotationDegrees; alpha = previewClip.opacity * studioClipTransitionAlphaAt(previewClip, playheadMs) }
                    )
                } else if (previewClip != null && previewClip.mediaType.startsWith("video")) {
                    val context = LocalContext.current
                    val previewPlayer = remember(previewClip.id, previewClip.sourceUri) {
                        ExoPlayer.Builder(context).build().apply {
                            setMediaItem(MediaItem.fromUri(previewClip.sourceUri))
                            prepare()
                            playWhenReady = false
                        }
                    }
                    DisposableEffect(previewPlayer) {
                        onDispose { previewPlayer.release() }
                    }
                    val sourceOffsetMs = ((playheadMs - previewClip.timelineStartMs).coerceAtLeast(0L)
                        .toDouble() * previewClip.playbackSpeed.toDouble()).toLong()
                        .coerceIn(0L, previewClip.sourceEndMs - previewClip.sourceStartMs)
                    DisposableEffect(previewPlayer, sourceOffsetMs, previewClip.sourceStartMs) {
                        previewPlayer.seekTo(previewClip.sourceStartMs + sourceOffsetMs)
                        onDispose { }
                    }
                    AndroidView(
                        factory = { viewContext ->
                            PlayerView(viewContext).apply {
                                player = previewPlayer
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                useController = true
                            }
                        },
                        update = { it.player = previewPlayer },
                        modifier = Modifier.fillMaxHeight().aspectRatio(previewAspectRatio)
                            .graphicsLayer { rotationZ = previewClip.rotationDegrees; alpha = previewClip.opacity }
                    )
                } else {
                    Text("Select a clip to preview", color = Color.White,
                        style = MaterialTheme.typography.titleMedium)
                }
                activeGraphicOverlays.forEach { graphic ->
                    if (graphic.mediaType.startsWith("image/")) {
                        AsyncImage(
                            model = graphic.sourceUri,
                            contentDescription = "Graphic overlay preview",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxHeight().aspectRatio(previewAspectRatio)
                                .align(Alignment.Center)
                                .offset(
                                    x = maxWidth * (graphic.overlayPositionX * 0.45f),
                                    y = maxHeight * (graphic.overlayPositionY * 0.45f)
                                )
                                .graphicsLayer {
                                    alpha = graphic.opacity * studioClipTransitionAlphaAt(graphic, playheadMs)
                                    scaleX = graphic.overlayScale.coerceIn(0.25f, 3f)
                                    scaleY = graphic.overlayScale.coerceIn(0.25f, 3f)
                                }
                        )
                    }
                }
                (listOfNotNull(baseClipTextOverlay) + activeTextOverlays).forEach { textLayer ->
                    Text(
                        text = textLayer.overlayText,
                        color = Color(textLayer.overlayColorArgb).copy(
                            alpha = Color(textLayer.overlayColorArgb).alpha * textLayer.opacity.coerceIn(0f, 1f) * studioClipTransitionAlphaAt(textLayer, playheadMs)
                        ),
                        fontSize = (24f * textLayer.overlayScale).sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.Center)
                            .offset(
                                x = maxWidth * (textLayer.overlayPositionX * 0.45f),
                                y = maxHeight * (textLayer.overlayPositionY * 0.45f)
                            )
                            .padding(12.dp)
                    )
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text("Playhead", style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold)
                Text("${formatStudioTime(playheadMs)} / ${formatStudioTime(working.durationMs())}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Slider(
                value = playheadMs.toFloat().coerceIn(0f, working.durationMs().coerceAtLeast(1L).toFloat()),
                onValueChange = { playheadMs = it.toLong().coerceIn(0L, working.durationMs()) },
                valueRange = 0f..working.durationMs().coerceAtLeast(1L).toFloat(),
                enabled = working.durationMs() > 0L
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = {
                    playheadMs = selectedClip?.timelineStartMs?.coerceIn(0L, working.durationMs()) ?: 0L
                }, enabled = selectedClip != null) { Text("Go to selected clip") }
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Timeline", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { timelineZoom = (timelineZoom / 1.25f).coerceAtLeast(0.5f) },
                    enabled = timelineZoom > 0.5f) { Text("−") }
                Text("${(timelineZoom * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                TextButton(onClick = { timelineZoom = (timelineZoom * 1.25f).coerceAtMost(4f) },
                    enabled = timelineZoom < 4f) { Text("+") }
                Text(formatStudioTime(working.durationMs()), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                pendingAddKind = StudioTrackKind.VIDEO
                mediaAddPicker.launch(arrayOf("video/*"))
            }) { Text("Add video clips") }
            OutlinedButton(onClick = {
                pendingAddKind = StudioTrackKind.PHOTO
                mediaAddPicker.launch(arrayOf("image/*"))
            }) { Text("Add photos") }
            OutlinedButton(onClick = {
                pendingAddKind = StudioTrackKind.AUDIO
                mediaAddPicker.launch(arrayOf("audio/*"))
            }) { Text("Add music") }
            OutlinedButton(onClick = {
                pendingAddKind = StudioTrackKind.VOICEOVER
                mediaAddPicker.launch(arrayOf("audio/*"))
            }) { Text("Add voiceover") }
            OutlinedButton(onClick = { addTextLayer(StudioTrackKind.OVERLAY) }) { Text("Add text overlay") }
            OutlinedButton(onClick = { addTextLayer(StudioTrackKind.CAPTION) }) { Text("Add caption") }
            OutlinedButton(onClick = {
                pendingAddKind = StudioTrackKind.GRAPHIC
                mediaAddPicker.launch(arrayOf("image/*"))
            }) { Text("Add graphic") }
        }
        val timelineDuration = working.durationMs()
        val timelineScrollState = remember(project.id) { androidx.compose.foundation.ScrollState(0) }
        val rulerIntervalMs = (((timelineDuration / 120L).coerceAtLeast(5_000L) + 4_999L) / 5_000L) * 5_000L
        val rulerTickCount = ((timelineDuration + rulerIntervalMs - 1L) / rulerIntervalMs).toInt().coerceIn(1, 120)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(timelineScrollState),
            verticalAlignment = Alignment.CenterVertically
        ) {
            (0..rulerTickCount).forEach { tick ->
                val tickTimeMs = (tick * rulerIntervalMs).coerceAtMost(timelineDuration)
                Column(
                    Modifier.width(((rulerIntervalMs / 1_000f) * 36f * timelineZoom).dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(formatStudioTime(tickTimeMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Surface(
                        Modifier.fillMaxWidth().height(1.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    ) {}
                }
            }
        }
        working.tracks.forEach { track ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(track.name, modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = {
                        val next = setStudioTrackLocked(working, track.id, !track.locked)
                        if (next != null) update(next, if (track.locked) "${track.name} track unlocked." else "${track.name} track locked.")
                    }) { Text(if (track.locked) "Unlock" else "Lock") }
                    TextButton(onClick = {
                        val next = setStudioTrackMuted(working, track.id, !track.muted)
                        if (next != null) update(next, if (track.muted) "${track.name} track unmuted." else "${track.name} track muted.")
                    }) { Text(if (track.muted) "Unmute" else "Mute") }
                }
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(timelineScrollState),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (track.clips.isEmpty()) {
                        Text("No clips", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    track.clips.sortedBy { it.timelineStartMs }.forEach { clip ->
                        val selected = clip.id == selectedClipId
                        Surface(
                            modifier = Modifier
                                .width(((clip.timelineDurationMs / 1_000f) * 36f * timelineZoom)
                                    .coerceIn(88f, 320f).dp)
                                .clickable {
                                    selectedClipId = clip.id
                                    playheadMs = clip.timelineStartMs.coerceIn(0L, working.durationMs())
                                },
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant,
                            border = androidx.compose.foundation.BorderStroke(
                                if (selected) 2.dp else 0.dp,
                                if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
                            )
                        ) {
                            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                Text(clip.mediaType.uppercase(), fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.labelSmall)
                                Text(
                                    "${formatStudioTime(clip.timelineStartMs)} – ${formatStudioTime(clip.timelineEndMs)}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                                Text("Duration ${formatStudioTime(clip.timelineDurationMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        if (selectedClip != null) {
            Text("Clip controls", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (selectedTrack?.kind == StudioTrackKind.VIDEO || selectedTrack?.kind == StudioTrackKind.PHOTO ||
                selectedTrack?.kind == StudioTrackKind.OVERLAY || selectedTrack?.kind == StudioTrackKind.CAPTION) {
            Text("Text, captions & stickers", style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = selectedClip.overlayText,
                onValueChange = { value ->
                    replaceClip(selectedClip.copy(overlayText = value.take(2_000)),
                        "Overlay text updated.")
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Caption or sticker text") },
                placeholder = { Text("Add a title, caption or emoji sticker") },
                minLines = 1,
                maxLines = 3,
                enabled = selectedTrack?.locked == false
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("White" to -1, "Yellow" to 0xFFFFFF00.toInt(), "Cyan" to 0xFF00E5FF.toInt()).forEach { (name, color) ->
                    OutlinedButton(onClick = {
                        replaceClip(selectedClip.copy(overlayColorArgb = color), "Overlay colour changed.")
                    }) { Text(name) }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Top" to -0.72f, "Center" to 0f, "Bottom" to 0.72f).forEach { (name, y) ->
                    OutlinedButton(onClick = {
                        replaceClip(selectedClip.copy(overlayPositionY = y), "Overlay position changed.")
                    }) { Text(name) }
                }
                OutlinedButton(onClick = {
                    replaceClip(selectedClip.copy(overlayScale = (selectedClip.overlayScale - 0.15f).coerceAtLeast(0.25f)),
                        "Overlay text reduced.")
                }, enabled = selectedTrack?.locked == false) { Text("A−") }
                OutlinedButton(onClick = {
                    replaceClip(selectedClip.copy(overlayScale = (selectedClip.overlayScale + 0.15f).coerceAtMost(3f)),
                        "Overlay text enlarged.")
                }, enabled = selectedTrack?.locked == false) { Text("A+") }
            }
            }
            if (selectedTrack?.kind == StudioTrackKind.GRAPHIC) {
                Text("Graphic size: ${(selectedClip.overlayScale * 100).toInt()}%",
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            replaceClip(
                                selectedClip.copy(overlayScale = (selectedClip.overlayScale - 0.15f).coerceAtLeast(0.25f)),
                                "Graphic reduced."
                            )
                        },
                        enabled = selectedTrack.locked.not() && selectedClip.overlayScale > 0.25f
                    ) { Text("Graphic −") }
                    OutlinedButton(
                        onClick = {
                            replaceClip(
                                selectedClip.copy(overlayScale = (selectedClip.overlayScale + 0.15f).coerceAtMost(3f)),
                                "Graphic enlarged."
                            )
                        },
                        enabled = selectedTrack.locked.not() && selectedClip.overlayScale < 3f
                    ) { Text("Graphic +") }
                }
            }
            if (selectedTrack?.kind == StudioTrackKind.OVERLAY || selectedTrack?.kind == StudioTrackKind.CAPTION || selectedTrack?.kind == StudioTrackKind.GRAPHIC) {
                Text("Layer duration: ${formatStudioTime(selectedClip.timelineDurationMs)}",
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { resizeTimedVisualClip(-500L) },
                        enabled = selectedTrack?.locked == false && selectedClip.timelineDurationMs > 500L
                    ) { Text("−0.5 sec") }
                    OutlinedButton(
                        onClick = { resizeTimedVisualClip(500L) },
                        enabled = selectedTrack?.locked == false
                    ) { Text("+0.5 sec") }
                }
                Text("Duration is limited by the next layer and the base video end.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (selectedTrack?.kind == StudioTrackKind.VIDEO || selectedTrack?.kind == StudioTrackKind.PHOTO) {
            Text("Clip transition", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    StudioTransitionType.NONE to "None",
                    StudioTransitionType.FADE_IN to "Fade in",
                    StudioTransitionType.FADE_OUT to "Fade out",
                    StudioTransitionType.FADE_IN_OUT to "Fade in + out"
                ).forEach { (type, label) ->
                    val action: () -> Unit = {
                        val nextDuration = if (type == StudioTransitionType.NONE) 0L
                            else selectedClip.transitionDurationMs.takeIf { it >= 100L } ?: 500L
                        replaceClip(selectedClip.copy(transitionType = type, transitionDurationMs = nextDuration),
                            if (type == StudioTransitionType.NONE) "Clip transition removed." else "$label transition applied.")
                    }
                    if (selectedClip.transitionType == type) {
                        Button(onClick = action, enabled = selectedTrack?.locked == false) { Text(label) }
                    } else {
                        OutlinedButton(onClick = action, enabled = selectedTrack?.locked == false) { Text(label) }
                    }
                }
            }
            if (selectedClip.transitionType != StudioTransitionType.NONE) {
                val maxTransitionDuration = if (selectedClip.transitionType == StudioTransitionType.FADE_IN_OUT)
                    selectedClip.timelineDurationMs / 2L else selectedClip.timelineDurationMs
                Text("Transition duration: ${formatStudioTime(selectedClip.transitionDurationMs)}",
                    style = MaterialTheme.typography.bodySmall)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(500L, 1_000L, 1_500L, 2_000L).filter { it <= maxTransitionDuration }.forEach { duration ->
                        val action: () -> Unit = {
                            replaceClip(selectedClip.copy(transitionDurationMs = duration),
                                "Transition duration set to ${formatStudioTime(duration)}.")
                        }
                        if (selectedClip.transitionDurationMs == duration) {
                            Button(onClick = action, enabled = selectedTrack?.locked == false) {
                                Text(formatStudioTime(duration))
                            }
                        } else {
                            OutlinedButton(onClick = action, enabled = selectedTrack?.locked == false) {
                                Text(formatStudioTime(duration))
                            }
                        }
                    }
                }
            }
            Text("Fade transitions are applied in preview and export.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Speed: ${selectedClip.playbackSpeed}×  •  Volume: ${(selectedClip.volume * 100).toInt()}%",
                style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0.5f, 1f, 1.5f, 2f, 3f, 4f).forEach { speed ->
                    val action: () -> Unit = {
                        replaceClip(selectedClip.copy(playbackSpeed = speed), "Playback speed set to ${speed}×.")
                    }
                    if (selectedClip.playbackSpeed == speed) {
                        Button(onClick = action, enabled = selectedTrack?.locked == false) { Text("${speed}×") }
                    } else {
                        OutlinedButton(onClick = action, enabled = selectedTrack?.locked == false) { Text("${speed}×") }
                    }
                }
            }
            }
            Text("Clip opacity: ${(selectedClip.opacity * 100).toInt()}% (included in video export)",
                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            var pendingOpacity by remember(selectedClip.id, selectedClip.opacity) {
                mutableStateOf(selectedClip.opacity)
            }
            Slider(
                value = pendingOpacity,
                onValueChange = { value -> pendingOpacity = value },
                onValueChangeFinished = {
                    if (pendingOpacity != selectedClip.opacity) {
                        replaceClip(selectedClip.copy(opacity = pendingOpacity),
                            "Clip opacity set to ${(pendingOpacity * 100).toInt()}%.")
                    }
                },
                valueRange = 0f..1f,
                steps = 19,
                enabled = selectedTrack?.locked == false
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { opacity ->
                    val action: () -> Unit = {
                        replaceClip(selectedClip.copy(opacity = opacity),
                            "Clip opacity set to ${(opacity * 100).toInt()}%.")
                    }
                    if (selectedClip.opacity == opacity) {
                        Button(onClick = action, enabled = selectedTrack?.locked == false) { Text("${(opacity * 100).toInt()}%") }
                    } else {
                        OutlinedButton(onClick = action, enabled = selectedTrack?.locked == false) { Text("${(opacity * 100).toInt()}%") }
                    }
                }
            }
            Text("Clip audio", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            var pendingClipGain by remember(selectedClip.id, selectedClip.volume) {
                mutableStateOf(selectedClip.volume)
            }
            Text("Volume: ${(pendingClipGain * 100).toInt()}%",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Slider(
                value = pendingClipGain,
                onValueChange = { gain -> pendingClipGain = gain },
                onValueChangeFinished = {
                    if (pendingClipGain != selectedClip.volume) {
                        replaceClip(selectedClip.copy(volume = pendingClipGain),
                            "Clip volume set to ${(pendingClipGain * 100).toInt()}%.")
                    }
                },
                valueRange = 0f..2f,
                steps = 39,
                enabled = selectedTrack?.locked == false
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0f, 0.5f, 1f, 1.5f, 2f).forEach { gain ->
                    val action: () -> Unit = {
                        replaceClip(selectedClip.copy(volume = gain), "Clip volume set to ${(gain * 100).toInt()}%.")
                    }
                    if (selectedClip.volume == gain) {
                        Button(onClick = action, enabled = selectedTrack?.locked == false) { Text("${(gain * 100).toInt()}%") }
                    } else {
                        OutlinedButton(onClick = action, enabled = selectedTrack?.locked == false) { Text("${(gain * 100).toInt()}%") }
                    }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    replaceClip(selectedClip.copy(muted = !selectedClip.muted),
                        if (selectedClip.muted) "Clip audio unmuted." else "Clip audio muted.")
                }, enabled = selectedTrack?.locked == false) { Text(if (selectedClip.muted) "Unmute clip" else "Mute clip") }
                if (selectedTrack != null) {
                    OutlinedButton(onClick = {
                        val tracks = working.tracks.map { track ->
                            if (track.id == selectedTrack.id) track.copy(muted = !track.muted) else track
                        }
                        update(working.copy(tracks = tracks),
                            if (selectedTrack.muted) "Track audio unmuted." else "Track audio muted.")
                    }, enabled = !selectedTrack.locked) { Text(if (selectedTrack.muted) "Unmute track" else "Mute track") }
                }
            }
            Text("Precision trim", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Text(
                "Source ${formatStudioTime(selectedClip.sourceStartMs)} – ${formatStudioTime(selectedClip.sourceEndMs)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val trimmed = trimStudioClip(selectedClip, selectedClip.sourceStartMs + 50L, selectedClip.sourceEndMs)
                    if (trimmed != null) replaceClip(trimmed, "Trimmed 0.05 seconds from the start.")
                    else notice = "This clip is too short to trim further."
                }, enabled = selectedTrack?.locked == false) { Text("Start −0.05s") }
                OutlinedButton(onClick = {
                    val trimmed = trimStudioClip(selectedClip, selectedClip.sourceStartMs + 250L, selectedClip.sourceEndMs)
                    if (trimmed != null) replaceClip(trimmed, "Trimmed 0.25 seconds from the start.")
                    else notice = "This clip is too short to trim further."
                }, enabled = selectedTrack?.locked == false) { Text("Start −0.25s") }
                OutlinedButton(onClick = {
                    val trimmed = trimStudioClip(selectedClip, selectedClip.sourceStartMs, selectedClip.sourceEndMs - 50L)
                    if (trimmed != null) replaceClip(trimmed, "Trimmed 0.05 seconds from the end.")
                    else notice = "This clip is too short to trim further."
                }, enabled = selectedTrack?.locked == false) { Text("End −0.05s") }
                OutlinedButton(onClick = {
                    val trimmed = trimStudioClip(selectedClip, selectedClip.sourceStartMs, selectedClip.sourceEndMs - 250L)
                    if (trimmed != null) replaceClip(trimmed, "Trimmed 0.25 seconds from the end.")
                    else notice = "This clip is too short to trim further."
                }, enabled = selectedTrack?.locked == false) { Text("End −0.25s") }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val moved = moveStudioClip(selectedClip, (selectedClip.timelineStartMs - 1000L).coerceAtLeast(0L))
                    if (moved != null) replaceClip(moved, "Moved clip earlier by up to one second.")
                }, enabled = selectedTrack?.locked == false) { Text("← Move") }
                OutlinedButton(onClick = {
                    val moved = moveStudioClip(selectedClip, selectedClip.timelineStartMs + 1000L)
                    if (moved != null) replaceClip(moved, "Moved clip later by one second.")
                }, enabled = selectedTrack?.locked == false) { Text("Move →") }
                OutlinedButton(onClick = {
                    val duplicated = duplicateStudioClip(working, selectedClip.id)
                    if (duplicated != null) {
                        update(duplicated, "Clip duplicated after the original.")
                        selectedClipId = duplicated.tracks.flatMap { it.clips }.firstOrNull { it.id != selectedClip.id && it.sourceUri == selectedClip.sourceUri && it.timelineStartMs == selectedClip.timelineEndMs }?.id
                    } else {
                        notice = "This clip cannot be duplicated on its current track."
                    }
                }, enabled = selectedTrack?.locked == false) { Text("Duplicate") }
                OutlinedButton(onClick = {
                    val splitAt = selectedClip.timelineStartMs + selectedClip.timelineDurationMs / 2L
                    val split = splitStudioClip(selectedClip, splitAt)
                    if (split == null) {
                        notice = "Clip must have at least 0.1 seconds to split safely."
                    } else {
                        val tracks = working.tracks.map { track ->
                            if (track.id != selectedClip.trackId) track
                            else track.copy(clips = track.clips.flatMap { clip ->
                                if (clip.id == selectedClip.id) listOf(split.first, split.second) else listOf(clip)
                            })
                        }
                        update(working.copy(tracks = tracks), "Clip split into two parts.")
                        selectedClipId = split.second.id
                    }
                }, enabled = selectedTrack?.locked == false) { Text("Split") }
                OutlinedButton(onClick = {
                    val next = rippleDeleteStudioClip(working, selectedClip.id)
                    if (next != null) {
                        update(next, "Clip deleted and its track closed the gap.")
                        selectedClipId = next.tracks.flatMap { it.clips }.firstOrNull()?.id
                    } else {
                        notice = "Unlock this track before deleting its clips."
                    }
                }, enabled = selectedTrack?.locked == false) { Text("Delete") }
            }
            val orderedTrackClips = selectedTrack?.clips?.sortedBy { it.timelineStartMs }.orEmpty()
            val selectedOrderIndex = orderedTrackClips.indexOfFirst { it.id == selectedClip.id }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val reordered = rearrangeStudioClip(working, selectedClip.id, selectedOrderIndex - 1)
                    if (reordered != null) update(reordered, "Clip moved earlier in the track.")
                    else notice = "This clip is already first or the track is locked."
                }, enabled = selectedOrderIndex > 0 && selectedTrack?.locked == false) { Text("Order ←") }
                OutlinedButton(onClick = {
                    val reordered = rearrangeStudioClip(working, selectedClip.id, selectedOrderIndex + 1)
                    if (reordered != null) update(reordered, "Clip moved later in the track.")
                    else notice = "This clip is already last or the track is locked."
                }, enabled = selectedOrderIndex >= 0 && selectedOrderIndex < orderedTrackClips.lastIndex &&
                    selectedTrack?.locked == false) { Text("Order →") }
                val nextClip = orderedTrackClips.getOrNull(selectedOrderIndex + 1)
                OutlinedButton(onClick = {
                    val next = nextClip
                    val merged = next?.let { mergeAdjacentStudioClips(working, selectedClip.id, it.id) }
                    if (merged != null) {
                        update(merged, "Adjacent source segments merged without re-encoding.")
                    } else {
                        notice = "Merge requires adjacent pieces of the same source with matching edit settings."
                    }
                }, enabled = nextClip != null && selectedTrack?.locked == false) { Text("Merge next") }
            }
            if (selectedTrack?.kind == StudioTrackKind.VIDEO || selectedTrack?.kind == StudioTrackKind.PHOTO) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val rotated = rotateStudioClip(selectedClip, -90f)
                    if (rotated != null) replaceClip(rotated, "Clip rotated 90° left.")
                }, enabled = selectedTrack?.locked == false) { Text("Rotate left") }
                OutlinedButton(onClick = {
                    val rotated = rotateStudioClip(selectedClip, 90f)
                    if (rotated != null) replaceClip(rotated, "Clip rotated 90° right.")
                }, enabled = selectedTrack?.locked == false) { Text("Rotate right") }
                OutlinedButton(onClick = {
                    replaceClip(selectedClip.copy(rotationDegrees = 0f), "Clip rotation reset.")
                }, enabled = selectedClip.rotationDegrees != 0f && selectedTrack?.locked == false) { Text("Reset rotation") }
            }
            }
        }
        Text("Canvas ratio", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("9:16", "16:9", "1:1", "4:5", "3:4").forEach { ratio ->
                if (working.aspectRatio == ratio) {
                    Button(onClick = { update(working.copy(aspectRatio = ratio), "Canvas ratio: $ratio.") }) { Text(ratio) }
                } else {
                    OutlinedButton(onClick = { update(working.copy(aspectRatio = ratio), "Canvas ratio: $ratio.") }) { Text(ratio) }
                }
            }
        }
        Text(notice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { onSaveDraft(working) }, modifier = Modifier.weight(1f)) {
                Text("Save draft")
            }
            Button(
                onClick = { onContinue(working) },
                modifier = Modifier.weight(1f),
                enabled = working.validationErrors().isEmpty() && working.tracks.any { it.clips.isNotEmpty() }
            ) { Text("Continue") }
        }
        if (working.validationErrors().isNotEmpty()) {
            Text(working.validationErrors().joinToString("\n"), color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun formatStudioTime(milliseconds: Long): String {
    val safe = milliseconds.coerceAtLeast(0L)
    val minutes = safe / 60_000L
    val seconds = (safe % 60_000L) / 1_000L
    val centiseconds = (safe % 1_000L) / 10L
    return "%02d:%02d.%02d".format(minutes, seconds, centiseconds)
}

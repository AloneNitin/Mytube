package com.alonenitin.mytube.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import coil.compose.AsyncImage
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

data class KlyroStoryFrame(
    val id: String,
    val ownerId: String,
    val ownerName: String,
    val mediaUrl: String,
    val mediaType: String = "image",
    val caption: String = "",
    val createdAtLabel: String = "",
    val durationMillis: Long = 5_000L,
    val isSeen: Boolean = false,
    val avatarUrl: String? = null
)

/**
 * Full-screen Story viewer shell. The caller supplies the authenticated, visibility-filtered
 * story sequence and the actual media renderer. This component does not fetch or expose media.
 */
@Composable
fun KlyroStoryViewer(
    stories: List<KlyroStoryFrame>,
    initialIndex: Int,
    onClose: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onStorySeen: (KlyroStoryFrame) -> Unit,
    onReply: (KlyroStoryFrame, String, (Boolean) -> Unit) -> Unit,
    onLike: (KlyroStoryFrame) -> Unit,
    likedStoryIds: Set<String> = emptySet(),
    likingStoryIds: Set<String> = emptySet(),
    actionMessage: String? = null,
    mediaContent: @Composable (KlyroStoryFrame) -> Unit,
    modifier: Modifier = Modifier
) {
    if (stories.isEmpty()) return
    val index = initialIndex.coerceIn(stories.indices)
    val story = stories[index]
    var progress by remember(story.id) { mutableFloatStateOf(0f) }
    var replyText by remember(story.id) { androidx.compose.runtime.mutableStateOf("") }
    var replySending by remember(story.id) { androidx.compose.runtime.mutableStateOf(false) }

    LaunchedEffect(story.id) {
        onStorySeen(story)
        val duration = story.durationMillis.coerceIn(1_000L, 30_000L)
        val tick = 50L
        var elapsed = 0L
        while (elapsed < duration) {
            delay(tick)
            elapsed = (elapsed + tick).coerceAtMost(duration)
            progress = elapsed.toFloat() / duration.toFloat()
        }
        if (index < stories.lastIndex) onNext() else onClose()
    }

    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        mediaContent(story)

        // Navigation zones remain behind controls so reply and close actions stay interactive.
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxSize().semantics { contentDescription = "Previous story" }.clickable(enabled = index > 0, role = Role.Button) { onPrevious() })
            Box(Modifier.weight(1f).fillMaxSize().semantics { contentDescription = "Next story" }.clickable(enabled = index < stories.lastIndex, role = Role.Button) { onNext() })
        }

        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 14.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                stories.forEachIndexed { storyIndex, frame ->
                    LinearProgressIndicator(
                        progress = {
                            when {
                                storyIndex < index -> 1f
                                storyIndex == index -> progress
                                else -> 0f
                            }
                        },
                        modifier = Modifier.weight(1f).height(3.dp),
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.32f)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(38.dp).background(Color.White.copy(alpha = 0.18f), CircleShape),
                    contentAlignment = Alignment.Center) {
                    if (!story.avatarUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = story.avatarUrl,
                            contentDescription = "${story.ownerName} profile photo",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Text(story.ownerName.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
                Column(Modifier.weight(1f).padding(start = 9.dp)) {
                    Text(story.ownerName, color = Color.White, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (story.createdAtLabel.isNotBlank()) {
                        Text(story.createdAtLabel, color = Color.White.copy(alpha = 0.72f),
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
                IconButton(onClick = onClose) { Text("×", color = Color.White, style = MaterialTheme.typography.headlineMedium) }
            }
            Spacer(Modifier.weight(1f))
            if (story.caption.isNotBlank()) {
                Text(story.caption, color = Color.White, modifier = Modifier.padding(bottom = 12.dp),
                    style = MaterialTheme.typography.bodyLarge)
            }
            if (!actionMessage.isNullOrBlank()) {
                Text(actionMessage, color = Color.White, style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(bottom = 8.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = replyText,
                    onValueChange = { replyText = it.take(1_000) },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Reply to story…", color = Color.White.copy(alpha = 0.7f)) },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White)
                )
                Surface(shape = CircleShape, color = if (story.id in likedStoryIds) Color(0xFFB3265B).copy(alpha = 0.9f) else Color.White.copy(alpha = 0.16f)) {
                    Text(
                        if (story.id in likedStoryIds) "♥" else "♡",
                        color = Color.White,
                        modifier = Modifier.semantics {
                            contentDescription = when {
                                story.id in likingStoryIds -> "Updating story reaction"
                                story.id in likedStoryIds -> "Unlike story"
                                else -> "Like story"
                            }
                        }.clickable(enabled = story.id !in likingStoryIds, role = Role.Button) { onLike(story) }.padding(12.dp)
                    )
                }
                Surface(shape = CircleShape, color = Color.White.copy(alpha = if (replySending) 0.08f else 0.16f)) {
                    Text(if (replySending) "…" else "➤", color = Color.White,
                        modifier = Modifier.semantics { contentDescription = if (replySending) "Sending story reply" else "Send story reply" }
                            .clickable(enabled = !replySending, role = Role.Button) {
                                val message = replyText.trim()
                                if (message.isNotEmpty()) {
                                    replySending = true
                                    onReply(story, message) { sent ->
                                        replySending = false
                                        if (sent) replyText = ""
                                    }
                                }
                            }.padding(12.dp))
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Tap left / right to navigate stories", color = Color.White.copy(alpha = 0.65f),
                    style = MaterialTheme.typography.labelSmall)
                Text("${index + 1} / ${stories.size}", color = Color.White.copy(alpha = 0.65f),
                    style = MaterialTheme.typography.labelSmall)
            }
        }

    }
}

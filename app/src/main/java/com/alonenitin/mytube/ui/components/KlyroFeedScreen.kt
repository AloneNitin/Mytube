package com.alonenitin.mytube.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Feed data is supplied by the app's repository layer; this UI creates no sample posts. */
data class KlyroStoryItem(
    val id: String,
    val displayName: String,
    val isOwnStory: Boolean = false,
    val hasUnseenStory: Boolean = false,
    val avatarUrl: String? = null
)

data class KlyroFeedPost(
    val id: String,
    val authorName: String,
    val authorHandle: String,
    val caption: String,
    val mediaAspectRatio: Float = 1f,
    val likeCountLabel: String = "",
    val commentCountLabel: String = "",
    val isVerified: Boolean = false,
    val isLiked: Boolean = false,
    val mediaUrl: String? = null,
    val authorAvatarUrl: String? = null
)

/**
 * Native Klyro feed presentation.
 * Pass real stories/posts from the repository; media rendering and data loading remain
 * owned by the feature/repository layer so this component never invents feed content.
 */
@Composable
fun KlyroFeedScreen(
    stories: List<KlyroStoryItem>,
    posts: List<KlyroFeedPost>,
    onStoryClick: (KlyroStoryItem) -> Unit,
    onPostAuthorClick: (KlyroFeedPost) -> Unit,
    onLikeClick: (KlyroFeedPost) -> Unit,
    onCommentClick: (KlyroFeedPost) -> Unit,
    onShareClick: (KlyroFeedPost) -> Unit,
    onCreateStoryClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                "klyro",
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
        if (stories.isNotEmpty()) {
            item {
                androidx.compose.foundation.lazy.LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp)
                ) {
                    items(stories, key = { it.id }) { story ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.semantics(mergeDescendants = true) {
                                contentDescription = if (story.isOwnStory) "Create a story" else "${story.displayName} story${if (story.hasUnseenStory) ", new" else ""}"
                            }.clickable(role = Role.Button) { if (story.isOwnStory) onCreateStoryClick() else onStoryClick(story) }
                        ) {
                            Box(
                                modifier = Modifier.size(66.dp).clip(CircleShape).background(
                                    if (story.hasUnseenStory) Brush.linearGradient(
                                        listOf(Color(0xFF8B5CF6), Color(0xFFEC4899), Color(0xFFF59E0B))
                                    ) else Brush.linearGradient(
                                        listOf(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.surfaceVariant)
                                    )
                                ).padding(3.dp).background(MaterialTheme.colorScheme.background, CircleShape).padding(3.dp)
                                    .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!story.isOwnStory && !story.avatarUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = story.avatarUrl,
                                        contentDescription = "${story.displayName} profile photo",
                                        modifier = Modifier.fillMaxSize().clip(CircleShape),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Text(if (story.isOwnStory) "+" else story.displayName.take(1).uppercase(),
                                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                }
                            }
                            Spacer(Modifier.height(5.dp))
                            Text(if (story.isOwnStory) "Your story" else story.displayName,
                                style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (posts.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Your feed starts here", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("Posts from people you follow will appear here. Discover creators or share your first post.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        } else {
            items(posts, key = { it.id }) { post ->
                KlyroFeedPostCard(post, onPostAuthorClick, onLikeClick, onCommentClick, onShareClick)
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun KlyroFeedPostCard(
    post: KlyroFeedPost,
    onAuthorClick: (KlyroFeedPost) -> Unit,
    onLikeClick: (KlyroFeedPost) -> Unit,
    onCommentClick: (KlyroFeedPost) -> Unit,
    onShareClick: (KlyroFeedPost) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Open ${post.authorName} profile") { onAuthorClick(post) }.padding(horizontal = 18.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center) {
                if (!post.authorAvatarUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = post.authorAvatarUrl,
                        contentDescription = "${post.authorName} profile photo",
                        modifier = Modifier.fillMaxSize().clip(CircleShape),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Text(post.authorName.take(1).uppercase(), fontWeight = FontWeight.Bold)
                }
            }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(post.authorName, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                    if (post.isVerified) Text("✓", color = MaterialTheme.colorScheme.secondary, fontWeight = FontWeight.Bold)
                }
                Text(post.authorHandle, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Box(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).aspectRatio((post.mediaAspectRatio.takeIf { it.isFinite() && it > 0f } ?: 1f).coerceIn(0.65f, 1.8f))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            if (!post.mediaUrl.isNullOrBlank()) {
                AsyncImage(
                    model = post.mediaUrl,
                    contentDescription = "Post by ${post.authorName}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Text("Post media unavailable",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Text(if (post.isLiked) "♥" else "♡", modifier = Modifier.semantics { contentDescription = if (post.isLiked) "Unlike post" else "Like post" }.clickable(role = Role.Button) { onLikeClick(post) },
                color = if (post.isLiked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.headlineSmall)
            Text("○", modifier = Modifier.semantics { contentDescription = "Comment on post" }.clickable(role = Role.Button) { onCommentClick(post) }, style = MaterialTheme.typography.headlineSmall)
            Text("↗", modifier = Modifier.semantics { contentDescription = "Share post" }.clickable(role = Role.Button) { onShareClick(post) }, style = MaterialTheme.typography.headlineSmall)
        }
        if (post.likeCountLabel.isNotBlank()) {
            Text(post.likeCountLabel, modifier = Modifier.padding(horizontal = 18.dp),
                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
        if (post.caption.isNotBlank()) {
            Text(post.caption, modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
        if (post.commentCountLabel.isNotBlank()) {
            Text(post.commentCountLabel, modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp)
                .clickable(role = Role.Button) { onCommentClick(post) }, color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

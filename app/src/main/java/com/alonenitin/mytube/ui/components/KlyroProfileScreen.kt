package com.alonenitin.mytube.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import coil.compose.AsyncImage
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

data class KlyroProfilePost(
    val id: String,
    val accessibilityLabel: String,
    val aspectRatio: Float = 1f,
    val mediaUrl: String? = null
)

data class KlyroProfileData(
    val displayName: String,
    val handle: String,
    val biography: String = "",
    val website: String = "",
    val postsCount: String = "0",
    val followersCount: String = "0",
    val followingCount: String = "0",
    val isVerified: Boolean = false,
    val isOwnProfile: Boolean = false,
    val isFollowing: Boolean = false,
    val posts: List<KlyroProfilePost> = emptyList(),
    val avatarUrl: String? = null
)

/** Native profile presentation. All profile values and post IDs come from the caller's data source. */
@Composable
fun KlyroProfileScreen(
    profile: KlyroProfileData,
    onEditProfile: () -> Unit,
    onFollowToggle: () -> Unit,
    onMessage: () -> Unit,
    onFollowersClick: () -> Unit,
    onFollowingClick: () -> Unit,
    onPostClick: (KlyroProfilePost) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(profile.handle, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(86.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (!profile.avatarUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = profile.avatarUrl,
                        contentDescription = "${profile.displayName} profile photo",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Text(profile.displayName.take(1).uppercase(),
                        style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                }
            }
            Row(
                modifier = Modifier.weight(1f).padding(start = 18.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                KlyroProfileCount(profile.postsCount, "Posts", {}, enabled = false)
                KlyroProfileCount(profile.followersCount, "Followers", onFollowersClick)
                KlyroProfileCount(profile.followingCount, "Following", onFollowingClick)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(profile.displayName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (profile.isVerified) Text(
                "✓",
                modifier = Modifier.semantics { contentDescription = "Verified account" },
                color = MaterialTheme.colorScheme.secondary,
                fontWeight = FontWeight.Bold
            )
        }
        if (profile.biography.isNotBlank()) {
            Text(profile.biography, modifier = Modifier.padding(horizontal = 18.dp),
                style = MaterialTheme.typography.bodyMedium)
        }
        if (profile.website.isNotBlank()) {
            Text(profile.website, modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (profile.isOwnProfile) {
                Button(onClick = onEditProfile, modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)) { Text("Edit profile") }
            } else {
                Button(onClick = onFollowToggle, modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)) {
                    Text(if (profile.isFollowing) "Following" else "Follow")
                }
                OutlinedButton(onClick = onMessage, modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)) { Text("Message") }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.Center
        ) {
            Text("▦  Posts", modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp),
                fontWeight = FontWeight.SemiBold)
        }
        if (profile.posts.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("No posts yet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Shared posts will appear here.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(profile.posts, key = { it.id }) { post ->
                    Surface(
                        modifier = Modifier.fillMaxWidth().aspectRatio((post.aspectRatio.takeIf { it.isFinite() && it > 0f } ?: 1f).coerceIn(0.65f, 1.5f))
                            .clickable(role = Role.Button, onClickLabel = "Open ${post.accessibilityLabel}") { onPostClick(post) },
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (!post.mediaUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = post.mediaUrl,
                                    contentDescription = post.accessibilityLabel,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Text(post.accessibilityLabel, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KlyroProfileCount(
    value: String,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    val accessibilityModifier = Modifier.semantics(mergeDescendants = true) {
        contentDescription = "$value $label"
        if (enabled) role = Role.Button
    }
    val interactionModifier = if (enabled) {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    } else {
        Modifier
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = accessibilityModifier.then(interactionModifier).padding(horizontal = 4.dp)
    ) {
        Text(value, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        Text(label, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

package com.alonenitin.mytube.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

enum class KlyroDestination(val label: String, val glyph: String) {
    Home("Home", "⌂"),
    Search("Search", "⌕"),
    Create("Create", "+"),
    Reels("Reels", "▶"),
    Profile("Profile", "●")
}

/**
 * Small back-stack holder for top-level native destinations.
 * Re-selecting a destination brings it to the top instead of duplicating it.
 */
class KlyroNavigationState {
    private val backStack = mutableStateListOf(KlyroDestination.Home)

    val current: KlyroDestination
        get() = backStack.last()

    val canGoBack: Boolean
        get() = backStack.size > 1

    fun navigate(destination: KlyroDestination) {
        if (current == destination) return
        backStack.remove(destination)
        backStack.add(destination)
    }

    fun back(): Boolean {
        if (!canGoBack) return false
        backStack.removeAt(backStack.lastIndex)
        return true
    }

    fun returnHome() {
        backStack.clear()
        backStack.add(KlyroDestination.Home)
    }
}

@Composable
fun rememberKlyroNavigationState(): KlyroNavigationState =
    remember { KlyroNavigationState() }

/**
 * Native Compose app shell. Screen content is supplied by the caller, allowing
 * each destination to be migrated independently from the existing WebView UI.
 */
@Composable
fun KlyroNativeScaffold(
    navigationState: KlyroNavigationState,
    modifier: Modifier = Modifier,
    content: @Composable (KlyroDestination) -> Unit
) {
    BackHandler(enabled = navigationState.canGoBack) {
        navigationState.back()
    }
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            KlyroBottomNavigation(
                selected = navigationState.current,
                onSelect = navigationState::navigate
            )
        }
    ) { innerPadding ->
        androidx.compose.foundation.layout.Box(
            modifier = Modifier.padding(innerPadding)
        ) {
            content(navigationState.current)
        }
    }
}

/**
 * Native bottom navigation for Compose screens.
 * Selection is owned by the caller so it can be coordinated with app navigation.
 */
@Composable
fun KlyroBottomNavigation(
    selected: KlyroDestination,
    onSelect: (KlyroDestination) -> Unit,
    modifier: Modifier = Modifier
) {
    NavigationBar(
        modifier = modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 8.dp
    ) {
        KlyroDestination.entries.forEach { destination ->
            NavigationBarItem(
                selected = selected == destination,
                onClick = { onSelect(destination) },
                icon = {
                    Text(
                        text = destination.glyph,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                },
                label = {
                    Text(
                        text = destination.label,
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                alwaysShowLabel = true
            )
        }
    }
}

@Composable
fun KlyroProfileSummaryCard(
    displayName: String,
    handle: String,
    posts: String,
    followers: String,
    following: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = handle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                KlyroProfileMetric(posts, "Posts")
                KlyroProfileMetric(followers, "Followers")
                KlyroProfileMetric(following, "Following")
            }
        }
    }
}

@Composable
private fun KlyroProfileMetric(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

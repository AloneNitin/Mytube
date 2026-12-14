package com.alonenitin.mytube

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

@Composable
internal fun NativeKlyroSettingsDialog(
    auth: FirebaseAuth,
    firestore: FirebaseFirestore,
    darkTheme: Boolean,
    themeMode: String,
    onThemeModeChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onSignedOut: () -> Unit
) {
    val uid = auth.currentUser?.uid ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isPrivate by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var isOwner by remember { mutableStateOf(false) }
    var canUseSupport by remember { mutableStateOf(false) }
    var showAppearance by remember { mutableStateOf(false) }

    LaunchedEffect(uid) {
        loading = true
        try {
            val role = auth.currentUser?.getIdToken(true)?.await()?.claims?.get("klyroRole")
            isOwner = role == "owner"
            canUseSupport = role == "owner" || role == "support"
            isPrivate = firestore.collection("public_profiles").document(uid).get().await()
                .getBoolean("isPrivate") == true
        } catch (e: Exception) {
            message = e.localizedMessage ?: "Could not load account settings."
        } finally {
            loading = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Settings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
                HorizontalDivider()
                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                Text("Appearance", style = MaterialTheme.typography.titleMedium)
                Surface(
                    modifier = Modifier.fillMaxWidth().clickable { showAppearance = true },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Theme", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                            Text(
                                when (themeMode) {
                                    "dark" -> "Dark"
                                    "light" -> "Light"
                                    else -> "Default · Follow device"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text("Change", color = MaterialTheme.colorScheme.primary)
                    }
                }
                if (isOwner) {
                    Button(onClick = {
                        context.startActivity(Intent(context, KlyroOwnerDashboardActivity::class.java))
                    }, modifier = Modifier.fillMaxWidth()) { Text("Owner Dashboard") }
                }
                if (canUseSupport) {
                    Button(onClick = {
                        context.startActivity(Intent(context, KlyroSupportDashboardActivity::class.java))
                    }, modifier = Modifier.fillMaxWidth()) { Text("Support Dashboard") }
                }
                Text("Account privacy", style = MaterialTheme.typography.titleMedium)
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Private account", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            if (isPrivate) "Only approved followers can see follower-only content."
                            else "Your public posts can be discovered by everyone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = isPrivate,
                        onCheckedChange = { isPrivate = it },
                        enabled = !loading && !saving
                    )
                }
                message?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (loading || saving) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        CircularProgressIndicator()
                    }
                }
                Text(
                    "Private-account protection also depends on the deployed Firestore rules and media access configuration.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                }
                HorizontalDividerCompat()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp)
                        .navigationBarsPadding(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = {
                        auth.signOut()
                        onSignedOut()
                    }) { Text("Log out") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Button(
                        onClick = {
                            saving = true
                            message = null
                            scope.launch {
                                try {
                                    val profileRef = firestore.collection("public_profiles").document(uid)
                                    val profile = profileRef.get().await()
                                    if (!profile.exists()) error("Your public profile is not initialized yet.")
                                    val users = firestore.collection("users").whereEqualTo("uid", uid).get().await()
                                    val batch = firestore.batch()
                                    batch.update(profileRef, "isPrivate", isPrivate)
                                    users.documents.forEach { batch.update(it.reference, "isPrivate", isPrivate) }
                                    batch.commit().await()
                                    message = "Privacy setting saved."
                                } catch (e: Exception) {
                                    message = e.localizedMessage ?: "Could not save privacy setting."
                                } finally {
                                    saving = false
                                }
                            }
                        },
                        enabled = !loading && !saving
                    ) { Text("Save") }
                }
            }
        }
    }

    if (showAppearance) {
        Dialog(
            onDismissRequest = { showAppearance = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { showAppearance = false }) { Text("‹  Settings") }
                        Spacer(Modifier.weight(1f))
                        Text(
                            "APPEARANCE",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        "Choose your theme",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        "Select how Klyro should look across the entire app.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    ThemeChoice("Dark", "Always use dark appearance", themeMode == "dark") {
                        onThemeModeChange("dark")
                    }
                    ThemeChoice("Light", "Always use light appearance", themeMode == "light") {
                        onThemeModeChange("light")
                    }
                    ThemeChoice("Default", "Automatically follow your phone's theme", themeMode == "system") {
                        onThemeModeChange("system")
                    }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { showAppearance = false }, modifier = Modifier.fillMaxWidth().height(54.dp)) {
                        Text("Done")
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeChoice(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
            else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (selected) {
                Text("✓", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

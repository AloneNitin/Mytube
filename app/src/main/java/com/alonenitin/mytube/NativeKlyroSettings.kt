package com.alonenitin.mytube

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

@Composable
internal fun NativeKlyroSettingsDialog(
    auth: FirebaseAuth,
    firestore: FirebaseFirestore,
    darkTheme: Boolean,
    onDarkThemeChange: (Boolean) -> Unit,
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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Appearance", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Dark theme", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            if (darkTheme) "Dark appearance is enabled across the native app."
                            else "Use the light appearance across the native app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = darkTheme,
                        onCheckedChange = onDarkThemeChange
                    )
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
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
        },
        confirmButton = {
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
        },
        dismissButton = {
            Row {
                TextButton(onClick = {
                    auth.signOut()
                    onSignedOut()
                }) { Text("Log out") }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}

package com.alonenitin.mytube

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class KlyroSupportDashboardActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { KlyroSupportDashboard(onClose = { finish() }) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KlyroSupportDashboard(onClose: () -> Unit) {
    val auth = remember { FirebaseAuth.getInstance() }
    val functions = remember { FirebaseFunctions.getInstance() }
    val scope = rememberCoroutineScope()
    var authorized by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var uid by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var summary by remember { mutableStateOf<Map<*, *>?>(null) }
    var lookedUpUid by remember { mutableStateOf<String?>(null) }
    var category by remember { mutableStateOf("login_access") }
    var outcome by remember { mutableStateOf("guidance_provided") }

    LaunchedEffect(Unit) {
        try {
            val user = auth.currentUser ?: error("Sign in to continue.")
            val claims = user.getIdToken(true).await().claims
            val role = claims["klyroRole"]
            authorized = role == "owner" || role == "support"
            if (!authorized) message = "This area is available only to assigned support staff."
        } catch (e: Exception) {
            message = e.localizedMessage ?: "Could not verify staff access."
        } finally {
            checking = false
        }
    }

    fun lookupAccount() {
        val target = uid.trim()
        if (target.isBlank() || target.length > 128) {
            message = "Enter the exact account UID."
            return
        }
        busy = true
        message = null
        scope.launch {
            try {
                val result = functions.getHttpsCallable("getKlyroSupportAccountSummary")
                    .call(mapOf("uid" to target)).await()
                @Suppress("UNCHECKED_CAST")
                summary = result.data as? Map<*, *>
                lookedUpUid = if (summary == null) null else target
                message = if (summary == null) "No account summary was returned." else "Account summary loaded. This lookup is audit-logged."
            } catch (e: Exception) {
                summary = null
                lookedUpUid = null
                message = e.localizedMessage ?: "Account lookup failed."
            } finally {
                busy = false
            }
        }
    }

    fun recordOutcome() {
        val target = uid.trim()
        if (target.isBlank() || target.length > 128) {
            message = "Enter the exact account UID first."
            return
        }
        if (lookedUpUid != target) {
            message = "Look up this exact account UID before recording an outcome."
            return
        }
        busy = true
        message = null
        scope.launch {
            try {
                functions.getHttpsCallable("recordKlyroSupportOutcome").call(
                    mapOf("uid" to target, "category" to category, "outcome" to outcome)
                ).await()
                message = "Support outcome recorded securely."
            } catch (e: Exception) {
                message = e.localizedMessage ?: "Could not record support outcome."
            } finally {
                busy = false
            }
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Klyro Support") },
            navigationIcon = { TextButton(onClick = onClose) { Text("Back") } }
        )
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (checking) {
                CircularProgressIndicator()
            } else if (!authorized) {
                Text(message ?: "Access denied.", color = MaterialTheme.colorScheme.error)
                Button(onClick = onClose) { Text("Close") }
            } else {
                Text("Restricted support workspace", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Use an exact Firebase UID. This tool returns only account status and verification metadata. It never exposes passwords, private messages, calls, payment details or tokens.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = uid,
                    onValueChange = { uid = it; summary = null; lookedUpUid = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Account UID") },
                    singleLine = true
                )
                Button(onClick = { lookupAccount() }, enabled = !busy && uid.isNotBlank()) {
                    Text(if (busy) "Working…" else "Look up account status")
                }
                summary?.let { data ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Account summary", style = MaterialTheme.typography.titleSmall)
                            Text("UID: ${data["uid"] ?: uid}")
                            Text("Status: ${data["accountStatus"] ?: "unknown"}")
                            Text("Auth disabled: ${data["authDisabled"] ?: false}")
                            Text("Profile available: ${data["profileAvailable"] ?: false}")
                            Text("Verified: ${data["verified"] ?: false}")
                        }
                    }
                }
                Text("Support category", style = MaterialTheme.typography.titleSmall)
                val categories = listOf(
                    "login_access" to "Login",
                    "profile_help" to "Profile",
                    "content_report" to "Content report",
                    "billing_question" to "Billing",
                    "other" to "Other"
                )
                categories.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        pair.forEach { item ->
                            TextButton(onClick = { category = item.first }) {
                                Text(if (category == item.first) "✓ ${item.second}" else item.second)
                            }
                        }
                    }
                }
                Text("Outcome", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("guidance_provided" to "Guidance", "resolved" to "Resolved", "escalated" to "Escalated").forEach { item ->
                        TextButton(onClick = { outcome = item.first }) {
                            Text(if (outcome == item.first) "✓ ${item.second}" else item.second)
                        }
                    }
                }
                Button(onClick = { recordOutcome() }, enabled = !busy && uid.isNotBlank() && lookedUpUid == uid.trim()) {
                    Text("Record support outcome")
                }
                message?.let { Text(it, color = if (it.contains("failed", true) || it.contains("denied", true)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
            }
        }
    }
}

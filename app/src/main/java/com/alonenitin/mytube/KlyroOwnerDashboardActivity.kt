package com.alonenitin.mytube

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class KlyroOwnerDashboardActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { KlyroOwnerDashboard() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KlyroOwnerDashboard() {
    val auth = remember { FirebaseAuth.getInstance() }
    val functions = remember { FirebaseFunctions.getInstance() }
    val scope = rememberCoroutineScope()
    var authorized by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var targetUid by remember { mutableStateOf("") }
    var staffRole by remember { mutableStateOf("moderator") }
    var reportItems by remember { mutableStateOf(listOf<Map<*, *>>()) }
    var auditItems by remember { mutableStateOf(listOf<Map<*, *>>()) }
    var audience by remember { mutableStateOf("all") }
    var flags by remember { mutableStateOf(mapOf(
        "maintenanceMode" to false,
        "registrationEnabled" to true,
        "storiesEnabled" to true,
        "reelsEnabled" to true,
        "creatorSubscriptionsEnabled" to false
    )) }
    var overview by remember { mutableStateOf("Overview not loaded yet.") }
    var confirmationTitle by remember { mutableStateOf("") }
    var confirmationMessage by remember { mutableStateOf("") }
    var confirmationAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val messageColor = when {
        message.isNullOrBlank() -> MaterialTheme.colorScheme.onSurface
        listOf("could not", "failed", "does not have", "error", "denied").any { message!!.contains(it, ignoreCase = true) } -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }

    fun loadReportQueue() {
        scope.launch {
            busy = true
            message = null
            try {
                val result = functions.getHttpsCallable("getKlyroOwnerReportQueue").call().await()
                val data = result.data as? Map<*, *>
                reportItems = (data?.get("reports") as? List<*>)?.mapNotNull { it as? Map<*, *> } ?: emptyList()
                message = "Loaded " + reportItems.size + " open reports (maximum 50)."
            } catch (e: Exception) {
                message = e.localizedMessage ?: "Could not load reports."
            } finally { busy = false }
        }
    }
    fun loadAuditHistory() {
        scope.launch {
            busy = true
            message = null
            try {
                val result = functions.getHttpsCallable("getKlyroOwnerAuditHistory").call().await()
                val data = result.data as? Map<*, *>
                auditItems = (data?.get("entries") as? List<*>)?.mapNotNull { it as? Map<*, *> } ?: emptyList()
                message = "Loaded " + auditItems.size + " recent audit events."
            } catch (e: Exception) {
                message = e.localizedMessage ?: "Could not load audit history."
            } finally { busy = false }
        }
    }

    fun loadOverview() {
        scope.launch {
            busy = true
            message = null
            try {
                val result = functions.getHttpsCallable("getKlyroOwnerOverview").call().await()
                val data = result.data as? Map<*, *>
                val remoteFlags = data?.get("flags") as? Map<*, *>
                if (remoteFlags != null) {
                    flags = flags.mapValues { (key, fallback) -> remoteFlags[key] as? Boolean ?: fallback }
                }
                val announcements = data?.get("recentAnnouncements") as? List<*>
                val reportsTotal = data?.get("openReportCountTotal")
                val reportsSample = data?.get("openReportCountSample")
                val counts = data?.get("contentCounts") as? Map<*, *>
                val users = counts?.get("users") ?: "—"
                val videos = counts?.get("videos") ?: "—"
                val comments = counts?.get("comments") ?: "—"
                val growth = data?.get("videoGrowth") as? Map<*, *>
                val last7 = growth?.get("last7Days") ?: "—"
                val previous7 = growth?.get("previous7Days") ?: "—"
                val last30 = growth?.get("last30Days") ?: "—"
                val views7 = growth?.get("lifetimeViewsOnLast7DaysVideos") ?: "—"
                val likes7 = growth?.get("lifetimeLikesOnLast7DaysVideos") ?: "—"
                val trend = growth?.get("changePercent")?.let { "$it%" } ?: "No prior-week baseline"
                overview = "Registered profiles: $users\nVideos: $videos\nComments: $comments\nVideos published (7 days): $last7\nPrevious 7 days: $previous7\nPublishing change vs previous week: $trend\nVideos published (30 days): $last30\nLifetime views on videos published in last 7 days: $views7\nLifetime likes on videos published in last 7 days: $likes7\nOpen reports total: ${reportsTotal ?: 0}\nOpen reports loaded in sample (max 100): ${reportsSample ?: 0}\nRecent announcements: ${announcements?.size ?: 0}"
            } catch (e: Exception) {
                message = e.localizedMessage ?: "Could not load owner overview."
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(Unit) {
        try {
            val user = auth.currentUser ?: error("Sign in with the owner account.")
            val token = user.getIdToken(true).await()
            authorized = token.claims["klyroRole"] == "owner"
            if (authorized) loadOverview()
            else message = "This account does not have the verified Owner role."
        } catch (e: Exception) {
            message = e.localizedMessage ?: "Owner verification failed."
        } finally {
            checking = false
        }
    }

    if (confirmationAction != null) {
        AlertDialog(
            onDismissRequest = { confirmationAction = null },
            title = { Text(confirmationTitle) },
            text = { Text(confirmationMessage) },
            confirmButton = {
                Button(onClick = {
                    val action = confirmationAction
                    confirmationAction = null
                    action?.invoke()
                }, enabled = !busy) { Text("Confirm change") }
            },
            dismissButton = {
                Button(onClick = { confirmationAction = null }, enabled = !busy) { Text("Cancel") }
            }
        )
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Klyro Owner") }) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("Platform controls", style = MaterialTheme.typography.headlineSmall)
            Text("Restricted management area. Every change is verified by the server and written to the owner audit log.")
            if (checking || busy) CircularProgressIndicator()
            message?.let { Text(it, color = messageColor, style = MaterialTheme.typography.bodyMedium) }
            if (authorized) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Platform settings", style = MaterialTheme.typography.titleMedium)
                        flags.forEach { (key, enabled) ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(key)
                                Switch(checked = enabled, onCheckedChange = { checked ->
                                    flags = flags + (key to checked)
                                    scope.launch {
                                        busy = true
                                        message = null
                                        try {
                                            functions.getHttpsCallable("setKlyroPlatformFlags")
                                                .call(mapOf("flags" to mapOf(key to checked))).await()
                                            message = "Saved: $key"
                                        } catch (e: Exception) {
                                            flags = flags + (key to enabled)
                                            message = e.localizedMessage ?: "Could not save platform setting."
                                        } finally { busy = false }
                                    }
                                }, enabled = !busy)
                            }
                        }
                        Button(onClick = { loadOverview() }, enabled = !busy) { Text("Refresh overview") }
                        Text(overview, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Publish announcement", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(title, { title = it }, label = { Text("Title (3–80 characters)") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(body, { body = it }, label = { Text("Message (3–600 characters)") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { audience = "all" }, enabled = audience != "all") { Text("All users") }
                            Button(onClick = { audience = "creators" }, enabled = audience != "creators") { Text("Creators") }
                        }
                        Button(onClick = {
                            scope.launch {
                                busy = true
                                message = null
                                try {
                                    functions.getHttpsCallable("publishKlyroAnnouncement").call(
                                        mapOf("title" to title, "body" to body, "audience" to audience)
                                    ).await()
                                    title = ""; body = ""
                                    message = "Announcement published."
                                    loadOverview()
                                } catch (e: Exception) {
                                    message = e.localizedMessage ?: "Could not publish announcement."
                                } finally { busy = false }
                            }
                        }, enabled = !busy && title.trim().length in 3..80 && body.trim().length in 3..600) {
                            Text("Publish")
                        }
                    }
                }
            }
            if (authorized) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("User moderation", style = MaterialTheme.typography.titleMedium)
                        Text("Enter the exact Firebase Auth UID. Confirm the account identity before applying an action.")
                        OutlinedTextField(
                            value = targetUid,
                            onValueChange = { targetUid = it.trim() },
                            label = { Text("Target user UID") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        val moderationActions = listOf(
                            "suspend" to "Suspend",
                            "restore" to "Restore",
                            "verify" to "Verify",
                            "unverify" to "Remove verification"
                        )
                        moderationActions.forEach { (action, label) ->
                            Button(
                                onClick = {
                                    val uidToModerate = targetUid.trim()
                                    confirmationTitle = "$label this account?"
                                    confirmationMessage = "Target UID: $uidToModerate\nThis action changes account moderation or verification status and will be audit-logged. Continue only after confirming the exact account."
                                    confirmationAction = {
                                        scope.launch {
                                            busy = true
                                            message = null
                                            try {
                                                functions.getHttpsCallable("setKlyroUserModeration")
                                                    .call(mapOf("uid" to uidToModerate, "action" to action)).await()
                                                message = "User action completed: $label"
                                            } catch (e: Exception) {
                                                message = e.localizedMessage ?: "User action failed."
                                            } finally { busy = false }
                                        }
                                    }
                                },
                                enabled = !busy && targetUid.length in 1..128
                            ) { Text(label) }
                        }
                    }
                }
            }
            if (authorized) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Staff access management", style = MaterialTheme.typography.titleMedium)
                        Text("Assign only trusted staff. Use the exact Firebase Auth UID and verify the person before granting access.")
                        listOf("admin", "moderator", "support", "user").chunked(2).forEach { roleRow ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                roleRow.forEach { role ->
                                    Button(
                                        onClick = { staffRole = role },
                                        enabled = staffRole != role && !busy,
                                        modifier = Modifier.weight(1f)
                                    ) { Text(role) }
                                }
                            }
                        }
                        Button(onClick = {
                            val uidToChange = targetUid.trim()
                            val roleToAssign = staffRole
                            confirmationTitle = if (roleToAssign == "user") "Remove staff access?" else "Assign $roleToAssign role?"
                            confirmationMessage = "Target UID: $uidToChange\nThis permission change will be recorded in the owner audit log. Continue only if you verified this account."
                            confirmationAction = {
                                scope.launch {
                                    busy = true
                                    message = null
                                    try {
                                        functions.getHttpsCallable("setKlyroStaffRole")
                                            .call(mapOf("uid" to uidToChange, "role" to roleToAssign)).await()
                                        message = if (roleToAssign == "user") "Staff access removed." else "Staff role assigned: $roleToAssign"
                                    } catch (e: Exception) {
                                        message = e.localizedMessage ?: "Could not update staff role."
                                    } finally { busy = false }
                                }
                            }
                        }, enabled = !busy && targetUid.trim().length in 1..128) {
                            Text(if (staffRole == "user") "Remove staff access" else "Assign selected role")
                        }
                    }
                }
            }
            if (authorized) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Owner audit history", style = MaterialTheme.typography.titleMedium)
                        Text("Latest 40 administrative events. Sensitive message and private account content are never included.")
                        Button(onClick = { loadAuditHistory() }, enabled = !busy) { Text("Refresh audit history") }
                        if (auditItems.isEmpty()) Text("No audit events loaded.")
                        auditItems.forEach { entry ->
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(entry["action"]?.toString() ?: "unknown", style = MaterialTheme.typography.bodyMedium)
                                Text("Actor: " + (entry["actorUid"] ?: "unknown") + " • Target: " + (entry["targetUid"] ?: "—"), style = MaterialTheme.typography.bodySmall)
                                Text("Event ID: " + (entry["id"] ?: ""), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
            if (authorized) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Reports moderation", style = MaterialTheme.typography.titleMedium)
                        Text("Metadata and user-submitted reason only. Review decisions are server-authorized and audited.")
                        Button(onClick = { loadReportQueue() }, enabled = !busy) { Text("Load open reports") }
                        if (reportItems.isEmpty()) Text("No reports loaded.")
                        reportItems.forEach { report ->
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("${report["targetType"] ?: "content"} • ${report["targetId"] ?: ""}")
                                    Text("Reason: ${report["reason"] ?: "Not provided"}")
                                    Text("Reporter UID: ${report["reporterUid"] ?: "Unknown"}", style = MaterialTheme.typography.bodySmall)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf("reviewed" to "Mark reviewed", "resolved" to "Resolve", "dismissed" to "Dismiss").forEach { (decision, label) ->
                                            Button(onClick = {
                                                val selectedReportId = report["id"]?.toString().orEmpty()
                                                confirmationTitle = "$label this report?"
                                                confirmationMessage = "Report ID: $selectedReportId\nYour decision will be saved to the report and owner audit history."
                                                confirmationAction = {
                                                    scope.launch {
                                                        busy = true
                                                        try {
                                                            functions.getHttpsCallable("reviewKlyroReport").call(mapOf("reportId" to selectedReportId, "decision" to decision)).await()
                                                            reportItems = reportItems.filterNot { it["id"] == selectedReportId }
                                                            message = "Report marked: $label."
                                                        } catch (e: Exception) { message = e.localizedMessage ?: "Could not update report." }
                                                        finally { busy = false }
                                                    }
                                                }
                                            }, enabled = !busy) { Text(label) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Button(onClick = { (auth.signOut()); message = "Signed out."; authorized = false }, enabled = authorized) {
                Text("Sign out")
            }
        }
    }
}

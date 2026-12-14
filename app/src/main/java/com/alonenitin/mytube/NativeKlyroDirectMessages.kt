package com.alonenitin.mytube

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

internal data class KlyroDmMessage(
    val id: String,
    val from: String,
    val to: String,
    val text: String,
    val created: Long,
    val read: Boolean,
    val reaction: String? = null,
    val replyTo: Map<String, String>? = null
)

internal data class KlyroDmConversation(
    val peerUid: String,
    val latest: KlyroDmMessage,
    val unreadCount: Int
)

internal fun buildKlyroDmConversations(
    messages: List<KlyroDmMessage>,
    currentUid: String
): List<KlyroDmConversation> = messages
    .filter { (it.from == currentUid && it.to.isNotBlank() && it.to != currentUid) ||
        (it.to == currentUid && it.from.isNotBlank() && it.from != currentUid) }
    .groupBy { if (it.from == currentUid) it.to else it.from }
    .map { (peer, rows) ->
        val latest = rows.maxByOrNull { it.created }!!
        KlyroDmConversation(
            peerUid = peer,
            latest = latest,
            unreadCount = rows.count { it.to == currentUid && !it.read }
        )
    }
    .sortedByDescending { it.latest.created }

@Composable
internal fun NativeKlyroDirectMessagesDialog(
    auth: FirebaseAuth,
    firestore: FirebaseFirestore,
    onDismiss: () -> Unit
) {
    val uid = auth.currentUser?.uid ?: return
    val scope = rememberCoroutineScope()
    var conversations by remember { mutableStateOf<List<KlyroDmConversation>>(emptyList()) }
    var requests by remember { mutableStateOf<List<Map<String, String>>>(emptyList()) }
    var messages by remember { mutableStateOf<List<KlyroDmMessage>>(emptyList()) }
    var selectedPeer by remember { mutableStateOf<String?>(null) }
    var newPeerUid by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf("") }
    var inboxSearch by remember { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<KlyroDmMessage?>(null) }
    var loading by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var requestBusy by remember { mutableStateOf<String?>(null) }

    suspend fun refreshInbox() {
        loading = true
        message = null
        try {
            val sent = firestore.collection("messages").whereEqualTo("from", uid).orderBy("created", com.google.firebase.firestore.Query.Direction.DESCENDING).limit(300).get().await()
            val received = firestore.collection("messages").whereEqualTo("to", uid).orderBy("created", com.google.firebase.firestore.Query.Direction.DESCENDING).limit(300).get().await()
            val rows = (sent.documents + received.documents).distinctBy { it.id }.mapNotNull { doc ->
                val from = doc.getString("from") ?: return@mapNotNull null
                val to = doc.getString("to") ?: return@mapNotNull null
                KlyroDmMessage(
                    id = doc.id, from = from, to = to,
                    text = doc.getString("text").orEmpty(),
                    created = (doc.get("created") as? Number)?.toLong() ?: 0L,
                    read = doc.getBoolean("read") ?: false,
                    reaction = doc.getString("reaction"),
                    replyTo = doc.get("replyTo") as? Map<String, String>
                )
            }
            conversations = buildKlyroDmConversations(rows, uid)
            val incoming = firestore.collection("dm_requests")
                .whereEqualTo("to", uid).orderBy("created", com.google.firebase.firestore.Query.Direction.DESCENDING).limit(100).get().await()
            requests = incoming.documents.filter { it.getString("status") == "pending" }.mapNotNull { doc ->
                val from = doc.getString("from") ?: return@mapNotNull null
                mapOf("id" to doc.id, "from" to from)
            }
        } catch (e: Exception) {
            message = e.localizedMessage ?: "Could not load messages. Check your connection and access rules."
        } finally {
            loading = false
        }
    }

    suspend fun openConversation(peer: String) {
        if (peer.isBlank() || peer == uid) {
            message = "Enter another user's valid UID."
            return
        }
        selectedPeer = peer
        loading = true
        message = null
        try {
            val sent = firestore.collection("messages").whereEqualTo("from", uid).whereEqualTo("to", peer).orderBy("created", com.google.firebase.firestore.Query.Direction.DESCENDING).limit(500).get().await()
            val received = firestore.collection("messages").whereEqualTo("to", uid).whereEqualTo("from", peer).orderBy("created", com.google.firebase.firestore.Query.Direction.DESCENDING).limit(500).get().await()
            val docs = (sent.documents + received.documents).distinctBy { it.id }.sortedBy {
                (it.get("created") as? Number)?.toLong() ?: 0L
            }
            messages = docs.mapNotNull { doc ->
                val from = doc.getString("from") ?: return@mapNotNull null
                val to = doc.getString("to") ?: return@mapNotNull null
                KlyroDmMessage(
                    doc.id, from, to, doc.getString("text").orEmpty(),
                    (doc.get("created") as? Number)?.toLong() ?: 0L,
                    doc.getBoolean("read") ?: false,
                    doc.getString("reaction"),
                    doc.get("replyTo") as? Map<String, String>
                )
            }
            docs.filter { it.getString("to") == uid && it.getBoolean("read") == false }.forEach { doc ->
                doc.reference.update(mapOf(
                    "read" to true,
                    "readAt" to maxOf(System.currentTimeMillis(), (doc.get("created") as? Number)?.toLong() ?: 0L)
                )).await()
            }
        } catch (e: Exception) {
            message = e.localizedMessage ?: "Could not open this conversation."
        } finally {
            loading = false
        }
    }

    suspend fun setReaction(item: KlyroDmMessage, reaction: String) {
        val allowed = setOf("❤️", "😂", "😮", "😢", "😡", "👍")
        if (reaction !in allowed) return
        val next = if (item.reaction == reaction) null else reaction
        try {
            firestore.collection("messages").document(item.id).update("reaction", next).await()
            messages = messages.map { if (it.id == item.id) it.copy(reaction = next) else it }
        } catch (e: Exception) {
            message = e.localizedMessage ?: "Could not update reaction."
        }
    }

    suspend fun sendText() {
        val peer = selectedPeer ?: return
        val body = draft.trim()
        if (body.isEmpty() || sending) return
        if (body.length > 2000) {
            message = "Messages can contain up to 2,000 characters."
            return
        }
        sending = true
        message = null
        try {
            val ownRequestId = "${uid}_${peer}"
            val reverseRequestId = "${peer}_${uid}"
            val ownRef = firestore.collection("dm_requests").document(ownRequestId)
            val reverseRef = firestore.collection("dm_requests").document(reverseRequestId)
            val own = ownRef.get().await()
            val reverse = reverseRef.get().await()
            val accepted = own.getString("status") == "accepted" || reverse.getString("status") == "accepted"
            val canStart = !own.exists() && !reverse.exists()
            if (!accepted && !canStart) {
                message = if (own.getString("status") == "pending" || reverse.getString("status") == "pending") {
                    "Your message request is waiting for the recipient."
                } else {
                    "This message request cannot be sent. Refresh your inbox or wait for the recipient."
                }
                return
            }
            val now = System.currentTimeMillis()
            val reply = replyTarget?.let { mapOf("id" to it.id, "text" to it.text.take(2000), "from" to it.from) }
            val payload = buildKlyroTextMessagePayload(uid, peer, body, now, reply)
            val batch = firestore.batch()
            if (canStart) batch.set(ownRef, buildKlyroDmRequestPayload(uid, peer, now))
            batch.set(firestore.collection("messages").document(), payload)
            batch.commit().await()
            draft = ""
            replyTarget = null
            openConversation(peer)
            refreshInbox()
        } catch (e: Exception) {
            message = e.localizedMessage ?: "Message could not be sent."
        } finally {
            sending = false
        }
    }

    suspend fun resolveRequest(requestId: String, accept: Boolean) {
        requestBusy = requestId
        message = null
        try {
            firestore.collection("dm_requests").document(requestId).update(
                mapOf(
                    "status" to if (accept) "accepted" else "ignored",
                    "resolvedBy" to uid,
                    "resolvedAt" to System.currentTimeMillis()
                )
            ).await()
            requests = requests.filterNot { it["id"] == requestId }
            message = if (accept) "Message request accepted." else "Message request ignored."
        } catch (e: Exception) {
            message = e.localizedMessage ?: "Could not update the request."
        } finally {
            requestBusy = null
        }
    }

    LaunchedEffect(uid) { refreshInbox() }

    // Keep the inbox and request badge synchronized while this dialog is open.
    DisposableEffect(uid) {
        var sentRows = emptyList<KlyroDmMessage>()
        var receivedRows = emptyList<KlyroDmMessage>()
        fun parseInbox(snapshot: com.google.firebase.firestore.QuerySnapshot?): List<KlyroDmMessage> =
            snapshot?.documents.orEmpty().mapNotNull { doc ->
                val from = doc.getString("from") ?: return@mapNotNull null
                val to = doc.getString("to") ?: return@mapNotNull null
                KlyroDmMessage(
                    id = doc.id, from = from, to = to,
                    text = doc.getString("text").orEmpty(),
                    created = (doc.get("created") as? Number)?.toLong() ?: 0L,
                    read = doc.getBoolean("read") ?: false,
                    reaction = doc.getString("reaction"),
                    replyTo = doc.get("replyTo") as? Map<String, String>
                )
            }
        fun publishInbox() {
            conversations = buildKlyroDmConversations(sentRows + receivedRows, uid)
        }
        val sentInboxListener = firestore.collection("messages")
            .whereEqualTo("from", uid).orderBy("created", com.google.firebase.firestore.Query.Direction.DESCENDING).limit(300)
            .addSnapshotListener { snapshot, error ->
                if (error == null) {
                    sentRows = parseInbox(snapshot)
                    publishInbox()
                } else {
                    message = error.localizedMessage ?: "Inbox updates are unavailable."
                }
            }
        val receivedInboxListener = firestore.collection("messages")
            .whereEqualTo("to", uid).orderBy("created", com.google.firebase.firestore.Query.Direction.DESCENDING).limit(300)
            .addSnapshotListener { snapshot, error ->
                if (error == null) {
                    receivedRows = parseInbox(snapshot)
                    publishInbox()
                } else {
                    message = error.localizedMessage ?: "Inbox updates are unavailable."
                }
            }
        val requestListener = firestore.collection("dm_requests")
            .whereEqualTo("to", uid).orderBy("created", com.google.firebase.firestore.Query.Direction.DESCENDING).limit(100)
            .addSnapshotListener { snapshot, error ->
                if (error == null) {
                    requests = snapshot?.documents.orEmpty()
                        .filter { it.getString("status") == "pending" }
                        .mapNotNull { doc ->
                            val from = doc.getString("from") ?: return@mapNotNull null
                            mapOf("id" to doc.id, "from" to from)
                        }
                }
            }
        onDispose {
            sentInboxListener.remove()
            receivedInboxListener.remove()
            requestListener.remove()
        }
    }

    DisposableEffect(uid, selectedPeer) {
        val peer = selectedPeer
        if (peer == null) {
            onDispose { }
        } else {
            var sentRows = emptyList<KlyroDmMessage>()
            var receivedRows = emptyList<KlyroDmMessage>()
            fun publishRows() {
                messages = (sentRows + receivedRows).distinctBy { it.id }.sortedBy { it.created }
            }
            fun parseRows(snapshot: com.google.firebase.firestore.QuerySnapshot?): List<KlyroDmMessage> =
                snapshot?.documents.orEmpty().mapNotNull { doc ->
                    val from = doc.getString("from") ?: return@mapNotNull null
                    val to = doc.getString("to") ?: return@mapNotNull null
                    if (!((from == uid && to == peer) || (from == peer && to == uid))) return@mapNotNull null
                    KlyroDmMessage(
                        id = doc.id, from = from, to = to,
                        text = doc.getString("text").orEmpty(),
                        created = (doc.get("created") as? Number)?.toLong() ?: 0L,
                        read = doc.getBoolean("read") ?: false,
                        reaction = doc.getString("reaction"),
                        replyTo = doc.get("replyTo") as? Map<String, String>
                    )
                }
            val sentListener = firestore.collection("messages")
                .whereEqualTo("from", uid)
                .whereEqualTo("to", peer)
                .orderBy("created", com.google.firebase.firestore.Query.Direction.DESCENDING)
                .limit(500)
                .addSnapshotListener { snapshot, error ->
                    if (error == null) {
                        sentRows = parseRows(snapshot)
                        publishRows()
                    }
                }
            val receivedListener = firestore.collection("messages")
                .whereEqualTo("to", uid)
                .whereEqualTo("from", peer)
                .orderBy("created", com.google.firebase.firestore.Query.Direction.DESCENDING)
                .limit(500)
                .addSnapshotListener { snapshot, error ->
                    if (error == null) {
                        receivedRows = parseRows(snapshot)
                        publishRows()
                        snapshot?.documents.orEmpty().filter {
                            it.getString("from") == peer &&
                                it.getString("to") == uid &&
                                it.getBoolean("read") == false
                        }.forEach { doc ->
                            doc.reference.update(
                                mapOf("read" to true, "readAt" to maxOf(System.currentTimeMillis(),
                                    (doc.get("created") as? Number)?.toLong() ?: 0L))
                            )
                        }
                    }
                }
            onDispose {
                sentListener.remove()
                receivedListener.remove()
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxSize().padding(8.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (selectedPeer == null) "Messages" else "Chat", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { if (selectedPeer != null) { selectedPeer = null; message = null } else onDismiss() }) {
                        Text(if (selectedPeer != null) "Back" else "Close")
                    }
                }
                if (selectedPeer == null) {
                    OutlinedTextField(
                        value = inboxSearch,
                        onValueChange = { inboxSearch = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Search conversations by UID") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = newPeerUid,
                        onValueChange = { newPeerUid = it.trim() },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Start chat with user UID") },
                        singleLine = true
                    )
                    Button(
                        onClick = { scope.launch { openConversation(newPeerUid.trim()) } },
                        enabled = newPeerUid.isNotBlank() && newPeerUid.trim() != uid && !loading,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Open chat") }
                    if (requests.isNotEmpty()) {
                        Text("Message requests · ${requests.size}", fontWeight = FontWeight.SemiBold)
                        LazyColumn(Modifier.heightIn(max = 170.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(requests, key = { it["id"].orEmpty() }) { request ->
                                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                                    Column(Modifier.fillMaxWidth().padding(10.dp)) {
                                        Text(request["from"].orEmpty(), fontWeight = FontWeight.SemiBold)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            TextButton(onClick = { scope.launch { resolveRequest(request["id"].orEmpty(), true) } }, enabled = requestBusy == null) { Text("Accept") }
                                            TextButton(onClick = { scope.launch { resolveRequest(request["id"].orEmpty(), false) } }, enabled = requestBusy == null) { Text("Ignore") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Recent conversations", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { scope.launch { refreshInbox() } }, enabled = !loading) { Text("Refresh") }
                    }
                    if (loading) CircularProgressIndicator(Modifier.size(24.dp))
                    if (!loading && conversations.isEmpty()) {
                        Text("No conversations yet. Start a chat using the recipient's UID.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(conversations.filter { it.peerUid.contains(inboxSearch.trim(), ignoreCase = true) }, key = { it.peerUid }) { conversation ->
                            Card(
                                modifier = Modifier.fillMaxWidth().clickable { scope.launch { openConversation(conversation.peerUid) } },
                                colors = CardDefaults.cardColors(containerColor = if (conversation.unreadCount > 0) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(conversation.peerUid, fontWeight = FontWeight.SemiBold)
                                        Text(conversation.latest.text, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (conversation.unreadCount > 0) Text("${conversation.unreadCount} new", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                } else {
                    Text("Conversation with ${selectedPeer}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (loading) CircularProgressIndicator(Modifier.size(24.dp))
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(messages, key = { it.id }) { item ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = if (item.from == uid) Arrangement.End else Arrangement.Start) {
                                Card(
                                    modifier = Modifier.fillMaxWidth(0.86f),
                                    colors = CardDefaults.cardColors(containerColor = if (item.from == uid) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    Column(Modifier.padding(12.dp)) {
                                        item.replyTo?.get("text")?.takeIf { it.isNotBlank() }?.let { Text("↪ Reply to: ${it.take(70)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                        Text(item.text)
                                        Row(
                                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            listOf("❤️", "😂", "😮", "😢", "😡", "👍").forEach { emoji ->
                                                TextButton(onClick = { scope.launch { setReaction(item, emoji) } }) {
                                                    Text(if (item.reaction == emoji) "$emoji✓" else emoji)
                                                }
                                            }
                                            TextButton(onClick = { replyTarget = item }) { Text("Reply") }
                                            Text(
                                                android.text.format.DateUtils.getRelativeTimeSpanString(item.created, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS).toString(),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.Gray
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    replyTarget?.let { target ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Replying to: ${target.text.take(70)}", modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                            TextButton(onClick = { replyTarget = null }) { Text("Cancel") }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = draft,
                            onValueChange = { if (it.length <= 2000) draft = it },
                            modifier = Modifier.weight(1f),
                            label = { Text("Write a message") },
                            maxLines = 4
                        )
                        Button(onClick = { scope.launch { sendText() } }, enabled = draft.isNotBlank() && !sending) {
                            Text(if (sending) "…" else "Send")
                        }
                    }
                }
                message?.let { Text(it, color = if (it.contains("could not", true) || it.contains("cannot", true)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
                Text("Text messaging only. Messages are stored in Firestore and are not end-to-end encrypted.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

package com.alonenitin.mytube

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FieldValue
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit
import java.util.UUID
import android.media.MediaMetadataRetriever
import com.alonenitin.mytube.editor.CreatorStudioScreen
import com.alonenitin.mytube.ui.components.KlyroStoryFrame
import com.alonenitin.mytube.ui.components.KlyroStoryViewer
import com.alonenitin.mytube.editor.StudioClip
import com.alonenitin.mytube.editor.StudioProject
import com.alonenitin.mytube.editor.StudioTrack
import com.alonenitin.mytube.editor.StudioTrackKind
import com.alonenitin.mytube.editor.CreatorStudioDraftStore
import com.alonenitin.mytube.editor.StudioPhotoExporter
import com.alonenitin.mytube.editor.StudioVideoExporter
import java.io.File

/**
 * Validates the public handle format used by native profile editing.
 * Uniqueness must still be enforced by a trusted backend operation.
 */
internal fun isValidKlyroUsername(value: String): Boolean {
    if (value.length !in 3..30 || value.contains("..")) return false
    return value.first().isLetterOrDigit() &&
        value.last().isLetterOrDigit() &&
        value.all { it.isLetterOrDigit() || it == '_' || it == '.' }
}

/**
 * Public profile documents are UID-keyed. Older profile records may lack the
 * duplicated uid field; the document key is the canonical identity in that case.
 * Reject a conflicting stored UID rather than attaching media to another account.
 */
internal fun resolveKlyroPublicProfileUid(documentId: String, storedUid: String?): String? {
    if (documentId.isBlank()) return null
    val stored = storedUid?.trim().orEmpty()
    return when {
        stored.isBlank() -> documentId
        stored == documentId -> documentId
        else -> null
    }
}

/**
 * Client-side feed guard for audience metadata. Firestore rules remain the
 * security boundary; this helper prevents accidentally rendering a row whose
 * declared audience does not include the current viewer.
 */
internal fun isKlyroPostVisibleToViewer(
    visibility: String,
    ownerUid: String,
    viewerUid: String?,
    followedUids: Set<String>
): Boolean {
    if (viewerUid != null && ownerUid == viewerUid) return true
    return when (visibility) {
        "public" -> true
        "followers" -> ownerUid in followedUids
        else -> false
    }
}

/**
 * Client-side Story audience guard. This is a rendering safeguard only;
 * Firestore security rules must enforce access to Story documents and media.
 */
internal fun isKlyroStoryVisibleToViewer(
    visibility: String,
    ownerUid: String,
    viewerUid: String?,
    followedUids: Set<String>
): Boolean = isKlyroPostVisibleToViewer(visibility, ownerUid, viewerUid, followedUids)

/** Returns whether a Story should be included in the current viewer's active tray. */
internal fun isKlyroStoryEligibleForViewer(
    visibility: String,
    ownerUid: String,
    viewerUid: String?,
    followedUids: Set<String>,
    expiresAt: Long,
    now: Long,
    archived: Boolean
): Boolean = !archived &&
    expiresAt > now &&
    isKlyroStoryVisibleToViewer(visibility, ownerUid, viewerUid, followedUids)

internal fun buildKlyroStoryReplyNotification(
    senderUid: String,
    senderName: String,
    recipientUid: String,
    replyText: String,
    createdAt: Long
): Map<String, Any> = mapOf(
    "to" to recipientUid,
    "from" to senderName.take(120),
    "fromUid" to senderUid,
    "type" to "story_reply",
    "message" to replyText.trim().take(1_000),
    "read" to false,
    "created" to createdAt
)

internal fun buildKlyroStoryReactionPayload(viewerUid: String, createdAt: Long): Map<String, Any> =
    mapOf("viewerUid" to viewerUid, "created" to createdAt)

private data class NativeKlyroStory(
    val id: String,
    val ownerUid: String,
    val owner: String,
    val ownerPic: String,
    val url: String,
    val type: String,
    val caption: String,
    val created: Long,
    val expiresAt: Long
)

private data class NativeKlyroComment(val id: String, val name: String, val text: String, val created: Long)
private data class NativeFollowRequest(val id: String, val fromUid: String, val name: String, val username: String, val pic: String)
private data class NativeFollowUser(val uid: String, val name: String, val username: String, val pic: String)
internal data class NativeKlyroNotification(val id: String, val from: String, val fromUid: String, val type: String, val message: String, val created: Long, val read: Boolean)

/** Builds only the strict text-message shape accepted by the current DM rules. */
internal fun buildKlyroTextMessagePayload(
    senderUid: String,
    recipientUid: String,
    text: String,
    createdAt: Long,
    replyTo: Map<String, String>? = null
): Map<String, Any?> {
    require(senderUid.isNotBlank() && senderUid.length <= 128)
    require(recipientUid.isNotBlank() && recipientUid.length <= 128 && recipientUid != senderUid)
    require(createdAt >= 0L)
    val body = text.trim()
    require(body.isNotEmpty() && body.length <= 2_000)
    require(replyTo == null || (
        replyTo.keys == setOf("id", "text", "from") &&
        replyTo["id"].orEmpty().isNotBlank() && replyTo["id"].orEmpty().length <= 128 &&
        replyTo["text"].orEmpty().length <= 2_000 &&
        replyTo["from"].orEmpty().isNotBlank() && replyTo["from"].orEmpty().length <= 128
    ))
    return mapOf(
        "from" to senderUid,
        "to" to recipientUid,
        "type" to "text",
        "text" to body,
        "created" to createdAt,
        "read" to false,
        "reaction" to null,
        "replyTo" to replyTo
    )
}

/** First-contact request document; it must be committed atomically with its first message. */
internal fun buildKlyroDmRequestPayload(
    senderUid: String,
    recipientUid: String,
    createdAt: Long
): Map<String, Any> {
    require(senderUid.isNotBlank() && senderUid.length <= 128)
    require(recipientUid.isNotBlank() && recipientUid.length <= 128 && recipientUid != senderUid)
    require(createdAt >= 0L)
    return mapOf(
        "from" to senderUid,
        "to" to recipientUid,
        "status" to "pending",
        "created" to createdAt
    )
}

internal fun filterKlyroNotifications(
    notifications: List<NativeKlyroNotification>,
    unreadOnly: Boolean
): List<NativeKlyroNotification> = notifications
    .asSequence()
    .filter { !unreadOnly || !it.read }
    .sortedByDescending { it.created }
    .toList()

private data class NativeKlyroPost(
    val id: String,
    val owner: String,
    val ownerUid: String,
    val ownerPic: String,
    val title: String,
    val caption: String,
    val imageUrl: String,
    val mediaUrl: String,
    val mediaKind: String,
    val type: String,
    val likes: Long,
    val created: Long,
    val views: Long = 0L
)

class NativeKlyroActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FirebaseApp.initializeApp(this)
        window.statusBarColor = android.graphics.Color.WHITE
        window.navigationBarColor = android.graphics.Color.WHITE
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            window.decorView.systemUiVisibility =
                android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                    android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
        val uiPreferences = getSharedPreferences("klyro_native_ui", MODE_PRIVATE)
        setContent {
            val savedMode = when {
                uiPreferences.contains("theme_mode") -> uiPreferences.getString("theme_mode", "system") ?: "system"
                uiPreferences.contains("dark_theme") -> if (uiPreferences.getBoolean("dark_theme", false)) "dark" else "light"
                else -> "system"
            }
            var themeMode by remember { mutableStateOf(savedMode) }
            val systemDarkTheme = isSystemInDarkTheme()
            val darkTheme = when (themeMode) { "dark" -> true; "light" -> false; else -> systemDarkTheme }
            SideEffect {
                val systemBarColor = if (darkTheme) android.graphics.Color.rgb(18, 18, 22) else android.graphics.Color.WHITE
                window.statusBarColor = systemBarColor
                window.navigationBarColor = systemBarColor
                window.decorView.systemUiVisibility = if (darkTheme) 0 else
                    android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
                        android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
            MaterialTheme(
                colorScheme = if (darkTheme) darkColorScheme(
                    primary = Color(0xFFB9A5FF),
                    onPrimary = Color(0xFF25145C),
                    secondary = Color(0xFFD0C5E8),
                    background = Color(0xFF121216),
                    surface = Color(0xFF1B1B21),
                    surfaceVariant = Color(0xFF292832),
                    onSurface = Color(0xFFF2F0F7),
                    onSurfaceVariant = Color(0xFFCAC5D3),
                    error = Color(0xFFFFB4AB)
                ) else lightColorScheme(
                    primary = Color(0xFF6750A4),
                    onPrimary = Color.White,
                    secondary = Color(0xFF625B71),
                    background = Color.White,
                    surface = Color.White,
                    surfaceVariant = Color(0xFFF4F4F7),
                    onSurface = Color(0xFF1C1B1F),
                    onSurfaceVariant = Color(0xFF49454F),
                    error = Color(0xFFB3261E)
                )
            ) {
                NativeKlyroRoot(
                    auth = FirebaseAuth.getInstance(),
                    firestore = FirebaseFirestore.getInstance(),
                    darkTheme = darkTheme,
                    themeMode = themeMode,
                    onThemeModeChange = { mode ->
                        themeMode = mode
                        uiPreferences.edit().putString("theme_mode", mode).putBoolean("dark_theme", mode == "dark").apply()
                    },
                    onOpenLegacy = {
                        startActivity(Intent(this, MainActivity::class.java))
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NativeKlyroRoot(
    auth: FirebaseAuth,
    firestore: FirebaseFirestore,
    darkTheme: Boolean,
    themeMode: String,
    onThemeModeChange: (String) -> Unit,
    onOpenLegacy: () -> Unit
) {
    var posts by remember { mutableStateOf<List<NativeKlyroPost>>(emptyList()) }
    var stories by remember { mutableStateOf<List<NativeKlyroStory>>(emptyList()) }
    var storyLoadError by remember { mutableStateOf<String?>(null) }
    var storyViewerIndex by remember { mutableStateOf<Int?>(null) }
    var storyActionMessage by remember { mutableStateOf<String?>(null) }
    var likedStoryIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var likingStoryIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showSignIn by remember { mutableStateOf(false) }
    var reelsOnly by remember { mutableStateOf(false) }
    var smartFeedEnabled by remember { mutableStateOf(true) }
    var feedSearch by remember { mutableStateOf("") }
    var postDraft by remember { mutableStateOf("") }
    var publishing by remember { mutableStateOf(false) }
    var publishMessage by remember { mutableStateOf<String?>(null) }
    var uploadingMedia by remember { mutableStateOf(false) }
    var mediaUploadProgress by remember { mutableStateOf(0f) }
    var mediaMessage by remember { mutableStateOf<String?>(null) }
    var mediaCaption by remember { mutableStateOf("") }
    var creationMode by remember { mutableStateOf("post") }
    var captionIdeas by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedMediaUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var selectedMediaMime by remember { mutableStateOf("") }
    var showCreatorStudio by remember { mutableStateOf(false) }
    var showNativeCamera by remember { mutableStateOf(false) }
    var studioProject by remember { mutableStateOf<StudioProject?>(null) }
    var savedStudioDrafts by remember { mutableStateOf<List<CreatorStudioDraftStore.DraftInfo>>(emptyList()) }
    var editedMediaExport by remember { mutableStateOf<File?>(null) }
    var editedMediaExportError by remember { mutableStateOf<String?>(null) }
    var showProfile by remember { mutableStateOf(false) }
    var profileLoading by remember { mutableStateOf(false) }
    var profileSaving by remember { mutableStateOf(false) }
    var profileMessage by remember { mutableStateOf<String?>(null) }
    var profileName by remember { mutableStateOf("") }
    var profileUsername by remember { mutableStateOf("") }
    var profileBio by remember { mutableStateOf("") }
    var profilePic by remember { mutableStateOf("") }
    var profilePrivate by remember { mutableStateOf(false) }
    var signedInUid by remember { mutableStateOf(auth.currentUser?.uid) }
    var likedPostIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var likeMessage by remember { mutableStateOf<String?>(null) }
    var likingPostIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var commentsPostId by remember { mutableStateOf<String?>(null) }
    var nativeComments by remember { mutableStateOf<List<NativeKlyroComment>>(emptyList()) }
    var commentsLoading by remember { mutableStateOf(false) }
    var commentDraft by remember { mutableStateOf("") }
    var commentSending by remember { mutableStateOf(false) }
    var commentMessage by remember { mutableStateOf<String?>(null) }
    var creatorDialogUid by remember { mutableStateOf<String?>(null) }
    var creatorDialogName by remember { mutableStateOf("") }
    var creatorDialogUsername by remember { mutableStateOf("") }
    var creatorDialogBio by remember { mutableStateOf("") }
    var creatorDialogPic by remember { mutableStateOf("") }
    var creatorDialogPrivate by remember { mutableStateOf(false) }
    var followingUids by remember { mutableStateOf<Set<String>>(emptySet()) }
    var followBusy by remember { mutableStateOf(false) }
    var followMessage by remember { mutableStateOf<String?>(null) }
    var followRequestPending by remember { mutableStateOf(false) }
    var showFollowRequests by remember { mutableStateOf(false) }
    var incomingFollowRequests by remember { mutableStateOf<List<NativeFollowRequest>>(emptyList()) }
    var followRequestsLoading by remember { mutableStateOf(false) }
    var followRequestActionId by remember { mutableStateOf<String?>(null) }
    var followRequestsMessage by remember { mutableStateOf<String?>(null) }
    var showNotifications by remember { mutableStateOf(false) }
    var showDirectMessages by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var notifications by remember { mutableStateOf<List<NativeKlyroNotification>>(emptyList()) }
    var unreadNotificationsOnly by remember { mutableStateOf(false) }
    var notificationsLoading by remember { mutableStateOf(false) }
    var notificationsMessage by remember { mutableStateOf<String?>(null) }
    var notificationActionId by remember { mutableStateOf<String?>(null) }
    var showRelationshipList by remember { mutableStateOf(false) }
    var relationshipListTitle by remember { mutableStateOf("Followers") }
    var relationshipUsers by remember { mutableStateOf<List<NativeFollowUser>>(emptyList()) }
    var relationshipLoading by remember { mutableStateOf(false) }
    var relationshipMessage by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()


    fun loadFeed() {
        val viewerUid = auth.currentUser?.uid
        signedInUid = viewerUid
        loading = true
        error = null
        coroutineScope.launch {
            var feedStage = "public creator list"
            try {
                // Legacy public profile documents may omit isPrivate. Read a bounded public
                // projection page and exclude only records explicitly marked private.
                val creatorProfiles = firestore.collection("public_profiles").limit(100).get().await()
                val creatorIds = creatorProfiles.documents
                    .filter { it.getBoolean("isPrivate") != true }
                    .mapNotNull { profile -> resolveKlyroPublicProfileUid(profile.id, profile.getString("uid")) }
                    .take(30)
                    .toMutableSet()
                feedStage = "follow list"
                val followedIds = if (viewerUid != null) {
                    firestore.collection("follows").whereEqualTo("follower", viewerUid).get().await()
                        .documents.mapNotNull { it.getString("following") }.toSet()
                } else emptySet()
                followingUids = followedIds
                creatorIds.addAll(followedIds)
                if (viewerUid != null) creatorIds.add(viewerUid)

                val loaded = mutableListOf<NativeKlyroPost>()
                creatorIds.forEach { creatorUid ->
                    feedStage = "posts for creator"
                    val queries = if (creatorUid == viewerUid) {
                        listOf(
                            firestore.collection("videos").whereEqualTo("ownerUid", creatorUid)
                                .orderBy("created", com.google.firebase.firestore.Query.Direction.DESCENDING).limit(20)
                        )
                    } else {
                        buildList {
                            add(firestore.collection("videos").whereEqualTo("ownerUid", creatorUid)
                                .whereEqualTo("visibility", "public")
                                .orderBy("created", com.google.firebase.firestore.Query.Direction.DESCENDING).limit(20))
                            if (creatorUid in followedIds) {
                                add(firestore.collection("videos").whereEqualTo("ownerUid", creatorUid)
                                    .whereEqualTo("visibility", "followers")
                                    .orderBy("created", com.google.firebase.firestore.Query.Direction.DESCENDING).limit(20))
                            }
                        }
                    }
                    queries.forEach { query ->
                        val snapshot = query.get().await()
                        snapshot.documents.forEach { doc ->
                            val visibility = doc.getString("visibility") ?: "public"
                            if (!isKlyroPostVisibleToViewer(visibility, creatorUid, viewerUid, followedIds)) {
                                return@forEach
                            }
                            loaded.add(
                                NativeKlyroPost(
                                    id = doc.id,
                                    owner = doc.getString("owner") ?: "Creator",
                                    ownerUid = creatorUid,
                                    ownerPic = doc.getString("ownerPic") ?: "",
                                    title = doc.getString("title") ?: "",
                                    caption = doc.getString("caption") ?: "",
                                    imageUrl = if (doc.getString("mediaKind") == "image") doc.getString("url").orEmpty()
                                        else doc.getString("thumb").orEmpty(),
                                    mediaUrl = doc.getString("url").orEmpty(),
                                    mediaKind = doc.getString("mediaKind") ?: "",
                                    type = doc.getString("type") ?: "post",
                                    likes = (doc.get("likes") as? Number)?.toLong() ?: 0L,
                                    created = (doc.get("created") as? Number)?.toLong() ?: 0L,
                                    views = (doc.get("views") as? Number)?.toLong() ?: 0L
                                )
                            )
                        }
                    }
                }
                posts = loaded.distinctBy { it.id }.sortedByDescending { it.created }

                // Story reads are isolated from feed loading so a missing optional index
                // never makes the main feed unavailable. Every query is owner-scoped and
                // visibility-scoped to match the Firestore audience rules.
                try {
                    val storyRows = mutableListOf<NativeKlyroStory>()
                    creatorIds.forEach { creatorUid ->
                        val storyQueries = if (creatorUid == viewerUid) {
                            listOf(firestore.collection("stories").whereEqualTo("ownerUid", creatorUid).limit(30))
                        } else {
                            buildList {
                                add(firestore.collection("stories").whereEqualTo("ownerUid", creatorUid)
                                    .whereEqualTo("visibility", "public").limit(20))
                                if (creatorUid in followedIds) {
                                    add(firestore.collection("stories").whereEqualTo("ownerUid", creatorUid)
                                        .whereEqualTo("visibility", "followers").limit(20))
                                }
                            }
                        }
                        storyQueries.forEach { query ->
                            query.get().await().documents.forEach { doc ->
                                val visibility = doc.getString("visibility") ?: "public"
                                val expiresAt = (doc.get("expiresAt") as? Number)?.toLong() ?: 0L
                                val createdAt = (doc.get("created") as? Number)?.toLong() ?: 0L
                                val archived = doc.getBoolean("archived") == true
                                if (isKlyroStoryEligibleForViewer(
                                        visibility, creatorUid, viewerUid, followedIds,
                                        expiresAt, System.currentTimeMillis(), archived
                                    )) {
                                    storyRows.add(NativeKlyroStory(
                                        id = doc.id,
                                        ownerUid = creatorUid,
                                        owner = doc.getString("owner") ?: "Creator",
                                        ownerPic = doc.getString("ownerPic").orEmpty(),
                                        url = doc.getString("url").orEmpty(),
                                        type = doc.getString("type") ?: "image",
                                        caption = doc.getString("caption").orEmpty(),
                                        created = createdAt,
                                        expiresAt = expiresAt
                                    ))
                                }
                            }
                        }
                    }
                    stories = storyRows.distinctBy { it.id }.sortedBy { it.created }
                    storyLoadError = null
                } catch (exception: Exception) {
                    stories = emptyList()
                    storyLoadError = exception.localizedMessage ?: "Stories could not be loaded. Check your connection and retry."
                }
            } catch (exception: Exception) {
                android.util.Log.e("KlyroFeed", "Feed load failed during $feedStage", exception)
                val denied = exception is com.google.firebase.firestore.FirebaseFirestoreException &&
                    exception.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED
                error = if (denied) {
                    "Access was denied while loading the $feedStage. Check your account access and retry."
                } else {
                    exception.localizedMessage ?: "Could not load your feed. Check your connection and retry."
                }
                posts = emptyList()
            } finally {
                loading = false
            }
        }
    }

    suspend fun publishSelectedMedia() {
        if (editedMediaExportError != null) {
            mediaMessage = editedMediaExportError
            return
        }
        val exportFile = editedMediaExport
        val uri = exportFile?.let { android.net.Uri.fromFile(it) } ?: selectedMediaUri ?: return
        val uploadMime = if (exportFile != null) if (exportFile.extension == "mp4") "video/mp4" else "image/jpeg" else selectedMediaMime
        val uid = auth.currentUser?.uid
        if (uid == null) {
            mediaMessage = "Sign in before uploading."
            return
        }
        if (!uploadMime.startsWith("image/") && !uploadMime.startsWith("video/")) {
            mediaMessage = "Choose an image or video file before uploading."
            return
        }
        uploadingMedia = true
        mediaUploadProgress = 0f
        mediaMessage = "Uploading media…"
        try {
            val uploaded = withContext(Dispatchers.IO) {
                NativeCloudinaryUploader.upload(context.contentResolver, uri, uploadMime) { sent, total ->
                    if (total > 0L) context.mainExecutor.execute {
                        mediaUploadProgress = (sent.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    }
                }
            }
            val profile = firestore.collection("public_profiles").document(uid).get().await()
            val audience = if (profile.getBoolean("isPrivate") == true) "followers" else "public"
            val title = when (creationMode) {
                "reel" -> "Reel"
                else -> if (uploaded.resourceType == "video") "Video post" else "Photo post"
            }
            val post = hashMapOf<String, Any>(
                "title" to title,
                "caption" to mediaCaption.trim().take(5000),
                "url" to uploaded.secureUrl,
                "thumb" to uploaded.thumbnailUrl,
                "mediaKind" to uploaded.resourceType,
                "type" to if (creationMode == "reel") "short" else "post",
                "category" to "General",
                "owner" to (profile.getString("name") ?: profile.getString("username") ?: "Creator"),
                "ownerUid" to uid,
                "ownerPic" to profile.getString("pic").orEmpty(),
                "likes" to 0,
                "views" to 0,
                "created" to System.currentTimeMillis(),
                "visibility" to audience
            )
            firestore.collection("videos").add(post).await()
            mediaMessage = "Media post published."
            mediaCaption = ""
            selectedMediaUri = null
            selectedMediaMime = ""
            editedMediaExport?.delete()
            editedMediaExport = null
            editedMediaExportError = null
            loadFeed()
        } catch (exception: Exception) {
            mediaMessage = exception.localizedMessage ?: "Media upload failed."
        } finally {
            uploadingMedia = false
            mediaUploadProgress = 0f
        }
    }

    suspend fun publishSelectedStory() {
        if (editedMediaExportError != null) {
            mediaMessage = editedMediaExportError
            return
        }
        val exportFile = editedMediaExport
        val uri = exportFile?.let { android.net.Uri.fromFile(it) } ?: selectedMediaUri ?: return
        val uploadMime = if (exportFile != null) if (exportFile.extension == "mp4") "video/mp4" else "image/jpeg" else selectedMediaMime
        val uid = auth.currentUser?.uid
        if (uid == null) {
            mediaMessage = "Sign in before sharing a Story."
            return
        }
        if (!uploadMime.startsWith("image/") && !uploadMime.startsWith("video/")) {
            mediaMessage = "Choose an image or video for your Story."
            return
        }
        uploadingMedia = true
        mediaUploadProgress = 0f
        mediaMessage = "Uploading Story…"
        try {
            val uploaded = withContext(Dispatchers.IO) {
                NativeCloudinaryUploader.upload(context.contentResolver, uri, uploadMime) { sent, total ->
                    if (total > 0L) context.mainExecutor.execute {
                        mediaUploadProgress = (sent.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    }
                }
            }
            val profile = firestore.collection("public_profiles").document(uid).get().await()
            val now = System.currentTimeMillis()
            val audience = if (profile.getBoolean("isPrivate") == true) "followers" else "public"
            val story = hashMapOf<String, Any>(
                "url" to uploaded.secureUrl,
                "type" to uploaded.resourceType,
                "owner" to (profile.getString("name") ?: profile.getString("username") ?: "Creator"),
                "ownerUid" to uid,
                "ownerPic" to profile.getString("pic").orEmpty(),
                "created" to now,
                "expiresAt" to (now + 86_400_000L),
                "archived" to false,
                "highlighted" to false,
                "caption" to mediaCaption.trim().take(300),
                "visibility" to audience
            )
            firestore.collection("stories").add(story).await()
            mediaMessage = "Story shared. It expires in 24 hours."
            mediaCaption = ""
            selectedMediaUri = null
            selectedMediaMime = ""
            editedMediaExport?.delete()
            editedMediaExport = null
            editedMediaExportError = null
            loadFeed()
        } catch (exception: Exception) {
            mediaMessage = exception.localizedMessage ?: "Story upload failed."
        } finally {
            uploadingMedia = false
            mediaUploadProgress = 0f
        }
    }

    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val uid = auth.currentUser?.uid
            if (uid == null) {
                mediaMessage = "Sign in before uploading."
            } else {
                try {
                    context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: SecurityException) {
                    // Some document providers do not offer persistable grants.
                }
                editedMediaExport?.delete()
                editedMediaExport = null
                editedMediaExportError = null
                selectedMediaUri = uri
                selectedMediaMime = context.contentResolver.getType(uri).orEmpty()
                mediaMessage = if (selectedMediaMime.startsWith("image/") || selectedMediaMime.startsWith("video/")) {
                    "Media selected. Review it and publish when ready."
                } else {
                    "This file type is not supported. Choose an image or video."
                }
            }
        }
    }

    fun loadProfile() {
        val uid = auth.currentUser?.uid ?: return
        profileLoading = true
        profileMessage = null
        firestore.collection("public_profiles").document(uid).get()
            .addOnSuccessListener { doc ->
                profileName = doc.getString("name").orEmpty()
                profileUsername = doc.getString("username").orEmpty()
                profileBio = doc.getString("bio").orEmpty()
                profilePic = doc.getString("pic").orEmpty()
                profilePrivate = doc.getBoolean("isPrivate") == true
                profileLoading = false
            }
            .addOnFailureListener { exception ->
                profileMessage = exception.localizedMessage ?: "Could not load your profile."
                profileLoading = false
            }
    }

    LaunchedEffect(signedInUid) {
        likedPostIds = if (signedInUid == null) emptySet() else {
            context.getSharedPreferences("klyro_native_likes", android.content.Context.MODE_PRIVATE)
                .getStringSet("liked_" + signedInUid, emptySet())?.toSet() ?: emptySet()
        }
    }

    fun openCreatorProfile(uid: String) {
        creatorDialogUid = uid
        followMessage = null
        followRequestPending = false
        firestore.collection("public_profiles").document(uid).get()
            .addOnSuccessListener { doc ->
                creatorDialogName = doc.getString("name") ?: "Creator"
                creatorDialogUsername = doc.getString("username").orEmpty()
                creatorDialogBio = doc.getString("bio").orEmpty()
                creatorDialogPic = doc.getString("pic").orEmpty()
                creatorDialogPrivate = doc.getBoolean("isPrivate") == true
            }
            .addOnFailureListener { followMessage = it.localizedMessage ?: "Could not load creator profile." }
        val viewerUid = auth.currentUser?.uid
        if (viewerUid != null) {
            firestore.collection("follows").whereEqualTo("follower", viewerUid).get()
                .addOnSuccessListener { snapshot ->
                    followingUids = snapshot.documents.mapNotNull { it.getString("following") }.toSet()
                }
            firestore.collection("follow_requests").document("${viewerUid}_${uid}").get()
                .addOnSuccessListener { request -> followRequestPending = request.getString("status") == "pending" }
        }
    }

    fun toggleCreatorFollow() {
        val viewerUid = auth.currentUser?.uid
        val targetUid = creatorDialogUid
        if (viewerUid == null) { showSignIn = true; return }
        if (targetUid.isNullOrBlank() || targetUid == viewerUid || followBusy) return
        followBusy = true
        followMessage = null
        if (creatorDialogPrivate && targetUid !in followingUids) {
            if (followRequestPending) {
                followMessage = "Your follow request is awaiting approval."
                followBusy = false
                return
            }
            val request = mapOf(
                "from" to viewerUid,
                "to" to targetUid,
                "status" to "pending",
                "created" to System.currentTimeMillis()
            )
            firestore.collection("follow_requests").document("${viewerUid}_${targetUid}").set(request)
                .addOnSuccessListener {
                    followRequestPending = true
                    followMessage = "Follow request sent."
                    followBusy = false
                }
                .addOnFailureListener {
                    followMessage = it.localizedMessage ?: "Could not send follow request."
                    followBusy = false
                }
            return
        }
        val edge = firestore.collection("follows").document("${viewerUid}_${targetUid}")
        if (targetUid in followingUids) {
            edge.delete()
                .addOnSuccessListener { followingUids = followingUids - targetUid; followBusy = false }
                .addOnFailureListener { followMessage = it.localizedMessage ?: "Could not unfollow."; followBusy = false }
        } else {
            edge.set(mapOf("follower" to viewerUid, "following" to targetUid, "created" to System.currentTimeMillis()))
                .addOnSuccessListener { followingUids = followingUids + targetUid; followBusy = false }
                .addOnFailureListener { followMessage = it.localizedMessage ?: "Could not follow."; followBusy = false }
        }
    }

    fun loadNativeComments(postId: String) {
        commentsLoading = true
        commentMessage = null
        firestore.collection("comments").whereEqualTo("videoId", postId).limit(100).get()
            .addOnSuccessListener { snapshot ->
                nativeComments = snapshot.documents.map { doc ->
                    NativeKlyroComment(
                        id = doc.id,
                        name = doc.getString("name") ?: "User",
                        text = doc.getString("text") ?: "",
                        created = (doc.get("created") as? Number)?.toLong() ?: 0L
                    )
                }.sortedBy { it.created }
                commentsLoading = false
            }
            .addOnFailureListener { exception ->
                commentMessage = exception.localizedMessage ?: "Could not load comments."
                commentsLoading = false
            }
    }

    fun sendNativeComment() {
        val uid = auth.currentUser?.uid
        val postId = commentsPostId
        val body = commentDraft.trim()
        if (uid == null) { showSignIn = true; return }
        if (postId.isNullOrBlank() || body.isBlank() || body.length > 500 || commentSending) return
        commentSending = true
        commentMessage = null
        firestore.collection("public_profiles").document(uid).get()
            .addOnSuccessListener { profile ->
                val name = profile.getString("name") ?: profile.getString("username") ?: "User"
                val payload = hashMapOf<String, Any>(
                    "videoId" to postId,
                    "authorUid" to uid,
                    "name" to name,
                    "text" to body,
                    "created" to System.currentTimeMillis()
                )
                firestore.collection("comments").add(payload)
                    .addOnSuccessListener {
                        commentDraft = ""
                        loadNativeComments(postId)
                        commentSending = false
                    }
                    .addOnFailureListener { exception ->
                        commentMessage = exception.localizedMessage ?: "Could not post comment."
                        commentSending = false
                    }
            }
            .addOnFailureListener { exception ->
                commentMessage = exception.localizedMessage ?: "Could not load your profile."
                commentSending = false
            }
    }

    fun toggleNativeLike(post: NativeKlyroPost) {
        val uid = auth.currentUser?.uid
        if (uid == null) { showSignIn = true; return }
        if (post.id in likingPostIds) return
        val wasLiked = post.id in likedPostIds
        val delta = if (wasLiked) -1L else 1L
        likingPostIds = likingPostIds + post.id
        coroutineScope.launch {
            try {
                firestore.collection("videos").document(post.id).update("likes", FieldValue.increment(delta)).await()
                val updated = if (wasLiked) likedPostIds - post.id else likedPostIds + post.id
                likedPostIds = updated
                context.getSharedPreferences("klyro_native_likes", android.content.Context.MODE_PRIVATE).edit().putStringSet("liked_" + uid, updated).apply()
                posts = posts.map { item -> if (item.id == post.id) item.copy(likes = (item.likes + delta).coerceAtLeast(0L)) else item }
            } catch (exception: Exception) {
                likeMessage = exception.localizedMessage ?: "Could not update your like."
            } finally {
                likingPostIds = likingPostIds - post.id
            }
        }
    }

    fun openRelationshipList(profileUid: String, showFollowers: Boolean) {
        if (creatorDialogPrivate && profileUid != auth.currentUser?.uid && profileUid !in followingUids) {
            relationshipMessage = "Follow this private account to view its connections."
            return
        }
        showRelationshipList = true
        relationshipListTitle = if (showFollowers) "Followers" else "Following"
        relationshipUsers = emptyList()
        relationshipLoading = true
        relationshipMessage = null
        coroutineScope.launch {
            try {
                val field = if (showFollowers) "following" else "follower"
                val snapshot = firestore.collection("follows").whereEqualTo(field, profileUid).get().await()
                val userRows = snapshot.documents.mapNotNull { edge ->
                    val uid = edge.getString(if (showFollowers) "follower" else "following").orEmpty()
                    if (uid.isBlank()) null else {
                        val profile = firestore.collection("public_profiles").document(uid).get().await()
                        NativeFollowUser(uid, profile.getString("name") ?: "Klyro user", profile.getString("username").orEmpty(), profile.getString("pic").orEmpty())
                    }
                }
                relationshipUsers = userRows
            } catch (exception: Exception) {
                relationshipMessage = exception.localizedMessage ?: "Could not load this list."
            } finally { relationshipLoading = false }
        }
    }

    suspend fun refreshIncomingFollowRequests() {
        val uid = auth.currentUser?.uid ?: return
        followRequestsLoading = true
        followRequestsMessage = null
        try {
            val snapshot = firestore.collection("follow_requests").whereEqualTo("to", uid).get().await()
            incomingFollowRequests = snapshot.documents.filter { it.getString("status") == "pending" }.map { request ->
                val fromUid = request.getString("from").orEmpty()
                val profile = if (fromUid.isBlank()) null else firestore.collection("public_profiles").document(fromUid).get().await()
                NativeFollowRequest(request.id, fromUid, profile?.getString("name") ?: "Klyro user", profile?.getString("username").orEmpty(), profile?.getString("pic").orEmpty())
            }
        } catch (exception: Exception) {
            followRequestsMessage = exception.localizedMessage ?: "Could not load follow requests."
        } finally { followRequestsLoading = false }
    }

    fun refreshNotifications() {
        val uid = auth.currentUser?.uid
        if (uid == null) { showSignIn = true; return }
        notificationsLoading = true
        notificationsMessage = null
        coroutineScope.launch {
            try {
                val snapshot = firestore.collection("notifications").whereEqualTo("to", uid).limit(100).get().await()
                notifications = snapshot.documents.map { doc ->
                    NativeKlyroNotification(
                        id = doc.id,
                        from = doc.getString("from") ?: "Klyro user",
                        fromUid = doc.getString("fromUid").orEmpty(),
                        type = doc.getString("type") ?: "notification",
                        message = doc.getString("message").orEmpty(),
                        created = (doc.get("created") as? Number)?.toLong() ?: 0L,
                        read = doc.getBoolean("read") == true
                    )
                }.sortedByDescending { it.created }
            } catch (exception: Exception) {
                notificationsMessage = exception.localizedMessage ?: "Could not load notifications."
            } finally { notificationsLoading = false }
        }
    }

    fun markNotificationRead(notification: NativeKlyroNotification) {
        if (notification.read || notificationActionId != null) return
        notificationActionId = notification.id
        coroutineScope.launch {
            try {
                firestore.collection("notifications").document(notification.id).update("read", true).await()
                notifications = notifications.map { if (it.id == notification.id) it.copy(read = true) else it }
            } catch (exception: Exception) {
                notificationsMessage = exception.localizedMessage ?: "Could not mark notification as read."
            } finally { notificationActionId = null }
        }
    }

    fun markAllNotificationsRead() {
        val uid = auth.currentUser?.uid ?: return
        if (notificationActionId != null || notifications.none { !it.read }) return
        notificationActionId = "__all__"
        coroutineScope.launch {
            try {
                val snapshot = firestore.collection("notifications")
                    .whereEqualTo("to", uid).limit(400).get().await()
                val unread = snapshot.documents.filter { it.getBoolean("read") != true }
                if (unread.isNotEmpty()) {
                    val batch = firestore.batch()
                    unread.forEach { batch.update(it.reference, "read", true) }
                    batch.commit().await()
                }
                val changedIds = unread.map { it.id }.toSet()
                notifications = notifications.map { if (it.id in changedIds) it.copy(read = true) else it }
                notificationsMessage = null
            } catch (exception: Exception) {
                notificationsMessage = exception.localizedMessage ?: "Could not mark notifications as read."
            } finally { notificationActionId = null }
        }
    }

    fun openIncomingFollowRequests() {
        if (auth.currentUser == null) { showSignIn = true; return }
        showFollowRequests = true
        coroutineScope.launch { refreshIncomingFollowRequests() }
    }

    fun answerIncomingFollowRequest(request: NativeFollowRequest, accept: Boolean) {
        val ownerUid = auth.currentUser?.uid ?: return
        if (followRequestActionId != null) return
        followRequestActionId = request.id
        followRequestsMessage = null
        coroutineScope.launch {
            try {
                if (accept) firestore.collection("follows").document("${request.fromUid}_${ownerUid}")
                    .set(mapOf("follower" to request.fromUid, "following" to ownerUid, "created" to System.currentTimeMillis())).await()
                firestore.collection("follow_requests").document(request.id).delete().await()
                incomingFollowRequests = incomingFollowRequests.filterNot { it.id == request.id }
                followRequestsMessage = if (accept) "Follow request accepted." else "Follow request declined."
            } catch (exception: Exception) {
                followRequestsMessage = exception.localizedMessage ?: "Could not process this request."
            } finally { followRequestActionId = null }
        }
    }

    DisposableEffect(auth) {
        var authStateInitialized = false
        val authListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            val nextUid = firebaseAuth.currentUser?.uid
            if (!authStateInitialized || signedInUid != nextUid) {
                authStateInitialized = true
                signedInUid = nextUid
                showProfile = false
                if (nextUid == null) {
                    notifications = emptyList()
                    showNotifications = false
                    showDirectMessages = false
                } else {
                    refreshNotifications()
                }
                loadFeed()
            }
        }
        auth.addAuthStateListener(authListener)
        onDispose { auth.removeAuthStateListener(authListener) }
    }

    LaunchedEffect(Unit) {
        savedStudioDrafts = withContext(Dispatchers.IO) { CreatorStudioDraftStore.list(context) }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Klyro", fontWeight = FontWeight.Bold)
                        Text("  •  Native", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                    }
                },
                actions = {
                    if (signedInUid != null) {
                        TextButton(onClick = { showSettings = true }) { Text("Settings") }
                        TextButton(onClick = { showDirectMessages = true }) { Text("Messages") }
                        TextButton(onClick = { showNotifications = true; refreshNotifications() }) {
                            val unread = notifications.count { !it.read }
                            Text(if (unread > 0) "Inbox ($unread)" else "Inbox")
                        }
                        TextButton(onClick = { openIncomingFollowRequests() }) { Text("Requests") }
                    }
                    TextButton(onClick = { showSignIn = true }) {
                        Text(if (signedInUid == null) "Sign in" else "Account")
                    }
                }
            )
        },
        bottomBar = {
            Surface(shadowElevation = 8.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { reelsOnly = false }) { Text(if (!reelsOnly) "● Feed" else "Feed") }
                    TextButton(onClick = { reelsOnly = true }) { Text(if (reelsOnly) "● Reels" else "Reels") }
                    TextButton(onClick = {
                        showProfile = false
                        reelsOnly = false
                        onOpenLegacy()
                    }) { Text("More") }
                    TextButton(onClick = {
                        if (auth.currentUser == null) showSignIn = true
                        else {
                            showProfile = true
                            loadProfile()
                        }
                    }) { Text("Profile") }
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!showProfile) TextButton(onClick = { loadFeed() }) { Text("Refresh") }
                if (!showProfile && !reelsOnly) TextButton(onClick = { smartFeedEnabled = !smartFeedEnabled }) {
                    Text(if (smartFeedEnabled) "For You" else "Latest")
                }
                Text(
                    text = if (showProfile) "Your profile" else if (signedInUid == null) "Discover public posts" else "Following + public posts",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
            }
            if (!showProfile) {
                OutlinedTextField(
                    value = feedSearch,
                    onValueChange = { feedSearch = it },
                    singleLine = true,
                    label = { Text("Search posts and creators") },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
            if (!showProfile && storyLoadError != null) {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            storyLoadError ?: "Stories could not be loaded.",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = { loadFeed() }) { Text("Retry") }
                    }
                }
            }
            if (!showProfile && stories.isNotEmpty()) {
                val storyOwners = stories.distinctBy { it.ownerUid }
                androidx.compose.foundation.lazy.LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(storyOwners, key = { it.ownerUid }) { ownerStory ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable {
                                storyActionMessage = null
                                storyViewerIndex = stories.indexOfFirst { it.ownerUid == ownerStory.ownerUid }.takeIf { it >= 0 }
                            }
                        ) {
                            Box(
                                Modifier.size(66.dp).clip(CircleShape)
                                    .background(Color(0xFFB54BE8)).padding(3.dp)
                                    .background(MaterialTheme.colorScheme.background, CircleShape).padding(3.dp)
                                    .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                if (ownerStory.ownerPic.isNotBlank()) {
                                    AsyncImage(model = ownerStory.ownerPic, contentDescription = "${ownerStory.owner} story",
                                        modifier = Modifier.fillMaxSize().clip(CircleShape),
                                        contentScale = ContentScale.Crop)
                                } else {
                                    Text(ownerStory.owner.take(1).uppercase(), fontWeight = FontWeight.Bold)
                                }
                            }
                            Text(ownerStory.owner, style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
            if (showProfile) {
                if (profileLoading) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                } else if (signedInUid == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Sign in to view your profile.") }
                } else {
                    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), shape = RoundedCornerShape(20.dp)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (profilePic.isNotBlank()) AsyncImage(model = profilePic, contentDescription = "Your profile photo", modifier = Modifier.size(72.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                                else Box(Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) { Text(profileName.take(1).uppercase(), fontWeight = FontWeight.Bold) }
                                Column {
                                    Text(profileName.ifBlank { "Your profile" }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                                    Text("@${profileUsername}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(if (profilePrivate) "Private account" else "Public account", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            val myRecentPosts = posts.filter { it.ownerUid == signedInUid }
                            val recordedViews = myRecentPosts.sumOf { it.views.coerceAtLeast(0L) }
                            val recordedLikes = myRecentPosts.sumOf { it.likes.coerceAtLeast(0L) }
                            val recentLikeRate = KlyroAiFeatures.creatorInsights(
                                impressions = recordedViews,
                                likes = recordedLikes,
                                comments = 0L
                            )
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Creator insights · recent loaded posts", fontWeight = FontWeight.SemiBold)
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Column {
                                            Text("Posts", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(myRecentPosts.size.toString(), fontWeight = FontWeight.Bold)
                                        }
                                        Column {
                                            Text("Recorded views", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(recordedViews.toString(), fontWeight = FontWeight.Bold)
                                        }
                                        Column {
                                            Text("Likes", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Text(recordedLikes.toString(), fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    Text(
                                        if (recordedViews > 0L) "Like-to-view rate: %.1f%%".format(java.util.Locale.ROOT, recentLikeRate.likeRate)
                                        else "Like-to-view rate will appear when views are recorded.",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Text(
                                        "Based only on your recent posts already loaded here; comments and reach are not included.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            OutlinedTextField(value = profileName, onValueChange = { profileName = it.take(120) }, label = { Text("Name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            OutlinedTextField(value = profileUsername, onValueChange = { profileUsername = it.lowercase().filter { ch -> ch.isLetterOrDigit() || ch == '_' || ch == '.' }.take(30) }, label = { Text("Username") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            OutlinedTextField(value = profileBio, onValueChange = { profileBio = it.take(500) }, label = { Text("Bio") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
                            androidx.compose.material3.Switch(checked = profilePrivate, onCheckedChange = { profilePrivate = it })
                            Text("Private account", style = MaterialTheme.typography.labelLarge)
                            profileMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            Button(
                                enabled = !profileSaving && profileName.isNotBlank() && isValidKlyroUsername(profileUsername.trim()),
                                onClick = {
                                    val uid = auth.currentUser?.uid ?: return@Button
                                    if (!isValidKlyroUsername(profileUsername.trim())) {
                                        profileMessage = "Username must be 3–30 characters, start and end with a letter or number, and use only letters, numbers, dots or underscores."
                                        return@Button
                                    }
                                    profileSaving = true
                                    profileMessage = null
                                    coroutineScope.launch {
                                        try {
                                            val userDocs = firestore.collection("users")
                                                .whereEqualTo("uid", uid).get().await()
                                            // Never fan a profile edit out to ambiguous legacy identities.
                                            if (userDocs.size() != 1) {
                                                profileMessage = if (userDocs.isEmpty) {
                                                    "Your account profile could not be found. Please sign in again."
                                                } else {
                                                    "Your account has duplicate profile records. Profile changes are paused until the records are safely resolved."
                                                }
                                                return@launch
                                            }

                                            // Username ownership is reserved atomically by the trusted callable.
                                            val claimResult = FirebaseFunctions.getInstance()
                                                .getHttpsCallable("claimKlyroUsername")
                                                .call(mapOf("username" to profileUsername.trim()))
                                                .await()
                                            val canonicalUsername = (claimResult.getData() as? Map<*, *>)
                                                ?.get("username") as? String
                                                ?: throw IllegalStateException("The username service returned an invalid response.")

                                            val timestamp = System.currentTimeMillis()
                                            val publicUpdates = mapOf<String, Any>(
                                                "name" to profileName.trim(),
                                                "bio" to profileBio.trim(),
                                                "isPrivate" to profilePrivate,
                                                "updatedAt" to timestamp
                                            )
                                            val legacyUpdates = publicUpdates + mapOf(
                                                "username" to canonicalUsername
                                            )
                                            val batch = firestore.batch()
                                            batch.update(firestore.collection("public_profiles").document(uid), publicUpdates)
                                            batch.update(userDocs.documents.single().reference, legacyUpdates)
                                            batch.commit().await()
                                            profileUsername = canonicalUsername
                                            profileMessage = "Profile saved."
                                        } catch (exception: Exception) {
                                            profileMessage = exception.localizedMessage ?: "Could not save profile."
                                        } finally {
                                            profileSaving = false
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (profileSaving) "Saving…" else "Save profile") }
                        }
                    }
                }
            } else if (signedInUid != null && !reelsOnly) {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Create", fontWeight = FontWeight.SemiBold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("post" to "Post", "reel" to "Reel", "story" to "Story").forEach { (mode, label) ->
                                androidx.compose.material3.FilterChip(
                                    selected = creationMode == mode,
                                    onClick = { creationMode = mode },
                                    enabled = !uploadingMedia,
                                    label = { Text(label) }
                                )
                            }
                        }
                        if (savedStudioDrafts.isNotEmpty()) {
                            OutlinedButton(
                                onClick = {
                                    val latest = savedStudioDrafts.first()
                                    coroutineScope.launch {
                                        try {
                                            studioProject = withContext(Dispatchers.IO) {
                                                CreatorStudioDraftStore.load(context, latest.id)
                                            }
                                            if (studioProject != null) showCreatorStudio = true
                                            else mediaMessage = "That saved draft could not be found."
                                        } catch (exception: Exception) {
                                            mediaMessage = exception.localizedMessage ?: "Could not open saved draft."
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Open latest saved draft") }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { showNativeCamera = true },
                                modifier = Modifier.weight(1f),
                                enabled = !uploadingMedia
                            ) { Text("Camera") }
                            androidx.compose.material3.OutlinedButton(
                                onClick = { mediaPicker.launch(arrayOf("image/*", "video/*")) },
                                enabled = !uploadingMedia,
                                modifier = Modifier.weight(1f)
                            ) { Text(if (selectedMediaUri == null) "Gallery" else "Change media") }
                        }
                        selectedMediaUri?.let { uri ->
                            OutlinedButton(
                                onClick = {
                                    coroutineScope.launch {
                                        val durationMs = withContext(Dispatchers.IO) {
                                            if (selectedMediaMime.startsWith("image/")) 5_000L else {
                                                val retriever = MediaMetadataRetriever()
                                                try {
                                                    retriever.setDataSource(context, uri)
                                                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.coerceAtLeast(1_000L) ?: 5_000L
                                                } catch (_: Exception) { 5_000L }
                                                finally { retriever.release() }
                                            }
                                        }
                                        val trackId = "main_${UUID.randomUUID()}"
                                        val clip = StudioClip(
                                            id = "clip_${UUID.randomUUID()}",
                                            trackId = trackId,
                                            sourceUri = uri.toString(),
                                            mediaType = selectedMediaMime,
                                            timelineStartMs = 0L,
                                            sourceStartMs = 0L,
                                            sourceEndMs = durationMs
                                        )
                                        studioProject = StudioProject(
                                            id = "project_${UUID.randomUUID()}",
                                            title = if (selectedMediaMime.startsWith("image/")) "Photo edit" else "Video edit",
                                            aspectRatio = if (selectedMediaMime.startsWith("image/")) "4:5" else "9:16",
                                            tracks = listOf(StudioTrack(
                                                id = trackId,
                                                kind = if (selectedMediaMime.startsWith("image/")) StudioTrackKind.PHOTO else StudioTrackKind.VIDEO,
                                                name = if (selectedMediaMime.startsWith("image/")) "Photo" else "Video",
                                                clips = listOf(clip)
                                            ))
                                        )
                                        showCreatorStudio = true
                                    }
                                },
                                enabled = !uploadingMedia,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Edit in Creator Studio") }
                            if (studioProject != null) {
                                Text("An editing draft is saved in this session.", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                            }
                            if (selectedMediaMime.startsWith("image/")) {
                                AsyncImage(
                                    model = uri,
                                    contentDescription = "Selected photo preview",
                                    modifier = Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(14.dp))
                                )
                            } else if (selectedMediaMime.startsWith("video/")) {
                                val uploadPreviewPlayer = remember(uri) {
                                    ExoPlayer.Builder(context).build().apply {
                                        setMediaItem(MediaItem.fromUri(uri))
                                        prepare()
                                        playWhenReady = false
                                    }
                                }
                                DisposableEffect(uploadPreviewPlayer) {
                                    onDispose { uploadPreviewPlayer.release() }
                                }
                                AndroidView(
                                    factory = { viewContext ->
                                        PlayerView(viewContext).apply {
                                            player = uploadPreviewPlayer
                                            useController = true
                                            resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                                        }
                                    },
                                    update = { playerView -> playerView.player = uploadPreviewPlayer },
                                    modifier = Modifier.fillMaxWidth().height(320.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = {
                                    selectedMediaUri = null
                                    selectedMediaMime = ""
                                    editedMediaExport?.delete()
                                    editedMediaExport = null
                                    editedMediaExportError = null
                                    mediaMessage = "Selection cleared."
                                }, enabled = !uploadingMedia) { Text("Remove") }
                                Button(
                                    onClick = {
                                        coroutineScope.launch {
                                            if (creationMode == "story") publishSelectedStory()
                                            else publishSelectedMedia()
                                        }
                                    },
                                    enabled = !uploadingMedia && selectedMediaMime.let { mime ->
                                        (mime.startsWith("image/") || mime.startsWith("video/")) &&
                                            (creationMode != "reel" || mime.startsWith("video/"))
                                    }
                                ) {
                                    Text(
                                        when {
                                            uploadingMedia -> "Uploading…"
                                            creationMode == "story" -> "Share Story"
                                            creationMode == "reel" -> "Publish Reel"
                                            else -> "Publish Post"
                                        }
                                    )
                                }
                            }
                        }
                        if (uploadingMedia) {
                            androidx.compose.material3.LinearProgressIndicator(
                                progress = mediaUploadProgress,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text("${(mediaUploadProgress * 100).toInt()}% uploaded", style = MaterialTheme.typography.labelSmall)
                        }
                        mediaMessage?.let { Text(it, color = if (it.contains("failed", true) || it.contains("not supported", true)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
                        OutlinedTextField(
                            value = mediaCaption,
                            onValueChange = { mediaCaption = it.take(5000) },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Add a caption to your photo or video…") },
                            supportingText = { Text("${mediaCaption.length}/5000") },
                            minLines = 2,
                            maxLines = 5
                        )
                        TextButton(
                            onClick = {
                                val existingTags = Regex("#[\\p{L}\\p{N}_]+")
                                    .findAll(mediaCaption.lowercase())
                                    .map { it.value }
                                    .toSet()
                                val suggestions = KlyroAiFeatures.suggestHashtags(mediaCaption)
                                    .filterNot { it.lowercase() in existingTags }
                                if (suggestions.isNotEmpty()) {
                                    mediaCaption = (mediaCaption.trimEnd() + " " + suggestions.joinToString(" "))
                                        .trim().take(5000)
                                }
                            },
                            enabled = mediaCaption.isNotBlank() && mediaCaption.length < 5000
                        ) { Text("Suggest hashtags") }
                        TextButton(
                            onClick = {
                                captionIdeas = if (captionIdeas.isEmpty()) {
                                    KlyroAiFeatures.suggestCaptionIdeas(mediaCaption)
                                } else emptyList()
                            },
                            enabled = mediaCaption.isNotBlank()
                        ) { Text(if (captionIdeas.isEmpty()) "Caption ideas" else "Hide caption ideas") }
                        if (captionIdeas.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                captionIdeas.forEach { idea ->
                                    TextButton(
                                        onClick = {
                                            mediaCaption = (mediaCaption.trimEnd() + "\n" + idea).trim().take(5000)
                                            captionIdeas = emptyList()
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(idea, modifier = Modifier.fillMaxWidth())
                                    }
                                }
                            }
                        }
                        if (mediaCaption.isNotBlank() && KlyroAiFeatures.inspectContent(mediaCaption).suspicious) {
                            Text(
                                "Please review this caption for possible spam signals before publishing.",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        OutlinedTextField(
                            value = postDraft,
                            onValueChange = { postDraft = it.take(200) },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Share a text post with your community…") },
                            supportingText = { Text("${postDraft.length}/200") }
                        )
                        publishMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        Button(
                            enabled = !publishing && postDraft.isNotBlank(),
                            onClick = {
                                val user = auth.currentUser ?: return@Button
                                val body = postDraft.trim()
                                if (body.isEmpty()) return@Button
                                publishing = true
                                publishMessage = null
                                firestore.collection("public_profiles").document(user.uid).get()
                                    .addOnSuccessListener { profile ->
                                        val name = profile.getString("name")
                                            ?: profile.getString("username") ?: "Creator"
                                        val pic = profile.getString("pic").orEmpty()
                                        val audience = if (profile.getBoolean("isPrivate") == true) "followers" else "public"
                                        val post = hashMapOf<String, Any>(
                                            "title" to body,
                                            "caption" to "",
                                            "url" to "",
                                            "thumb" to "",
                                            "mediaKind" to "text",
                                            "type" to "post",
                                            "category" to "General",
                                            "owner" to name,
                                            "ownerUid" to user.uid,
                                            "ownerPic" to pic,
                                            "likes" to 0,
                                            "views" to 0,
                                            "created" to System.currentTimeMillis(),
                                            "visibility" to audience
                                        )
                                        firestore.collection("videos").add(post)
                                            .addOnSuccessListener {
                                                postDraft = ""
                                                publishMessage = "Post published."
                                                loadFeed()
                                            }
                                            .addOnFailureListener { exception ->
                                                publishMessage = exception.localizedMessage ?: "Could not publish post."
                                            }
                                            .addOnCompleteListener { publishing = false }
                                    }
                                    .addOnFailureListener { exception ->
                                        publishMessage = exception.localizedMessage ?: "Could not load your profile."
                                        publishing = false
                                    }
                            },
                            modifier = Modifier.align(Alignment.End)
                        ) { Text(if (publishing) "Publishing…" else "Publish") }
                    }
                }
            }
            if (!showProfile) {
                likeMessage?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp)) }
                when {
                loading && posts.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                error != null && posts.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Feed couldn't load", fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            error.orEmpty(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(onClick = { loadFeed() }) { Text("Try again") }
                    }
                }
                else -> {
                    val term = feedSearch.trim().lowercase()
                    val filteredPosts = posts.filter { post ->
                        (if (reelsOnly) post.type == "short" else post.type != "short") &&
                            (term.isBlank() || post.owner.lowercase().contains(term) || post.title.lowercase().contains(term) || post.caption.lowercase().contains(term))
                    }
                    // Rank only posts already fetched and authorized by the existing audience checks.
                    // Latest remains available as a deterministic chronological fallback.
                    val visible = if (smartFeedEnabled && !reelsOnly && term.isBlank()) {
                        val now = System.currentTimeMillis()
                        filteredPosts.sortedWith(
                            compareByDescending<NativeKlyroPost> { post ->
                                KlyroAiFeatures.feedScore(
                                    KlyroAiFeatures.FeedSignals(
                                        postId = post.id,
                                        authorUid = post.ownerUid,
                                        likes = post.likes.coerceIn(0L, 1_000_000L).toInt(),
                                        viewerFollowsAuthor = post.ownerUid in followingUids,
                                        viewerLiked = post.id in likedPostIds,
                                        ageHours = if (post.created > 0L) {
                                            ((now - post.created).coerceAtLeast(0L) / 3_600_000.0)
                                        } else 24.0
                                    )
                                )
                            }.thenBy { it.id }
                        )
                    } else {
                        filteredPosts.sortedByDescending { it.created }
                    }
                    if (visible.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                            Text(if (term.isNotBlank()) "No matching posts found." else if (reelsOnly) "No public Reels found yet." else "No posts found yet.")
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(visible, key = { it.id }) { post ->
                                NativePostCard(post = post, liked = post.id in likedPostIds, likeBusy = post.id in likingPostIds, onLike = { toggleNativeLike(post) }, onComment = { commentsPostId = post.id; loadNativeComments(post.id) }, onOpenProfile = { openCreatorProfile(post.ownerUid) })
                            }
                        }
                    }
                }
                }
            }
        }
    }

    storyViewerIndex?.takeIf { stories.isNotEmpty() }?.let { startIndex ->
        val frames = stories.map { item ->
            KlyroStoryFrame(
                id = item.id,
                ownerId = item.ownerUid,
                ownerName = item.owner,
                mediaUrl = item.url,
                avatarUrl = item.ownerPic.takeIf { it.isNotBlank() },
                mediaType = item.type,
                caption = item.caption,
                createdAtLabel = if (item.created > 0L) {
                    android.text.format.DateUtils.getRelativeTimeSpanString(
                        item.created,
                        System.currentTimeMillis(),
                        android.text.format.DateUtils.MINUTE_IN_MILLIS
                    ).toString()
                } else ""
            )
        }
        Dialog(
            onDismissRequest = { storyViewerIndex = null; storyActionMessage = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            KlyroStoryViewer(
                stories = frames,
                initialIndex = startIndex.coerceIn(frames.indices),
                likedStoryIds = likedStoryIds,
                likingStoryIds = likingStoryIds,
                onClose = { storyViewerIndex = null; storyActionMessage = null },
                onPrevious = { storyActionMessage = null; storyViewerIndex = ((storyViewerIndex ?: 0) - 1).coerceAtLeast(0) },
                onNext = {
                    val next = (storyViewerIndex ?: 0) + 1
                    storyActionMessage = null
                    if (next < frames.size) storyViewerIndex = next else storyViewerIndex = null
                },
                onStorySeen = { frame ->
                    val uid = auth.currentUser?.uid
                    if (uid != null) {
                        coroutineScope.launch {
                            runCatching {
                                val storyRef = firestore.collection("stories").document(frame.id)
                                if (uid != frame.ownerId) {
                                    val receipt = storyRef.collection("views").document(uid)
                                    if (!receipt.get().await().exists()) {
                                        receipt.set(mapOf("viewerUid" to uid, "created" to System.currentTimeMillis())).await()
                                    }
                                }
                                val reactionExists = storyRef.collection("reactions").document(uid).get().await().exists()
                                likedStoryIds = if (reactionExists) likedStoryIds + frame.id else likedStoryIds - frame.id
                            }
                        }
                    } else {
                        likedStoryIds = likedStoryIds - frame.id
                    }
                },
                actionMessage = storyActionMessage,
                onReply = { frame, replyText, onComplete ->
                    val senderUid = auth.currentUser?.uid
                    if (senderUid == null) {
                        storyActionMessage = "Sign in to reply to a Story."
                        onComplete(false)
                    } else if (senderUid == frame.ownerId) {
                        storyActionMessage = "You cannot reply to your own Story."
                        onComplete(false)
                    } else {
                        storyActionMessage = "Sending reply…"
                        coroutineScope.launch {
                            val result = runCatching {
                                firestore.collection("notifications").add(
                                    buildKlyroStoryReplyNotification(
                                        senderUid = senderUid,
                                        senderName = auth.currentUser?.displayName.orEmpty().ifBlank { "Klyro user" },
                                        recipientUid = frame.ownerId,
                                        replyText = replyText,
                                        createdAt = System.currentTimeMillis()
                                    )
                                ).await()
                            }
                            storyActionMessage = if (result.isSuccess) {
                                "Story reply sent."
                            } else {
                                "Could not send reply. Your text is still here; try again."
                            }
                            onComplete(result.isSuccess)
                        }
                    }
                },
                onLike = { frame ->
                    val uid = auth.currentUser?.uid
                    if (uid == null) {
                        storyActionMessage = "Sign in to like a Story."
                    } else if (uid == frame.ownerId) {
                        storyActionMessage = "You cannot like your own Story."
                    } else if (frame.id in likingStoryIds) {
                        // Ignore repeated taps while this Story reaction write is in flight.
                    } else {
                        likingStoryIds = likingStoryIds + frame.id
                        storyActionMessage = "Updating reaction…"
                        coroutineScope.launch {
                            val reaction = firestore.collection("stories").document(frame.id)
                                .collection("reactions").document(uid)
                            val result = runCatching {
                                if (reaction.get().await().exists()) {
                                    reaction.delete().await()
                                    false
                                } else {
                                    reaction.set(buildKlyroStoryReactionPayload(uid, System.currentTimeMillis())).await()
                                    true
                                }
                            }
                            storyActionMessage = when {
                                result.isFailure -> "Could not update Story reaction. Check permissions or connection."
                                result.getOrNull() == true -> {
                                    likedStoryIds = likedStoryIds + frame.id
                                    "Story liked."
                                }
                                else -> {
                                    likedStoryIds = likedStoryIds - frame.id
                                    "Story like removed."
                                }
                            }
                            likingStoryIds = likingStoryIds - frame.id
                        }
                    }
                },
                mediaContent = { frame ->
                    if (frame.mediaType == "video") NativeVideoPlayer(url = frame.mediaUrl, thumbnailUrl = "")
                    else AsyncImage(model = frame.mediaUrl, contentDescription = "Story by ${frame.ownerName}",
                        modifier = Modifier.fillMaxSize())
                }
            )
        }
    }

    if (showFollowRequests) {
        AlertDialog(
            onDismissRequest = { showFollowRequests = false },
            title = { Text("Follow requests") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (followRequestsLoading) CircularProgressIndicator()
                    followRequestsMessage?.let { Text(it, color = if (it.startsWith("Could not")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
                    if (!followRequestsLoading && incomingFollowRequests.isEmpty()) Text("No pending follow requests.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(incomingFollowRequests, key = { it.id }) { request ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                if (request.pic.isNotBlank()) AsyncImage(model = request.pic, contentDescription = "Requester profile photo", modifier = Modifier.size(42.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                                else Box(Modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) { Text(request.name.take(1).uppercase()) }
                                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                    Text(request.name, fontWeight = FontWeight.SemiBold)
                                    if (request.username.isNotBlank()) Text("@${request.username}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                                }
                                TextButton(onClick = { answerIncomingFollowRequest(request, true) }, enabled = followRequestActionId == null) { Text("Accept") }
                                TextButton(onClick = { answerIncomingFollowRequest(request, false) }, enabled = followRequestActionId == null) { Text("Decline") }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showFollowRequests = false }) { Text("Close") } }
        )
    }

    if (showRelationshipList) {
        AlertDialog(
            onDismissRequest = { showRelationshipList = false },
            title = { Text(relationshipListTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (relationshipLoading) CircularProgressIndicator()
                    relationshipMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (!relationshipLoading && relationshipUsers.isEmpty() && relationshipMessage == null) Text("No accounts to show yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(relationshipUsers, key = { it.uid }) { user ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                if (user.pic.isNotBlank()) AsyncImage(model = user.pic, contentDescription = "Profile photo", modifier = Modifier.size(40.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                    Text(user.name, fontWeight = FontWeight.SemiBold)
                                    if (user.username.isNotBlank()) Text("@${user.username}", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showRelationshipList = false }) { Text("Close") } }
        )
    }

    creatorDialogUid?.let { creatorUid ->
        AlertDialog(
            onDismissRequest = { creatorDialogUid = null },
            title = { Text(creatorDialogName.ifBlank { "Creator profile" }) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (creatorDialogPic.isNotBlank()) AsyncImage(model = creatorDialogPic, contentDescription = "Creator profile photo", modifier = Modifier.size(72.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                    if (creatorDialogUsername.isNotBlank()) Text("@${creatorDialogUsername}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (creatorDialogBio.isNotBlank()) Text(creatorDialogBio)
                    Text(if (creatorDialogPrivate) "Private account" else "Public account", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { openRelationshipList(creatorUid, true) }) { Text("Followers") }
                        TextButton(onClick = { openRelationshipList(creatorUid, false) }) { Text("Following") }
                    }
                    followMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    relationshipMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                if (auth.currentUser?.uid != creatorUid) {
                    Button(onClick = { toggleCreatorFollow() }, enabled = !followBusy) {
                        Text(if (followBusy) "Please wait…" else if (creatorUid in followingUids) "Following" else if (creatorDialogPrivate && followRequestPending) "Requested" else "Follow")
                    }
                }
            },
            dismissButton = { TextButton(onClick = { creatorDialogUid = null }) { Text("Close") } }
        )
    }

    commentsPostId?.let { postId ->
        AlertDialog(
            onDismissRequest = { commentsPostId = null },
            title = { Text("Comments") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (commentsLoading) CircularProgressIndicator()
                    LazyColumn(Modifier.height(240.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(nativeComments, key = { it.id }) { comment ->
                            Column {
                                Text(comment.name, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium)
                                Text(comment.text)
                            }
                        }
                    }
                    commentMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    OutlinedTextField(
                        value = commentDraft,
                        onValueChange = { commentDraft = it.take(500) },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Add a comment…") },
                        supportingText = { Text(commentDraft.length.toString() + "/500") }
                    )
                }
            },
            confirmButton = {
                Button(onClick = { sendNativeComment() }, enabled = !commentSending && commentDraft.isNotBlank()) {
                    Text(if (commentSending) "Posting…" else "Post")
                }
            },
            dismissButton = { TextButton(onClick = { commentsPostId = null }) { Text("Close") } }
        )
    }

    if (showCreatorStudio && studioProject != null) {
        Dialog(
            onDismissRequest = { showCreatorStudio = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                CreatorStudioScreen(
                    project = studioProject!!,
                    onProjectChange = { studioProject = it },
                    onCancel = { showCreatorStudio = false },
                    onSaveDraft = { project ->
                        studioProject = project
                        coroutineScope.launch {
                            try {
                                withContext(Dispatchers.IO) { CreatorStudioDraftStore.save(context, project) }
                                savedStudioDrafts = withContext(Dispatchers.IO) { CreatorStudioDraftStore.list(context) }
                                showCreatorStudio = false
                                mediaMessage = "Draft saved on this device. You can reopen it later; original media is unchanged."
                            } catch (exception: Exception) {
                                mediaMessage = exception.localizedMessage ?: "Could not save Creator Studio draft."
                            }
                        }
                    },
                    onContinue = { project ->
                        studioProject = project
                        coroutineScope.launch {
                            try {
                                withContext(Dispatchers.IO) { CreatorStudioDraftStore.save(context, project) }
                                savedStudioDrafts = withContext(Dispatchers.IO) { CreatorStudioDraftStore.list(context) }
                                val photoClips = project.tracks.flatMap { it.clips }.filter { it.mediaType.startsWith("image/") }
                                val allClips = project.tracks.flatMap { it.clips }
                                val videoClips = allClips.filter { it.mediaType.startsWith("video/") }
                                editedMediaExport?.delete()
                                editedMediaExport = null
                                if (photoClips.size == 1 && allClips.size == 1) {
                                    val exported = withContext(Dispatchers.IO) {
                                        StudioPhotoExporter.export(context, project, photoClips.single())
                                    }
                                    editedMediaExport = exported
                                    editedMediaExportError = null
                                    mediaMessage = "Edited photo exported. Publish media to upload this edited JPEG."
                                } else if (videoClips.isNotEmpty() && project.tracks.all {
                                        it.kind in setOf(
                                            com.alonenitin.mytube.editor.StudioTrackKind.VIDEO,
                                            com.alonenitin.mytube.editor.StudioTrackKind.AUDIO,
                                            com.alonenitin.mytube.editor.StudioTrackKind.VOICEOVER
                                        )
                                    }) {
                                    val exported = StudioVideoExporter.export(context, project, videoClips)
                                    editedMediaExport = exported
                                    editedMediaExportError = null
                                    mediaMessage = "Edited video sequence exported. Publish media to upload this MP4."
                                } else if (videoClips.isNotEmpty()) {
                                    editedMediaExportError = "This timeline contains unsupported mixed or layered media. Use one contiguous video track; save the draft while multi-track export is being developed."
                                    mediaMessage = editedMediaExportError
                                } else {
                                    editedMediaExportError = "Export currently supports one photo or one video clip only. Save the draft or simplify the timeline."
                                    mediaMessage = editedMediaExportError
                                }
                                showCreatorStudio = false
                            } catch (exception: Exception) {
                                val hasMedia = project.tracks.flatMap { it.clips }.any { it.mediaType.startsWith("image/") || it.mediaType.startsWith("video/") }
                                if (hasMedia) {
                                    editedMediaExport?.delete()
                                    editedMediaExport = null
                                    editedMediaExportError = "Media export failed. The original file will not be published as an edited version."
                                }
                                mediaMessage = exception.localizedMessage ?: "Could not save or export the Creator Studio draft."
                            }
                        }
                    }
                )
            }
        }
    }

    if (showDirectMessages && auth.currentUser != null) {
        NativeKlyroDirectMessagesDialog(
            auth = auth,
            firestore = firestore,
            onDismiss = { showDirectMessages = false }
        )
    }

    if (showSettings && auth.currentUser != null) {
        NativeKlyroSettingsDialog(
            auth = auth,
            firestore = firestore,
            darkTheme = darkTheme,
            themeMode = themeMode,
            onThemeModeChange = onThemeModeChange,
            onDismiss = { showSettings = false },
            onSignedOut = {
                showSettings = false
                signedInUid = null
                showProfile = false
                loadFeed()
            }
        )
    }

    if (showNotifications) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { showNotifications = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Notifications", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Text(
                                "${notifications.count { !it.read }} unread updates",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { showNotifications = false }) { Text("Close") }
                    }
                    HorizontalDivider()
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            androidx.compose.material3.FilterChip(
                                selected = !unreadNotificationsOnly,
                                onClick = { unreadNotificationsOnly = false },
                                label = { Text("All · ${notifications.size}") }
                            )
                            androidx.compose.material3.FilterChip(
                                selected = unreadNotificationsOnly,
                                onClick = { unreadNotificationsOnly = true },
                                label = { Text("Unread · ${notifications.count { !it.read }}") }
                            )
                        }
                        TextButton(onClick = { refreshNotifications() }, enabled = !notificationsLoading) {
                            Text(if (notificationsLoading) "Loading…" else "Refresh")
                        }
                    }
                    if (notifications.any { !it.read }) {
                        TextButton(
                            onClick = { markAllNotificationsRead() },
                            modifier = Modifier.align(Alignment.End).padding(end = 16.dp),
                            enabled = notificationActionId == null
                        ) {
                            Text(if (notificationActionId == "__all__") "Saving…" else "Mark all as read")
                        }
                    }
                    notificationsMessage?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
                    }
                    if (notificationsLoading && notifications.isEmpty()) {
                        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    } else {
                        val visibleNotifications = filterKlyroNotifications(notifications, unreadNotificationsOnly)
                        if (visibleNotifications.isEmpty() && notificationsMessage == null) {
                            Box(Modifier.fillMaxWidth().weight(1f).padding(28.dp), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("♡", style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.primary)
                                    Text(
                                        if (unreadNotificationsOnly) "You're all caught up" else "No notifications yet",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        "When people follow, like, or comment, updates will appear here.",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                Modifier.weight(1f).fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(visibleNotifications, key = { it.id }) { item ->
                                    val activity = when (item.type) {
                                        "story_reply" -> "replied to your Story"
                                        "follow_request" -> "sent you a follow request"
                                        "follow" -> "started following you"
                                        "like" -> "liked your content"
                                        "comment" -> "commented on your content"
                                        else -> item.type.replace('_', ' ')
                                    }
                                    val symbol = when (item.type) {
                                        "follow", "follow_request" -> "＋"
                                        "like" -> "♥"
                                        "comment", "story_reply" -> "▤"
                                        else -> "•"
                                    }
                                    Card(
                                        modifier = Modifier.fillMaxWidth().clickable {
                                            markNotificationRead(item)
                                            if (item.fromUid.isNotBlank()) openCreatorProfile(item.fromUid)
                                        },
                                        shape = RoundedCornerShape(16.dp),
                                        colors = CardDefaults.cardColors(
                                            containerColor = if (item.read) MaterialTheme.colorScheme.surface
                                            else MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.62f)
                                        )
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Box(
                                                Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(item.from.take(1).uppercase().ifBlank { "K" }, fontWeight = FontWeight.Bold)
                                                Box(
                                                    Modifier.align(Alignment.BottomEnd).size(18.dp).clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.primary),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(symbol, color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelSmall)
                                                }
                                            }
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                                Text(
                                                    buildString {
                                                        append(item.from.ifBlank { "Someone" })
                                                        append(" ")
                                                        append(activity)
                                                    },
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = if (item.read) FontWeight.Normal else FontWeight.SemiBold
                                                )
                                                if (item.message.isNotBlank()) {
                                                    Text(item.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                if (item.created > 0L) {
                                                    Text(
                                                        android.text.format.DateUtils.getRelativeTimeSpanString(
                                                            item.created, System.currentTimeMillis(),
                                                            android.text.format.DateUtils.MINUTE_IN_MILLIS
                                                        ).toString(),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                            if (!item.read) {
                                                Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNativeCamera) {
        NativeKlyroCameraDialog(
            onDismiss = { showNativeCamera = false },
            onCaptured = { uri, mime ->
                selectedMediaUri = uri
                selectedMediaMime = mime
                mediaMessage = (if (mime.startsWith("video/")) "Video recorded." else "Photo captured.") + " Opening Creator Studio…"
                showNativeCamera = false
                coroutineScope.launch {
                    try {
                        val durationMs = withContext(Dispatchers.IO) {
                            if (mime.startsWith("image/")) 5_000L else {
                                val retriever = MediaMetadataRetriever()
                                try {
                                    retriever.setDataSource(context, uri)
                                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                                        ?.toLongOrNull()?.coerceAtLeast(1_000L) ?: 5_000L
                                } catch (_: Exception) {
                                    5_000L
                                } finally {
                                    retriever.release()
                                }
                            }
                        }
                        val photo = mime.startsWith("image/")
                        val trackId = "main_${UUID.randomUUID()}"
                        val clip = StudioClip(
                            id = "clip_${UUID.randomUUID()}",
                            trackId = trackId,
                            sourceUri = uri.toString(),
                            mediaType = mime,
                            timelineStartMs = 0L,
                            sourceStartMs = 0L,
                            sourceEndMs = durationMs
                        )
                        studioProject = StudioProject(
                            id = "project_${UUID.randomUUID()}",
                            title = if (photo) "Photo edit" else "Video edit",
                            aspectRatio = if (photo) "4:5" else "9:16",
                            tracks = listOf(
                                StudioTrack(
                                    id = trackId,
                                    kind = if (photo) StudioTrackKind.PHOTO else StudioTrackKind.VIDEO,
                                    name = if (photo) "Photo" else "Video",
                                    clips = listOf(clip)
                                )
                            )
                        )
                        showCreatorStudio = true
                        mediaMessage = "Media ready in Creator Studio."
                    } catch (exception: Exception) {
                        mediaMessage = exception.localizedMessage ?: "Could not open captured media in Creator Studio."
                    }
                }
            }
        )
    }

    if (showSignIn) {
        NativePhoneSignInDialog(
            auth = auth,
            onDismiss = { showSignIn = false },
            onSignedIn = {
                signedInUid = auth.currentUser?.uid
                showSignIn = false
                loadFeed()
                refreshNotifications()
            }
        )
    }
}



private suspend fun applyKlyroPhotoFilter(
    context: android.content.Context,
    source: android.net.Uri,
    filter: String
): android.net.Uri = withContext(Dispatchers.IO) {
    if (filter == "Original") return@withContext source
    val bitmap = context.contentResolver.openInputStream(source)?.use {
        android.graphics.BitmapFactory.decodeStream(it)
    } ?: return@withContext source
    val matrix = when (filter) {
        "Mono" -> android.graphics.ColorMatrix().apply { setSaturation(0f) }
        "Warm" -> android.graphics.ColorMatrix(floatArrayOf(
            1f, 0f, 0f, 0f, 18f,
            0f, 1f, 0f, 0f, 5f,
            0f, 0f, 1f, 0f, -12f,
            0f, 0f, 0f, 1f, 0f
        ))
        "Cool" -> android.graphics.ColorMatrix(floatArrayOf(
            1f, 0f, 0f, 0f, -8f,
            0f, 1f, 0f, 0f, 2f,
            0f, 0f, 1f, 0f, 18f,
            0f, 0f, 0f, 1f, 0f
        ))
        "Fade" -> android.graphics.ColorMatrix(floatArrayOf(
            .86f, 0f, 0f, 0f, 24f,
            0f, .86f, 0f, 0f, 24f,
            0f, 0f, .86f, 0f, 24f,
            0f, 0f, 0f, 1f, 0f
        ))
        else -> android.graphics.ColorMatrix()
    }
    val outputBitmap = android.graphics.Bitmap.createBitmap(bitmap.width, bitmap.height, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(outputBitmap)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        colorFilter = android.graphics.ColorMatrixColorFilter(matrix)
    }
    canvas.drawBitmap(bitmap, 0f, 0f, paint)
    bitmap.recycle()
    val values = android.content.ContentValues().apply {
        put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "Klyro_Filtered_" + System.currentTimeMillis() + ".jpg")
        put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        if (android.os.Build.VERSION.SDK_INT >= 29) put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Klyro")
    }
    val destination = context.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: run { outputBitmap.recycle(); return@withContext source }
    val saved = context.contentResolver.openOutputStream(destination)?.use {
        outputBitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 94, it)
    } ?: false
    outputBitmap.recycle()
    if (saved) destination else {
        context.contentResolver.delete(destination, null, null)
        source
    }
}

@Composable
private fun NativeKlyroCameraDialog(
    onDismiss: () -> Unit,
    onCaptured: (android.net.Uri, String) -> Unit
) {
    val context = LocalContext.current
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var cameraGranted by remember { mutableStateOf(androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    var audioGranted by remember { mutableStateOf(androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    var pendingVideoStart by remember { mutableStateOf(false) }
    var permissionDenied by remember { mutableStateOf(false) }
    var cameraSettingsRequired by remember { mutableStateOf(false) }
    var audioPermissionDenied by remember { mutableStateOf(false) }
    var audioSettingsRequired by remember { mutableStateOf(false) }
    fun openKlyroAppSettings() {
        val intent = android.content.Intent(
            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            android.net.Uri.parse("package:" + context.packageName)
        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
    var message by remember { mutableStateOf<String?>(null) }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraGranted = granted
        permissionDenied = !granted
        val activity = context as? android.app.Activity
        cameraSettingsRequired = !granted && activity != null &&
            !androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(activity, android.Manifest.permission.CAMERA)
    }
    val audioPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        audioGranted = granted
        audioPermissionDenied = !granted
        val activity = context as? android.app.Activity
        audioSettingsRequired = !granted && activity != null &&
            !androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(activity, android.Manifest.permission.RECORD_AUDIO)
        if (!granted) {
            pendingVideoStart = false
            message = if (audioSettingsRequired)
                "Microphone access is blocked. Enable it in app settings to record video with sound."
            else "Microphone permission is needed for video sound. You can try again."
        } else {
            message = "Microphone access granted. Tap record to start video."
        }
    }
    DisposableEffect(owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                val cameraNow = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED
                val audioNow = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
                cameraGranted = cameraNow
                audioGranted = audioNow
                if (cameraNow) {
                    permissionDenied = false
                    cameraSettingsRequired = false
                }
                if (audioNow) {
                    audioPermissionDenied = false
                    audioSettingsRequired = false
                }
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    var camera by remember { mutableStateOf<androidx.camera.core.Camera?>(null) }
    var imageCapture by remember { mutableStateOf<androidx.camera.core.ImageCapture?>(null) }
    var videoCapture by remember { mutableStateOf<androidx.camera.video.VideoCapture<androidx.camera.video.Recorder>?>(null) }
    var recording by remember { mutableStateOf<androidx.camera.video.Recording?>(null) }
    var recordingActive by remember { mutableStateOf(false) }
    var recordingDurationSeconds by remember { mutableIntStateOf(0) }
    var videoMode by remember { mutableStateOf(false) }
    var videoQuality by remember { mutableStateOf("HD") }
    var lens by remember { mutableIntStateOf(androidx.camera.core.CameraSelector.LENS_FACING_BACK) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var switchingLens by remember { mutableStateOf(false) }
    var timer by remember { mutableIntStateOf(0) }
    var photoFilter by remember { mutableStateOf("Original") }
    var showAdvancedCameraControls by remember { mutableStateOf(false) }
    var flashEnabled by remember { mutableStateOf(false) }
    var showCompositionGrid by remember { mutableStateOf(false) }
    var exposureIndex by remember { mutableIntStateOf(0) }
    var exposureMin by remember { mutableIntStateOf(0) }
    var exposureMax by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var countdown by remember { mutableStateOf(false) }
    var countdownJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var reviewUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var originalPhotoUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var reviewMime by remember { mutableStateOf("") }
    val preview = remember { androidx.camera.view.PreviewView(context).apply {
        scaleType = androidx.camera.view.PreviewView.ScaleType.FILL_CENTER
        implementationMode = androidx.camera.view.PreviewView.ImplementationMode.COMPATIBLE
    } }

    LaunchedEffect(Unit) { if (!cameraGranted) cameraPermission.launch(android.Manifest.permission.CAMERA) }
    DisposableEffect(Unit) {
        onDispose {
            countdownJob?.cancel()
            pendingVideoStart = false
            try { recording?.stop() } catch (_: Exception) {}
        }
    }
    DisposableEffect(cameraGranted, lens, videoQuality, owner) {
        if (cameraGranted) {
            val future = androidx.camera.lifecycle.ProcessCameraProvider.getInstance(context)
            future.addListener({
                try {
                    val provider = future.get()
                    val previewUseCase = androidx.camera.core.Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                    val photo = androidx.camera.core.ImageCapture.Builder().setCaptureMode(androidx.camera.core.ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
                    val requestedQuality = when (videoQuality) {
                        "FHD" -> androidx.camera.video.Quality.FHD
                        "SD" -> androidx.camera.video.Quality.SD
                        else -> androidx.camera.video.Quality.HD
                    }
                    val recorder = androidx.camera.video.Recorder.Builder()
                        .setQualitySelector(
                            androidx.camera.video.QualitySelector.from(
                                requestedQuality,
                                androidx.camera.video.FallbackStrategy.lowerQualityOrHigherThan(androidx.camera.video.Quality.SD)
                            )
                        )
                        .build()
                    val video = androidx.camera.video.VideoCapture.withOutput(recorder)
                    val selector = androidx.camera.core.CameraSelector.Builder().requireLensFacing(lens).build()
                    if (!provider.hasCamera(selector)) {
                        camera = null
                        imageCapture = null
                        videoCapture = null
                        message = if (lens == androidx.camera.core.CameraSelector.LENS_FACING_FRONT)
                            "This device does not have a front camera."
                        else "This device does not have a rear camera."
                        return@addListener
                    }
                    provider.unbindAll()
                    camera = provider.bindToLifecycle(owner, selector, previewUseCase, photo, video)
                    imageCapture = photo
                    videoCapture = video
                    camera?.cameraControl?.setZoomRatio(zoom)
                    val exposureRange = camera?.cameraInfo?.exposureState?.exposureCompensationRange
                    if (exposureRange != null) {
                        exposureMin = exposureRange.lower
                        exposureMax = exposureRange.upper
                        exposureIndex = 0.coerceIn(exposureMin, exposureMax)
                    }
                    imageCapture?.flashMode = if (flashEnabled && lens == androidx.camera.core.CameraSelector.LENS_FACING_BACK)
                        androidx.camera.core.ImageCapture.FLASH_MODE_ON
                    else androidx.camera.core.ImageCapture.FLASH_MODE_OFF
                    camera?.cameraControl?.enableTorch(flashEnabled && lens == androidx.camera.core.CameraSelector.LENS_FACING_BACK)
                } catch (e: Exception) { message = e.localizedMessage ?: "Camera could not start on this device." }
            }, context.mainExecutor)
            onDispose {
                try { recording?.stop() } catch (_: Exception) {}
                try { if (future.isDone) future.get().unbindAll() } catch (_: Exception) {}
            }
        } else onDispose { }
    }

    fun startVideoRecording() {
        val video = videoCapture ?: run { message = "Video camera is still starting."; return }
        if (!audioGranted) {
            pendingVideoStart = true
            busy = false
            if (audioSettingsRequired) {
                message = "Enable microphone permission in app settings, then return to Klyro."
                openKlyroAppSettings()
            } else {
                audioPermission.launch(android.Manifest.permission.RECORD_AUDIO)
            }
            return
        }
        val values = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Video.Media.DISPLAY_NAME, "Klyro_" + System.currentTimeMillis() + ".mp4")
            put(android.provider.MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (android.os.Build.VERSION.SDK_INT >= 29) put(android.provider.MediaStore.Video.Media.RELATIVE_PATH, "Movies/Klyro")
        }
        val output = androidx.camera.video.MediaStoreOutputOptions.Builder(
            context.contentResolver,
            android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(values).build()
        try {
            recording = video.output.prepareRecording(context, output)
                .withAudioEnabled()
                .start(context.mainExecutor) { event ->
                    if (event is androidx.camera.video.VideoRecordEvent.Start) {
                        recordingDurationSeconds = 0
                        recordingActive = true
                        message = "Recording in progress"
                    } else if (event is androidx.camera.video.VideoRecordEvent.Status) {
                        recordingDurationSeconds = (event.recordingStats.recordedDurationNanos / 1_000_000_000L).toInt()
                    } else if (event is androidx.camera.video.VideoRecordEvent.Finalize) {
                        recordingActive = false
                        recording = null
                        busy = false
                        val outputUri = event.outputResults.outputUri
                        if (event.hasError()) {
                            if (outputUri != android.net.Uri.EMPTY) {
                                try { context.contentResolver.delete(outputUri, null, null) } catch (_: Exception) {}
                            }
                            message = when (event.error) {
                                androidx.camera.video.VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE ->
                                    "Not enough storage. Free some space and try again."
                                androidx.camera.video.VideoRecordEvent.Finalize.ERROR_RECORDER_ERROR ->
                                    "The camera recorder stopped unexpectedly. Please try again."
                                androidx.camera.video.VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA ->
                                    "No usable video was created. Please record again."
                                else -> "Video recording failed. Please try again."
                            }
                        } else if (outputUri == android.net.Uri.EMPTY) {
                            message = "Video finished, but its saved file could not be found."
                        } else {
                            reviewUri = outputUri
                            reviewMime = "video/mp4"
                        }
                    }
                }
        } catch (e: Exception) {
            recordingActive = false
            busy = false
            message = e.localizedMessage ?: "Could not start video recording."
        }
    }

    LaunchedEffect(audioGranted, pendingVideoStart, videoCapture, recordingActive, reviewUri) {
        // Wait for both microphone permission and CameraX binding before consuming the request.
        if (audioGranted && pendingVideoStart && videoCapture != null &&
            !recordingActive && reviewUri == null
        ) {
            pendingVideoStart = false
            startVideoRecording()
        }
    }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = {
            countdownJob?.cancel()
            pendingVideoStart = false
            when {
                recordingActive -> {
                    recording?.stop()
                    message = "Finishing video…"
                }
                reviewUri != null -> {
                    reviewUri = null
                    reviewMime = ""
                    message = "Ready to capture another shot."
                }
                else -> onDismiss()
            }
        },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Box(Modifier.fillMaxSize()) {
                AndroidView(
                    factory = { preview },
                    modifier = Modifier.fillMaxSize().pointerInput(camera) {
                        detectTransformGestures { _, _, zoomChange, _ ->
                            val zoomState = camera?.cameraInfo?.zoomState?.value
                            if (zoomState != null && !recordingActive) {
                                val maxUiZoom = minOf(zoomState.maxZoomRatio, 3f)
                                zoom = (zoom * zoomChange).coerceIn(zoomState.minZoomRatio, maxUiZoom)
                                camera?.cameraControl?.setZoomRatio(zoom)
                            }
                        }
                    }
                )
                if (reviewUri == null && !videoMode) {
                    val previewTint = when (photoFilter) {
                        "Warm" -> Color(0x22FF9A45)
                        "Cool" -> Color(0x223F9DFF)
                        "Mono" -> Color(0x18000000)
                        "Fade" -> Color(0x20E8DCC8)
                        else -> Color.Transparent
                    }
                    if (previewTint != Color.Transparent) {
                        Box(Modifier.fillMaxSize().background(previewTint))
                    }
                }
                if (showCompositionGrid && reviewUri == null) {
                    Canvas(Modifier.fillMaxSize()) {
                        val gridColor = Color.White.copy(alpha = 0.55f)
                        val lineWidth = 1.dp.toPx()
                        val verticalOne = size.width / 3f
                        val verticalTwo = size.width * 2f / 3f
                        val horizontalOne = size.height / 3f
                        val horizontalTwo = size.height * 2f / 3f
                        drawLine(gridColor, androidx.compose.ui.geometry.Offset(verticalOne, 0f), androidx.compose.ui.geometry.Offset(verticalOne, size.height), lineWidth)
                        drawLine(gridColor, androidx.compose.ui.geometry.Offset(verticalTwo, 0f), androidx.compose.ui.geometry.Offset(verticalTwo, size.height), lineWidth)
                        drawLine(gridColor, androidx.compose.ui.geometry.Offset(0f, horizontalOne), androidx.compose.ui.geometry.Offset(size.width, horizontalOne), lineWidth)
                        drawLine(gridColor, androidx.compose.ui.geometry.Offset(0f, horizontalTwo), androidx.compose.ui.geometry.Offset(size.width, horizontalTwo), lineWidth)
                    }
                }
                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
                    androidx.compose.material3.Surface(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                        shape = RoundedCornerShape(18.dp),
                        color = Color(0xCC101014)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = {
                                    if (recordingActive) {
                                        recording?.stop()
                                        message = "Finishing video…"
                                    } else {
                                        countdownJob?.cancel()
                                        pendingVideoStart = false
                                        onDismiss()
                                    }
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(if (recordingActive) "Finish" else "✕ Close", color = Color.White)
                            }
                            Text(
                                if (videoMode) "KLYRO · VIDEO" else "KLYRO · PHOTO",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleSmall
                            )
                            TextButton(
                                onClick = {
                                    if (!recordingActive && !switchingLens) {
                                        switchingLens = true
                                        val nextLens = if (lens == androidx.camera.core.CameraSelector.LENS_FACING_BACK) androidx.camera.core.CameraSelector.LENS_FACING_FRONT else androidx.camera.core.CameraSelector.LENS_FACING_BACK
                                        val selector = androidx.camera.core.CameraSelector.Builder().requireLensFacing(nextLens).build()
                                        val providerFuture = androidx.camera.lifecycle.ProcessCameraProvider.getInstance(context)
                                        providerFuture.addListener({
                                            try {
                                                if (providerFuture.get().hasCamera(selector)) {
                                                    lens = nextLens
                                                    zoom = 1f
                                                } else message = if (nextLens == androidx.camera.core.CameraSelector.LENS_FACING_FRONT) "Front camera is not available on this device." else "Rear camera is not available on this device."
                                            } catch (_: Exception) { message = "Could not switch camera. Please try again." }
                                            finally { switchingLens = false }
                                        }, context.mainExecutor)
                                    }
                                },
                                enabled = !recordingActive && !switchingLens,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) { Text(if (switchingLens) "Switching…" else "Flip", color = Color.White) }
                        }
                    }
                    if (!cameraGranted) {
                        Column(Modifier.fillMaxWidth().background(Color(0xCC171717), RoundedCornerShape(18.dp)).padding(18.dp)) {
                            Text(
                                if (cameraSettingsRequired) "Camera access is blocked. Enable it in app settings to take photos and videos."
                                else if (permissionDenied) "Camera permission was denied. Allow access to continue."
                                else "Allow camera access to take photos and record videos.",
                                color = Color.White
                            )
                            Button(onClick = {
                                if (cameraSettingsRequired) {
                                    openKlyroAppSettings()
                                } else {
                                    cameraPermission.launch(android.Manifest.permission.CAMERA)
                                }
                            }) {
                                Text(if (cameraSettingsRequired) "Open app settings" else "Allow camera")
                            }
                        }
                    } else {
                        if (showAdvancedCameraControls) {
                        Column(
                            Modifier.fillMaxWidth()
                                .heightIn(max = 440.dp)
                                .verticalScroll(rememberScrollState())
                                .clip(RoundedCornerShape(22.dp))
                                .background(Color(0xCC101014))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                androidx.compose.material3.FilterChip(
                                    selected = flashEnabled,
                                    onClick = {
                                        flashEnabled = !flashEnabled
                                        val supported = lens == androidx.camera.core.CameraSelector.LENS_FACING_BACK
                                        imageCapture?.flashMode = if (flashEnabled && supported)
                                            androidx.camera.core.ImageCapture.FLASH_MODE_ON
                                        else androidx.camera.core.ImageCapture.FLASH_MODE_OFF
                                        camera?.cameraControl?.enableTorch(flashEnabled && supported)
                                        if (!supported && flashEnabled) message = "Flash is available on the rear camera only."
                                    },
                                    enabled = !recordingActive && lens == androidx.camera.core.CameraSelector.LENS_FACING_BACK,
                                    label = { Text(if (lens != androidx.camera.core.CameraSelector.LENS_FACING_BACK) "Flash unavailable" else if (flashEnabled) "Flash on" else "Flash off") }
                                )
                                Text("Exposure", color = Color.White, style = MaterialTheme.typography.labelMedium)
                                Text(if (exposureIndex > 0) "+$exposureIndex" else exposureIndex.toString(), color = Color.White, style = MaterialTheme.typography.labelSmall)
                            }
                            if (exposureMin < exposureMax) {
                                androidx.compose.material3.Slider(
                                    value = exposureIndex.toFloat(),
                                    onValueChange = { value ->
                                        exposureIndex = value.toInt().coerceIn(exposureMin, exposureMax)
                                        camera?.cameraControl?.setExposureCompensationIndex(exposureIndex)
                                    },
                                    valueRange = exposureMin.toFloat()..exposureMax.toFloat(),
                                    enabled = !recordingActive
                                )
                            }
                            if (!videoMode) {
                                Text("Photo look · preview tint; final look applied on capture", color = Color.White, style = MaterialTheme.typography.labelSmall)
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf("Original", "Warm", "Cool", "Mono", "Fade").forEach { look ->
                                        androidx.compose.material3.FilterChip(
                                            selected = photoFilter == look,
                                            onClick = { photoFilter = look },
                                            enabled = !recordingActive,
                                            label = { Text(look) }
                                        )
                                    }
                                }
                            }
                            if (videoMode) {
                                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("Video quality · device-supported target", color = Color.White, style = MaterialTheme.typography.labelMedium)
                                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        listOf("SD", "HD", "FHD").forEach { quality ->
                                            androidx.compose.material3.FilterChip(
                                                selected = videoQuality == quality,
                                                onClick = { if (!recordingActive && !busy) videoQuality = quality },
                                                enabled = !recordingActive && !busy,
                                                label = { Text(quality) }
                                            )
                                        }
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Composition grid", color = Color.White, style = MaterialTheme.typography.labelMedium)
                                androidx.compose.material3.FilterChip(
                                    selected = showCompositionGrid,
                                    onClick = { showCompositionGrid = !showCompositionGrid },
                                    enabled = !recordingActive,
                                    label = { Text(if (showCompositionGrid) "On" else "Off") }
                                )
                            }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Zoom", color = Color.White, style = MaterialTheme.typography.labelMedium)
                                Text(String.format(java.util.Locale.US, "%.1fx", zoom), color = Color.White, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                            }
                            val zoomUiMax = camera?.cameraInfo?.zoomState?.value
                                ?.let { minOf(it.maxZoomRatio, 3f) }?.coerceAtLeast(1f) ?: 3f
                            androidx.compose.material3.Slider(
                                value = zoom.coerceIn(1f, zoomUiMax),
                                onValueChange = { value ->
                                    val safeZoom = value.coerceIn(1f, zoomUiMax)
                                    zoom = safeZoom
                                    camera?.cameraControl?.setZoomRatio(safeZoom)
                                },
                                valueRange = 1f..zoomUiMax,
                                steps = if (zoomUiMax > 1.05f) 19 else 0,
                                enabled = !recordingActive && camera != null && zoomUiMax > 1f
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                listOf(1f, 1.5f, 2f, 3f).filter { it <= zoomUiMax + 0.01f }.forEach { factor ->
                                    androidx.compose.material3.FilterChip(
                                        selected = kotlin.math.abs(zoom - factor) < 0.05f,
                                        onClick = {
                                            val safeZoom = factor.coerceIn(1f, zoomUiMax)
                                            zoom = safeZoom
                                            camera?.cameraControl?.setZoomRatio(safeZoom)
                                        },
                                        enabled = !recordingActive && camera != null,
                                        label = { Text(factor.toString() + "x") }
                                    )
                                }
                            }
                            if (!videoMode) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Timer", color = Color.White)
                                    listOf(0, 3, 5, 10).forEach { seconds ->
                                        androidx.compose.material3.FilterChip(
                                            selected = timer == seconds,
                                            onClick = { timer = seconds },
                                            enabled = !countdown && !busy,
                                            label = { Text(if (seconds == 0) "Off" else seconds.toString() + "s") }
                                        )
                                    }
                                    if (countdown) {
                                        TextButton(onClick = {
                                            countdownJob?.cancel()
                                            message = "Countdown cancelled."
                                        }) { Text("Cancel", color = Color.White) }
                                    }
                                }
                            }
                        }
                        }
                        // Keep the live camera preview clean; advanced tools open only on demand.
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                            androidx.compose.material3.Surface(
                                shape = RoundedCornerShape(50),
                                color = Color(0xCC101014)
                            ) {
                                TextButton(
                                    onClick = { showAdvancedCameraControls = !showAdvancedCameraControls },
                                    enabled = !recordingActive,
                                    modifier = Modifier.heightIn(min = 44.dp)
                                ) {
                                    Text(
                                        if (showAdvancedCameraControls) "Close tools" else "Edit camera settings",
                                        color = Color.White
                                    )
                                }
                            }
                        }
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color(0xCC101014)).padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (recordingActive) {
                                Text(
                                    "●  %02d:%02d".format(recordingDurationSeconds / 60, recordingDurationSeconds % 60),
                                    color = Color.Red,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
                                androidx.compose.material3.FilterChip(selected = !videoMode, onClick = { if (!recordingActive) videoMode = false }, enabled = !recordingActive, label = { Text("PHOTO") })
                                androidx.compose.material3.FilledIconButton(
                                    onClick = {
                                        if (videoMode) {
                                            if (recordingActive) {
                                                recording?.stop()
                                                message = "Finishing video…"
                                            } else if (!busy) {
                                                busy = true
                                                startVideoRecording()
                                            }
                                        } else {
                                            val activeCapture = imageCapture ?: return@FilledIconButton
                                            if (busy || countdown) return@FilledIconButton
                                            countdownJob = scope.launch {
                                                countdown = true
                                                try {
                                                    for (remaining in timer downTo 1) {
                                                        message = "Taking photo in " + remaining + "…"
                                                        kotlinx.coroutines.delay(1000)
                                                    }
                                                } finally {
                                                    countdown = false
                                                    countdownJob = null
                                                }
                                                busy = true
                                                val values = android.content.ContentValues().apply {
                                                    put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "Klyro_" + System.currentTimeMillis() + ".jpg")
                                                    put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                                                    if (android.os.Build.VERSION.SDK_INT >= 29) put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Klyro")
                                                }
                                                val output = androidx.camera.core.ImageCapture.OutputFileOptions.Builder(
                                                    context.contentResolver,
                                                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                                                    values
                                                ).build()
                                                activeCapture.takePicture(output, context.mainExecutor, object : androidx.camera.core.ImageCapture.OnImageSavedCallback {
                                                    override fun onImageSaved(result: androidx.camera.core.ImageCapture.OutputFileResults) {
                                                        val uri = result.savedUri
                                                        if (uri != null) {
                                                            scope.launch {
                                                                message = if (photoFilter == "Original") "Photo saved." else "Applying $photoFilter look…"
                                                                try {
                                                                    val filtered = applyKlyroPhotoFilter(context, uri, photoFilter)
                                                                    originalPhotoUri = if (filtered != uri) uri else null
                                                                    busy = false
                                                                    reviewUri = filtered
                                                                    reviewMime = "image/jpeg"
                                                                } catch (e: Exception) {
                                                                    busy = false
                                                                    message = e.localizedMessage ?: "Filter could not be applied; original photo is ready."
                                                                    originalPhotoUri = null
                                                                    reviewUri = uri
                                                                    reviewMime = "image/jpeg"
                                                                }
                                                            }
                                                        } else {
                                                            busy = false
                                                            message = "Photo saved, but media location was unavailable."
                                                        }
                                                    }
                                                    override fun onError(exception: androidx.camera.core.ImageCaptureException) {
                                                        busy = false
                                                        message = exception.localizedMessage ?: "Photo capture failed."
                                                    }
                                                })
                                            }
                                        }
                                    },
                                    enabled = !busy && !countdown && (if (videoMode) videoCapture != null else imageCapture != null),
                                    modifier = Modifier.size(76.dp)
                                ) {
                                    Box(
                                        Modifier.size(if (recordingActive) 30.dp else 54.dp)
                                            .clip(if (recordingActive) RoundedCornerShape(8.dp) else CircleShape)
                                            .background(if (videoMode) Color.Red else Color.White)
                                    )
                                }
                                androidx.compose.material3.FilterChip(
                                    selected = videoMode,
                                    onClick = { if (!recordingActive) videoMode = true },
                                    enabled = !recordingActive,
                                    label = { Text("VIDEO") }
                                )
                            }
                            message?.let { Text(it, color = Color.White, style = MaterialTheme.typography.labelMedium) }
                        }
                    }
                    if (reviewUri != null) {
                        val previewUri = reviewUri!!
                        val reviewPlayer = remember(previewUri, reviewMime) {
                            if (reviewMime.startsWith("video/")) {
                                ExoPlayer.Builder(context).build().apply {
                                    setMediaItem(MediaItem.fromUri(previewUri))
                                    prepare()
                                    playWhenReady = false
                                }
                            } else null
                        }
                        DisposableEffect(reviewPlayer) {
                            onDispose { reviewPlayer?.release() }
                        }
                        Column(
                            Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding().padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(if (reviewMime.startsWith("video/")) "Review your video" else "Review your photo", color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                                if (reviewPlayer != null) {
                                    AndroidView(
                                        factory = { PlayerView(context).apply { player = reviewPlayer; useController = true } },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    AsyncImage(
                                        model = previewUri,
                                        contentDescription = "Captured media preview",
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Fit
                                    )
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Small bottom-left edit action: opens the shared Creator Studio before publishing.
                                OutlinedButton(
                                    onClick = {
                                        onCaptured(previewUri, reviewMime)
                                        originalPhotoUri?.let { original ->
                                            if (original != previewUri) {
                                                try { context.contentResolver.delete(original, null, null) } catch (_: Exception) {}
                                            }
                                        }
                                        originalPhotoUri = null
                                        onDismiss()
                                    },
                                    modifier = Modifier.heightIn(min = 44.dp)
                                ) { Text("✎ Edit", color = Color.White) }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            try { context.contentResolver.delete(previewUri, null, null) } catch (_: Exception) {}
                                            originalPhotoUri?.let { original ->
                                                if (original != previewUri) {
                                                    try { context.contentResolver.delete(original, null, null) } catch (_: Exception) {}
                                                }
                                            }
                                            originalPhotoUri = null
                                            reviewUri = null
                                            reviewMime = ""
                                            message = "Ready for another capture."
                                        },
                                        modifier = Modifier.heightIn(min = 44.dp)
                                    ) { Text("Retake", color = Color.White) }
                                    Button(
                                        onClick = {
                                            onCaptured(previewUri, reviewMime)
                                            originalPhotoUri?.let { original ->
                                                if (original != previewUri) {
                                                    try { context.contentResolver.delete(original, null, null) } catch (_: Exception) {}
                                                }
                                            }
                                            originalPhotoUri = null
                                            onDismiss()
                                        },
                                        modifier = Modifier.heightIn(min = 44.dp)
                                    ) { Text("Continue") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NativePostCard(post: NativeKlyroPost, liked: Boolean, likeBusy: Boolean, onLike: () -> Unit, onComment: () -> Unit, onOpenProfile: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(14.dp).clickable(onClick = onOpenProfile),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (post.ownerPic.isNotBlank()) {
                    AsyncImage(
                        model = post.ownerPic,
                        contentDescription = "Creator profile photo",
                        modifier = Modifier.size(40.dp).clip(CircleShape),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) { Text(post.owner.take(1).uppercase(), fontWeight = FontWeight.Bold) }
                }
                Column(Modifier.padding(start = 10.dp)) {
                    Text(post.owner, fontWeight = FontWeight.SemiBold)
                    val postAge = if (post.created > 0L) {
                        android.text.format.DateUtils.getRelativeTimeSpanString(
                            post.created,
                            System.currentTimeMillis(),
                            android.text.format.DateUtils.MINUTE_IN_MILLIS
                        ).toString()
                    } else {
                        if (post.type == "short") "Reel" else "Post"
                    }
                    Text(postAge, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                }
            }
            if (post.mediaKind == "image" && post.imageUrl.isNotBlank()) {
                AsyncImage(
                    model = post.imageUrl,
                    contentDescription = post.title.ifBlank { "Post image" },
                    modifier = Modifier.fillMaxWidth().height(320.dp),
                    contentScale = ContentScale.Crop
                )
            } else if (post.mediaKind == "video" && post.mediaUrl.isNotBlank()) {
                NativeVideoPlayer(url = post.mediaUrl, thumbnailUrl = post.imageUrl)
            } else if (post.mediaKind != "text" && post.imageUrl.isNotBlank()) {
                AsyncImage(
                    model = post.imageUrl,
                    contentDescription = post.title.ifBlank { "Post media thumbnail" },
                    modifier = Modifier.fillMaxWidth().height(230.dp),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(post.title.ifBlank { post.caption }, style = MaterialTheme.typography.titleMedium)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                TextButton(onClick = onLike, enabled = !likeBusy) { Text(if (likeBusy) "Updating…" else if (liked) "♥ Liked" else "♡ Like", color = if (liked) Color(0xFFE54864) else MaterialTheme.colorScheme.onSurface) }
                Text(post.likes.toString() + " likes", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = onComment) { Text("Comments") }
            }
            if (post.title.isNotBlank() || post.caption.isNotBlank()) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                    if (post.title.isNotBlank()) Text(post.title, fontWeight = FontWeight.SemiBold)
                    if (post.caption.isNotBlank()) Text(post.caption, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun NativeVideoPlayer(url: String, thumbnailUrl: String) {
    var playbackRequested by remember(url) { mutableStateOf(false) }
    if (!playbackRequested) {
        Box(
            modifier = Modifier.fillMaxWidth().height(240.dp).clickable { playbackRequested = true },
            contentAlignment = Alignment.Center
        ) {
            if (thumbnailUrl.isNotBlank()) {
                AsyncImage(
                    model = thumbnailUrl,
                    contentDescription = "Video thumbnail. Tap to play.",
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(Modifier.fillMaxSize().background(Color(0xFF20242B)))
            }
            Surface(color = Color(0xAA000000), shape = CircleShape) {
                Text("▶  Play", color = Color.White, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp), fontWeight = FontWeight.SemiBold)
            }
        }
    } else {
        val context = LocalContext.current
        val player = remember(url) {
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(MediaItem.fromUri(url))
                playWhenReady = false
                prepare()
            }
        }
        DisposableEffect(player) {
            onDispose { player.release() }
        }
        AndroidView(
            factory = { viewContext ->
                PlayerView(viewContext).apply {
                    this.player = player
                    useController = true
                    controllerAutoShow = true
                }
            },
            update = { view -> view.player = player },
            modifier = Modifier.fillMaxWidth().height(240.dp)
        )
    }
}

@Composable
private fun NativePhoneSignInDialog(
    auth: FirebaseAuth,
    onDismiss: () -> Unit,
    onSignedIn: () -> Unit
) {
    var phone by remember { mutableStateOf("+91") }
    var code by remember { mutableStateOf("") }
    var verificationId by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val activity = LocalContext.current as android.app.Activity
    val googleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
            try {
                val token = task.getResult(com.google.android.gms.common.api.ApiException::class.java).idToken
                if (token.isNullOrBlank()) {
                    message = "Google did not return an ID token. Check Firebase OAuth configuration."
                } else {
                    busy = true
                    KlyroAuthGateway(auth).signInWithGoogleIdToken(token) { success, error ->
                        busy = false
                        if (success) onSignedIn() else message = error ?: "Google sign-in failed."
                    }
                }
            } catch (exception: Exception) {
                message = exception.localizedMessage ?: "Google sign-in was cancelled or failed."
            }
        }
    }

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Card(shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Sign in to Klyro", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Continue with Google or use your phone number with country code.")
                androidx.compose.material3.OutlinedButton(
                    onClick = {
                        val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                            .requestIdToken(activity.getString(R.string.default_web_client_id))
                            .requestEmail()
                            .build()
                        googleLauncher.launch(GoogleSignIn.getClient(activity, options).signInIntent)
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Continue with Google") }
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("Phone number") },
                    singleLine = true,
                    enabled = verificationId == null,
                    modifier = Modifier.fillMaxWidth()
                )
                if (verificationId != null) {
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it.filter(Char::isDigit).take(6) },
                        label = { Text("SMS verification code") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (busy) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                Button(
                    onClick = {
                        busy = true
                        message = null
                        if (verificationId == null) {
                            val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                                override fun onVerificationCompleted(credential: com.google.firebase.auth.PhoneAuthCredential) {
                                    auth.signInWithCredential(credential).addOnCompleteListener { task ->
                                        busy = false
                                        if (task.isSuccessful) onSignedIn()
                                        else message = task.exception?.localizedMessage ?: "Sign-in failed."
                                    }
                                }
                                override fun onVerificationFailed(exception: com.google.firebase.FirebaseException) {
                                    busy = false
                                    message = exception.localizedMessage ?: "Phone verification failed."
                                }
                                override fun onCodeSent(id: String, token: PhoneAuthProvider.ForceResendingToken) {
                                    busy = false
                                    verificationId = id
                                    message = "Verification code sent."
                                }
                            }
                            KlyroAuthGateway(auth).requestPhoneCode(
                                activity = activity,
                                phoneNumber = phone.trim(),
                                callbacks = callbacks,
                                onInvalidNumber = { busy = false; message = it }
                            )
                        } else {
                            val id = verificationId.orEmpty()
                            KlyroAuthGateway(auth).signInWithPhoneCredential(id, code) { success, error ->
                                busy = false
                                if (success) onSignedIn() else message = error ?: "Invalid verification code."
                            }
                        }
                    },
                    enabled = !busy && (verificationId == null || code.length == 6),
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (verificationId == null) "Send code" else "Verify and sign in") }
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("Cancel") }
            }
        }
    }
}

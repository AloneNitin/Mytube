package com.alonenitin.mytube

import android.Manifest
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.app.AlertDialog
import android.app.DownloadManager
import android.os.Environment
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.SslErrorHandler
import android.widget.Toast
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ImageView
import android.widget.VideoView
import android.widget.MediaController
import android.widget.ScrollView
import android.view.View
import android.view.Gravity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdLoader
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdLoaderCallback
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdRequest
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.FragmentActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import android.util.Base64
import android.widget.EditText
import android.text.InputType
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.webkit.JavaScriptReplyProxy
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.initialization.InitializationConfig
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdRequest
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.nl.translate.TranslateLanguage
import org.json.JSONObject
import org.json.JSONArray
import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel


class MainActivity : FragmentActivity() {
    companion object {
        private const val ADMOB_APP_ID = "ca-app-pub-4030574237628522~2356671204"
        private const val NATIVE_AD_UNIT_ID = "ca-app-pub-4030574237628522/3342395813"
    }
    private lateinit var webView: WebView
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var pendingWebPermission: PermissionRequest? = null
    private lateinit var rootLayout: FrameLayout
    private var webLoadErrorOverlay: View? = null
    private var nativeAd: NativeAd? = null
    private var activeNativeAd: NativeAd? = null
    private var adLoading = false
    private var adSdkReady = false
    private var adShowing = false
    private var lastAdShownAt = 0L
    private var lastBackPressedAt = 0L
    private var androidBackCheckPending = false
    private var offlinePlayerOverlay: FrameLayout? = null
    private var offlinePlaybackWasPlayingBeforePause = false
    private var pendingUploadNotification: Triple<String, Int, Boolean>? = null
    private var uploadNotificationPermissionAsked = false
    private val uploadNotificationId = 4201
    private val uploadNotificationChannel = "klyro_upload_progress"
    private val appLockPrefs by lazy { getSharedPreferences("klyro_native_app_lock", MODE_PRIVATE) }
    private var appLockGateShowing = false
    private var appLockNeedsGate = true
    private var privateVaultScreenProtection = false

    /**
     * Restricted pilot bridge: only the trusted bundled main frame may request
     * the non-sensitive content-milestone action. No legacy JS-interface fallback.
     */
    private fun installRestrictedWebMessageBridge() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            android.util.Log.w("KlyroBridge", "WebMessageListener is unavailable; native ad milestone bridge stays disabled.")
            return
        }
        WebViewCompat.addWebMessageListener(
            webView,
            "KlyroNative",
            setOf("https://appassets.androidplatform.net")
        ) { _, message, sourceOrigin, isMainFrame, replyProxy ->
            if (!isMainFrame ||
                sourceOrigin.scheme != "https" ||
                sourceOrigin.host != "appassets.androidplatform.net" ||
                (sourceOrigin.port != -1 && sourceOrigin.port != 443)
            ) return@addWebMessageListener

            val raw = message.data ?: return@addWebMessageListener
            if (raw.length > 8192) return@addWebMessageListener
            try {
                val payload = JSONObject(raw)
                if (payload.optInt("version", -1) != 1) return@addWebMessageListener
                when (payload.optString("action")) {
                    "ads.contentMilestone" -> runOnUiThread { showNativeAdIfReady() }
                    "translation.translate" -> handleTranslationRequest(payload.optString("text"), payload.optString("target"), payload.optString("callbackId"), replyProxy)
                    "downloads.list", "downloads.save", "downloads.localLibrary", "downloads.play", "downloads.open", "downloads.remove", "downloads.pickLocal" -> handleDownloadsMessage(payload, replyProxy)
                    "upload.notification.update" -> handleUploadNotificationUpdate(payload)
                    "upload.notification.finish" -> handleUploadNotificationFinish(payload)
                    "vault.screenProtection" -> handleVaultScreenProtection(payload)
                    "privacy.openSecuritySettings" -> openAndroidSettings(android.provider.Settings.ACTION_SECURITY_SETTINGS, "Open Settings and choose Security or Privacy.")
                    "privacy.openAppsSettings" -> openAndroidSettings(android.provider.Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS, "Could not open installed-app settings.")
                    "appLock.openSettings" -> runOnUiThread { showAppLockSettings() }
                    "qr.generate", "qr.scan" -> handleQrMessage(payload, replyProxy)
                    "share.open" -> handleShareMessage(payload, replyProxy)
                    else -> android.util.Log.w("KlyroBridge", "Ignored unknown native bridge action.")
                }
            } catch (error: Exception) {
                android.util.Log.w("KlyroBridge", "Ignored malformed native bridge message.", error)
            }
        }
    }

    private fun handleShareMessage(payload: JSONObject, replyProxy: JavaScriptReplyProxy) {
        val requestId = payload.optString("requestId")
        if (!requestId.matches(Regex("[0-9]{1,12}"))) return
        val title = payload.optString("title", "Share with")
            .filter { it >= ' ' }.take(80).ifBlank { "Share with" }
        val text = payload.optString("text")
            .filter { it >= ' ' }.take(1000)
        val rawUrl = payload.optString("url").take(2048)
        val safeUrl = try {
            Uri.parse(rawUrl).takeIf { it.scheme == "https" && !it.host.isNullOrBlank() }
        } catch (_: Exception) { null }
        if (text.isBlank() && safeUrl == null) return
        runOnUiThread {
            val error = try {
                if (isFinishing || isDestroyed) throw IllegalStateException("Klyro is not active")
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    if (text.isNotBlank()) putExtra(Intent.EXTRA_TEXT, listOfNotNull(text, safeUrl?.toString()).joinToString(" "))
                    else putExtra(Intent.EXTRA_TEXT, safeUrl.toString())
                }
                startActivity(Intent.createChooser(sendIntent, title))
                null
            } catch (failure: Exception) {
                android.util.Log.w("KlyroShare", "Could not open Android share chooser.", failure)
                "Could not open Android sharing."
            }
            val response = JSONObject().put("version", 1).put("action", "share.result")
                .put("requestId", requestId).put("result", if (error == null) "opened" else JSONObject.NULL)
                .put("error", error ?: JSONObject.NULL).toString()
            try { replyProxy.postMessage(response) }
            catch (failure: Exception) { android.util.Log.w("KlyroBridge", "Could not return share response.", failure) }
        }
    }

    private fun ensureUploadNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(uploadNotificationChannel) == null) {
                manager.createNotificationChannel(NotificationChannel(uploadNotificationChannel, "Upload progress", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shows the progress of your Klyro photo, video and Story uploads."
                    setShowBadge(false)
                })
            }
        }
    }

    private fun showUploadNotification(label: String, progress: Int, finished: Boolean) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            pendingUploadNotification = Triple(label, progress.coerceIn(0, 100), finished)
            return
        }
        val notification = NotificationCompat.Builder(this, uploadNotificationChannel)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(if (finished) "Klyro upload complete" else "Uploading to Klyro")
            .setContentText(if (finished) label else "$label · ${progress.coerceIn(0, 100)}%")
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setOngoing(!finished)
            .setAutoCancel(finished)
            .setProgress(100, progress.coerceIn(0, 100), false)
            .build()
        try { NotificationManagerCompat.from(this).notify(uploadNotificationId, notification) }
        catch (error: SecurityException) { android.util.Log.w("KlyroUpload", "Notification permission is unavailable", error) }
    }

    private val uploadNotificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val pending = pendingUploadNotification
        pendingUploadNotification = null
        if (granted && pending != null) showUploadNotification(pending.first, pending.second, pending.third)
    }

    private fun handleUploadNotificationUpdate(payload: JSONObject) {
        val label = payload.optString("label", "Uploading media").take(90)
        val percent = payload.optInt("percent", -1)
        if (percent !in 0..100) return
        val safeLabel = label.replace(Regex("[\\r\\n\\t]"), " ").ifBlank { "Preparing media" }
        runOnUiThread {
            ensureUploadNotificationChannel()
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                pendingUploadNotification = Triple(safeLabel, percent, false)
                if (!uploadNotificationPermissionAsked) { uploadNotificationPermissionAsked = true; uploadNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
            } else showUploadNotification(safeLabel, percent, false)
        }
    }

    private fun handleUploadNotificationFinish(payload: JSONObject) {
        val success = payload.optBoolean("success", false)
        val message = payload.optString("message", "").replace(Regex("[\\r\\n\\t]"), " ").take(90).ifBlank { if (success) "Your post is ready" else "You can retry from Klyro" }
        runOnUiThread {
            if (success) showUploadNotification(message, 100, true)
            else { NotificationManagerCompat.from(this).cancel(uploadNotificationId); pendingUploadNotification = null }
            uploadNotificationPermissionAsked = false
        }
    }
    private fun appLockEnabled() = appLockPrefs.getBoolean("enabled", false)
    private fun appLockHasPin() = !appLockPrefs.getString("pin_hash", null).isNullOrBlank()
    private fun appLockHash(pin: String, salt: ByteArray): String {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 210000, 256)
        return try { Base64.encodeToString(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, Base64.NO_WRAP) } finally { spec.clearPassword() }
    }
    private fun saveAppLockPin(pin: String): Boolean {
        if (!pin.matches(Regex("[0-9]{6,12}"))) return false
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        appLockPrefs.edit().putString("pin_salt", Base64.encodeToString(salt, Base64.NO_WRAP)).putString("pin_hash", appLockHash(pin, salt)).putBoolean("enabled", true).apply()
        return true
    }
    private fun verifyAppLockPin(pin: String): Boolean = try {
        val salt = Base64.decode(appLockPrefs.getString("pin_salt", "") ?: "", Base64.NO_WRAP)
        val expected = appLockPrefs.getString("pin_hash", "") ?: ""
        java.security.MessageDigest.isEqual(appLockHash(pin, salt).toByteArray(), expected.toByteArray())
    } catch (_: Exception) { false }
    private fun showAppLockSettings() {
        val input = EditText(this).apply { hint = "New 6–12 digit PIN"; inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD }
        AlertDialog.Builder(this).setTitle("Klyro app lock").setMessage(if (appLockEnabled()) "App lock is ON. Set a new PIN or turn it off." else "Set a PIN to protect Klyro whenever you leave and reopen it.").setView(input)
            .setPositiveButton("Save PIN") { _, _ -> if (saveAppLockPin(input.text.toString())) Toast.makeText(this, "PIN saved. Klyro app lock is ON.", Toast.LENGTH_LONG).show() else Toast.makeText(this, "Use 6–12 digits.", Toast.LENGTH_LONG).show() }
            .setNeutralButton(if (appLockEnabled()) "Turn off" else "Enable") { _, _ -> if (appLockHasPin()) { appLockPrefs.edit().putBoolean("enabled", !appLockEnabled()).apply(); Toast.makeText(this, if (appLockEnabled()) "App lock enabled." else "App lock disabled.", Toast.LENGTH_SHORT).show() } else Toast.makeText(this, "Set a PIN first.", Toast.LENGTH_SHORT).show() }.setNegativeButton("Close", null).show()
    }
    private fun showAppLockGate() {
        if (appLockGateShowing || !appLockEnabled() || !appLockHasPin() || isFinishing || isDestroyed) return
        appLockGateShowing = true
        val input = EditText(this).apply { hint = "Enter app PIN"; inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD }
        val dialog = AlertDialog.Builder(this).setTitle("Unlock Klyro").setMessage("Enter your PIN to continue.").setView(input).setCancelable(false).setPositiveButton("Unlock", null).setNeutralButton("Biometric", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { if (verifyAppLockPin(input.text.toString())) { appLockNeedsGate = false; dialog.dismiss() } else { input.text.clear(); input.error = "Incorrect PIN" } }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
                if (BiometricManager.from(this).canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) { Toast.makeText(this, "Biometrics unavailable. Use your PIN.", Toast.LENGTH_LONG).show(); return@setOnClickListener }
                val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { appLockNeedsGate = false; dialog.dismiss() }
                })
                prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Klyro").setSubtitle("Verify your identity").setNegativeButtonText("Use PIN").build())
            }
        }
        dialog.setOnDismissListener { appLockGateShowing = false }
        dialog.show()
    }
    private fun openAndroidSettings(action: String, fallbackMessage: String) {
        runOnUiThread {
            try { startActivity(Intent(action)) }
            catch (_: Exception) { Toast.makeText(this@MainActivity, fallbackMessage, Toast.LENGTH_LONG).show() }
        }
    }

    private fun handleVaultScreenProtection(payload: JSONObject) {
        // Accept only a JSON boolean; do not coerce strings or numbers into a security setting.
        val rawEnabled = payload.opt("enabled")
        if (rawEnabled !is Boolean) return
        val enabled = rawEnabled
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            privateVaultScreenProtection = enabled
            if (enabled) {
                window.setFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE, android.view.WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }
    private fun handleQrMessage(payload: JSONObject, replyProxy: JavaScriptReplyProxy) {
        val requestId = payload.optString("requestId")
        if (!requestId.matches(Regex("[0-9]{1,12}"))) return
        fun respond(result: Any? = JSONObject.NULL, error: String? = null) {
            val response = JSONObject().put("version", 1).put("action", "qr.result")
                .put("requestId", requestId).put("result", result ?: JSONObject.NULL)
                .put("error", error ?: JSONObject.NULL).toString()
            runOnUiThread {
                if (!isFinishing && !isDestroyed) try { replyProxy.postMessage(response) }
                catch (failure: Exception) { android.util.Log.w("KlyroBridge", "Could not return QR response.", failure) }
            }
        }
        when (payload.optString("action")) {
            "qr.generate" -> {
                val value = payload.optString("payload")
                if (value.isBlank() || value.length > 512) { respond(error = "QR content is empty or too long."); return }
                try {
                    val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 2)
                    val matrix = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 640, 640, hints)
                    val bitmap = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
                    for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
                        bitmap.setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
                    }
                    val output = ByteArrayOutputStream()
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                    bitmap.recycle()
                    respond("data:image/png;base64," + Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP))
                } catch (error: Exception) {
                    android.util.Log.e("KlyroQr", "QR generation failed", error)
                    respond(error = "Could not generate this QR code.")
                }
            }
            "qr.scan" -> runOnUiThread {
                try {
                    val options = GmsBarcodeScannerOptions.Builder()
                        .setBarcodeFormats(Barcode.FORMAT_QR_CODE).enableAutoZoom().build()
                    GmsBarcodeScanning.getClient(this, options).startScan()
                        .addOnSuccessListener { barcode ->
                            val raw = barcode.rawValue.orEmpty()
                            if (raw.isNotBlank()) respond(raw) else respond(error = "No QR content found.")
                        }
                        .addOnCanceledListener { respond(error = "QR scan cancelled.") }
                        .addOnFailureListener { error ->
                            android.util.Log.w("KlyroQr", "QR scan failed", error)
                            respond(error = "Could not scan this QR code. Please try again.")
                        }
                } catch (error: Exception) {
                    android.util.Log.e("KlyroQr", "Could not start QR scanner", error)
                    respond(error = "QR scanner is unavailable on this device.")
                }
            }
            else -> respond(error = "Unsupported QR action.")
        }
    }

    private inner class DownloadsBridge {
        private val prefs get() = getSharedPreferences("klyro_downloads", MODE_PRIVATE)
        fun openLocalVideoPicker() {
            runOnUiThread {
                try {
                    localVideoPicker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "video/*"
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                    })
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "Could not open videos on this device.", Toast.LENGTH_SHORT).show()
                }
            }
        }
        fun openLocalVideoLibrary() {
            runOnUiThread { showLocalVideoLibrary() }
        }
        fun isTrackedDownload(rawId: String): Boolean {
            val id = rawId.toLongOrNull() ?: return false
            return id > 0L && prefs.contains("download_$id")
        }
        fun saveMedia(rawUrl: String, rawName: String, onResult: (Boolean) -> Unit) {
            runOnUiThread {
                var queued = false
                try {
                    if (!CloudinaryDownloadUrlPolicy.isAllowed(rawUrl)) {
                        Toast.makeText(this@MainActivity, "This media source cannot be downloaded safely.", Toast.LENGTH_LONG).show()
                    } else {
                        val uri = Uri.parse(rawUrl)
                        val mediaPath = uri.path.orEmpty()
                        val cleanName = rawName.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().take(70).ifBlank { "Klyro_media" }
                        val extension = mediaPath.substringAfterLast('.', "").takeIf { it.matches(Regex("[A-Za-z0-9]{2,5}")) }
                        val fileName = if (extension != null && !cleanName.endsWith("." + extension, true)) cleanName + "." + extension else cleanName
                        val request = DownloadManager.Request(uri).setTitle(fileName).setDescription("Saving media from Klyro").setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED).setAllowedOverMetered(true).setAllowedOverRoaming(false).setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Klyro/" + fileName)
                        val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                        val downloadId = manager.enqueue(request)
                        prefs.edit().putString("download_$downloadId", fileName).apply()
                        queued = true
                        Toast.makeText(this@MainActivity, "Download started. Check notifications.", Toast.LENGTH_LONG).show()
                    }
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, "Could not start download.", Toast.LENGTH_SHORT).show()
                    android.util.Log.e("KlyroDownloads", "Download request failed", e)
                }
                onResult(queued)
            }
        }
        fun listDownloads(): String {
            val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
            val result = JSONArray()
            prefs.all.filterKeys { it.startsWith("download_") }.forEach { (key, value) ->
                val id = key.removePrefix("download_").toLongOrNull() ?: return@forEach
                val cursor = try {
                    manager.query(DownloadManager.Query().setFilterById(id))
                } catch (failure: Exception) {
                    android.util.Log.w("KlyroDownloads", "Could not inspect download $id; keeping its saved record.", failure)
                    return@forEach
                } ?: return@forEach
                cursor.use {
                    if (!it.moveToFirst()) {
                        prefs.edit().remove(key).apply()
                        return@use
                    }
                    val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    val bytes = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                    val total = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                    val local = it.getString(it.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI))
                    val reason = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                    val label = when (status) {
                        DownloadManager.STATUS_PENDING -> "Waiting"
                        DownloadManager.STATUS_RUNNING -> "Downloading"
                        DownloadManager.STATUS_PAUSED -> "Paused"
                        DownloadManager.STATUS_SUCCESSFUL -> "Downloaded"
                        DownloadManager.STATUS_FAILED -> "Failed"
                        else -> "Unknown"
                    }
                    result.put(JSONObject().put("id", id).put("title", value?.toString() ?: "Klyro media")
                        .put("status", status).put("statusLabel", label).put("bytes", bytes)
                        .put("totalBytes", total).put("localUri", local ?: "").put("reason", reason))
                }
            }
            return result.toString()
        }
        fun playDownload(rawId: String, onResult: (Boolean) -> Unit) {
            runOnUiThread {
                try {
                    val id = rawId.toLongOrNull()
                    if (id == null || !prefs.contains("download_$id")) { onResult(false); return@runOnUiThread }
                    val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                    val cursor = manager.query(DownloadManager.Query().setFilterById(id))
                    var ready = false
                    cursor?.use { if (it.moveToFirst()) ready = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) == DownloadManager.STATUS_SUCCESSFUL }
                    if (!ready) {
                        Toast.makeText(this@MainActivity, "This download is not ready yet.", Toast.LENGTH_SHORT).show()
                        onResult(false)
                        return@runOnUiThread
                    }
                    val uri = manager.getUriForDownloadedFile(id)
                    if (uri == null) {
                        Toast.makeText(this@MainActivity, "Downloaded file is unavailable.", Toast.LENGTH_SHORT).show()
                        onResult(false)
                        return@runOnUiThread
                    }
                    showOfflinePlayer(uri)
                    onResult(true)
                } catch (failure: Exception) {
                    android.util.Log.w("KlyroDownloads", "Could not play downloaded media.", failure)
                    Toast.makeText(this@MainActivity, "Could not play this downloaded file.", Toast.LENGTH_SHORT).show()
                    onResult(false)
                }
            }
        }
        fun openDownload(rawId: String, onResult: (Boolean) -> Unit) {
            runOnUiThread {
                try {
                    val id = rawId.toLongOrNull()
                    if (id == null || !prefs.contains("download_$id")) { onResult(false); return@runOnUiThread }
                    val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                    val cursor = manager.query(DownloadManager.Query().setFilterById(id))
                    var ready = false
                    cursor?.use { if (it.moveToFirst()) ready = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) == DownloadManager.STATUS_SUCCESSFUL }
                    if (!ready) {
                        Toast.makeText(this@MainActivity, "This download is not ready yet.", Toast.LENGTH_SHORT).show()
                        onResult(false)
                        return@runOnUiThread
                    }
                    val uri = manager.getUriForDownloadedFile(id) ?: throw IllegalStateException("No downloaded file")
                    val mime = contentResolver.getType(uri) ?: "*/*"
                    startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    onResult(true)
                } catch (failure: Exception) {
                    android.util.Log.w("KlyroDownloads", "Could not open downloaded media.", failure)
                    Toast.makeText(this@MainActivity, "No app can open this media.", Toast.LENGTH_SHORT).show()
                    onResult(false)
                }
            }
        }
        fun removeDownload(rawId: String, onResult: (Boolean) -> Unit) {
            runOnUiThread {
                val id = rawId.toLongOrNull()
                val key = "download_$id"
                if (id == null || !prefs.contains(key)) { onResult(false); return@runOnUiThread }
                try {
                    val manager = getSystemService(DOWNLOAD_SERVICE) as DownloadManager
                    val existing = manager.query(DownloadManager.Query().setFilterById(id))
                        ?: run {
                            // A null cursor is not proof that the download is gone.
                            onResult(false)
                            return@runOnUiThread
                        }
                    val exists = existing.use { it.moveToFirst() }
                    if (!exists) {
                        // Android confirms this record is already gone; clear only our stale local index.
                        prefs.edit().remove(key).apply()
                        webView.evaluateJavascript("window.refreshKlyroDownloads && window.refreshKlyroDownloads()", null)
                        onResult(false)
                        return@runOnUiThread
                    }
                    val removed = manager.remove(id) > 0
                    if (removed) {
                        prefs.edit().remove(key).apply()
                        webView.evaluateJavascript("window.refreshKlyroDownloads && window.refreshKlyroDownloads()", null)
                    }
                    onResult(removed)
                } catch (failure: Exception) {
                    android.util.Log.w("KlyroDownloads", "Could not remove download.", failure)
                    onResult(false)
                }
            }
        }
    }
    private fun handleDownloadsMessage(payload: JSONObject, replyProxy: JavaScriptReplyProxy) {
        val requestId = payload.optString("requestId")
        if (!requestId.matches(Regex("[0-9]{1,12}"))) return
        val action = payload.optString("action")
        val downloads = DownloadsBridge()
        fun respond(result: Any? = JSONObject.NULL, error: String? = null) {
            val response = JSONObject().put("version", 1).put("action", "downloads.result")
                .put("requestId", requestId).put("result", result ?: JSONObject.NULL)
                .put("error", error ?: JSONObject.NULL).toString()
            runOnUiThread {
                if (!isFinishing && !isDestroyed) try { replyProxy.postMessage(response) }
                catch (failure: Exception) { android.util.Log.w("KlyroBridge", "Could not return downloads response.", failure) }
            }
        }
        when (action) {
            "downloads.list" -> respond(downloads.listDownloads())
            "downloads.save" -> {
                val url = payload.optString("url")
                if (!CloudinaryDownloadUrlPolicy.isAllowed(url)) {
                    respond(error = "This media source cannot be downloaded safely.")
                } else {
                    downloads.saveMedia(url, payload.optString("name")) { queued ->
                        if (queued) {
                            // true means DownloadManager accepted the request, not that transfer completed.
                            respond(true)
                        } else {
                            respond(error = "Could not queue this download.")
                        }
                    }
                }
            }
            "downloads.localLibrary" -> {
                if (isFinishing || isDestroyed) respond(error = "Klyro is closing.")
                else { downloads.openLocalVideoLibrary(); respond(true) }
            }
            "downloads.pickLocal" -> {
                if (isFinishing || isDestroyed) respond(error = "Klyro is closing.")
                else { downloads.openLocalVideoPicker(); respond(true) }
            }
            "downloads.play", "downloads.open", "downloads.remove" -> {
                val id = payload.optString("id")
                if (!downloads.isTrackedDownload(id)) {
                    respond(error = "This download is not in your Klyro download list.")
                } else {
                    val onResult: (Boolean) -> Unit = { succeeded ->
                        if (succeeded) respond(true)
                        else respond(error = "This download could not be opened, played or removed.")
                    }
                    when (action) {
                        "downloads.play" -> downloads.playDownload(id, onResult)
                        "downloads.open" -> downloads.openDownload(id, onResult)
                        "downloads.remove" -> downloads.removeDownload(id, onResult)
                    }
                }
            }
            else -> respond(error = "Unsupported downloads action.")
        }
    }
    private fun handleTranslationRequest(text: String, targetTag: String, callbackId: String, replyProxy: JavaScriptReplyProxy) {
        if (text.isBlank() || text.length > 5000 || !callbackId.matches(Regex("[0-9]{1,12}")) || targetTag.length > 20) {
            deliverTranslation(replyProxy, callbackId, null, "Text is empty or too long.")
            return
        }
        val target = TranslateLanguage.fromLanguageTag(targetTag)
        if (target == null) { deliverTranslation(replyProxy, callbackId, null, "This target language is not supported on this device."); return }
        val identifier = LanguageIdentification.getClient()
        identifier.identifyLanguage(text).addOnSuccessListener { detected ->
            identifier.close()
            val source = TranslateLanguage.fromLanguageTag(detected)
            if (source == null) { deliverTranslation(replyProxy, callbackId, null, "Could not identify the caption language."); return@addOnSuccessListener }
            if (source == target) { deliverTranslation(replyProxy, callbackId, text, null); return@addOnSuccessListener }
            val translator = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build())
            translator.downloadModelIfNeeded().addOnSuccessListener {
                translator.translate(text).addOnSuccessListener { translated ->
                    translator.close()
                    deliverTranslation(replyProxy, callbackId, translated, null)
                }.addOnFailureListener { error ->
                    translator.close()
                    deliverTranslation(replyProxy, callbackId, null, error.localizedMessage ?: "Translation failed.")
                }
            }.addOnFailureListener { error ->
                translator.close()
                deliverTranslation(replyProxy, callbackId, null, error.localizedMessage ?: "Could not download the language model.")
            }
        }.addOnFailureListener { error ->
            identifier.close()
            deliverTranslation(replyProxy, callbackId, null, error.localizedMessage ?: "Language detection failed.")
        }
    }

    private fun deliverTranslation(replyProxy: JavaScriptReplyProxy, callbackId: String, translated: String?, error: String?) {
        if (!callbackId.matches(Regex("[0-9]{1,12}"))) return
        val response = JSONObject().put("version", 1).put("action", "translation.result").put("callbackId", callbackId).put("translated", translated).put("error", error).toString()
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                try { replyProxy.postMessage(response) }
                catch (failure: Exception) { android.util.Log.w("KlyroBridge", "Could not return translation response.", failure) }
            }
        }
    }

    private fun showOfflinePlayer(uri: Uri) {
        // Stop and detach any previous player before replacing its overlay.
        closeOfflinePlayer()
        val overlay = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val player = VideoView(this).apply { setVideoURI(uri) }
        val mediaController = MediaController(this)
        mediaController.setAnchorView(player)
        player.setMediaController(mediaController)
        val close = TextView(this).apply {
            text = "✕"
            textSize = 22f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(18, 12, 18, 12)
            setOnClickListener { closeOfflinePlayer() }
            background = GradientDrawable().apply {
                setColor(0x66000000)
                cornerRadius = 40f
            }
        }
        overlay.addView(player, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        overlay.addView(close, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
        player.setOnErrorListener { _, _, _ ->
            Toast.makeText(this, "This file format could not be played.", Toast.LENGTH_LONG).show()
            closeOfflinePlayer()
            true
        }
        offlinePlayerOverlay = overlay
        rootLayout.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        player.setOnPreparedListener { media ->
            if (isFinishing || isDestroyed || offlinePlayerOverlay !== overlay) {
                player.stopPlayback()
                return@setOnPreparedListener
            }
            media.isLooping = false
            player.start()
        }
    }

    private fun closeOfflinePlayer() {
        val overlay = offlinePlayerOverlay ?: return
        // Clear the reference first so delayed callbacks cannot treat this player as active.
        offlinePlayerOverlay = null
        try {
            (overlay.getChildAt(0) as? VideoView)?.stopPlayback()
        } catch (failure: Exception) {
            android.util.Log.w("KlyroDownloads", "Could not stop offline playback cleanly.", failure)
        } finally {
            try {
                if (::rootLayout.isInitialized) rootLayout.removeView(overlay)
            } catch (failure: Exception) {
                android.util.Log.w("KlyroDownloads", "Could not detach offline player overlay.", failure)
            }
        }
    }

    /**
     * Initialize native Firebase services for the same project as the web app.
     * This startup check is read-only; it does not create or modify user data.
     */
    private fun initializeFirebaseServices() {
        try {
            val app = FirebaseApp.getInstance()
            val options = app.options
            if (!KlyroFirebaseProject.matches(options.projectId, options.applicationId)) {
                android.util.Log.e("KlyroFirebase", "Firebase config does not match the expected Klyro Android app; native Firebase access is disabled.")
                return
            }
            FirebaseAuth.getInstance(app)
            FirebaseFirestore.getInstance(app)
            android.util.Log.i("KlyroFirebase", "Native Firebase Auth and Firestore initialized for Klyro.")
        } catch (error: Exception) {
            android.util.Log.e("KlyroFirebase", "Native Firebase initialization failed; the web client will continue independently.", error)
        }
    }

    private fun initializeAds() {
        Thread {
            try {
                MobileAds.initialize(
                    this,
                    InitializationConfig.Builder(ADMOB_APP_ID).build()
                ) {
                    runOnUiThread {
                        adSdkReady = true
                        loadNativeAd()
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("MyTubeAds", "Ad SDK initialization failed", e)
            }
        }.start()
    }

    private fun loadNativeAd() {
        if (!adSdkReady || isFinishing || isDestroyed || adLoading || nativeAd != null) return
        adLoading = true
        val request = NativeAdRequest.Builder(
            NATIVE_AD_UNIT_ID,
            listOf(NativeAd.NativeAdType.NATIVE)
        ).build()
        NativeAdLoader.load(request, object : NativeAdLoaderCallback {
            override fun onNativeAdLoaded(ad: NativeAd) {
                runOnUiThread {
                    adLoading = false
                    if (isFinishing || isDestroyed) { ad.destroy(); return@runOnUiThread }
                    nativeAd?.destroy()
                    nativeAd = ad
                    android.util.Log.d("MyTubeAds", "Native ad loaded")
                }
            }
            override fun onAdFailedToLoad(error: LoadAdError) {
                adLoading = false
                android.util.Log.w("MyTubeAds", "Native ad load failed: ${error.message}")
            }
        })
    }

    private fun showNativeAdIfReady() {
        val now = System.currentTimeMillis()
        if (adShowing || now - lastAdShownAt < 120_000L) return
        val ad = nativeAd ?: return
        nativeAd = null
        adShowing = true
        lastAdShownAt = now
        val card = NativeAdView(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 14, 18, 14)
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = 18f
                setStroke(1, Color.LTGRAY)
            }
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val label = TextView(this).apply {
            text = "Ad"
            textSize = 11f
            setTextColor(Color.DKGRAY)
            setPadding(6, 3, 6, 3)
            background = GradientDrawable().apply {
                setColor(0xFFEDEDED.toInt())
                cornerRadius = 5f
            }
        }
        activeNativeAd = ad
        val close = TextView(this).apply {
            text = "✕"
            textSize = 20f
            setTextColor(Color.DKGRAY)
            gravity = Gravity.CENTER
            setPadding(16, 4, 4, 4)
            setOnClickListener {
                rootLayout.removeView(card)
                adShowing = false
                activeNativeAd = null
                ad.destroy()
                if (nativeAd == null) loadNativeAd()
            }
        }
        top.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(close)
        val icon = ImageView(this).apply {
            setImageDrawable(ad.icon?.drawable)
            visibility = if (ad.icon == null) View.GONE else View.VISIBLE
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        val advertiser = TextView(this).apply {
            text = ad.advertiser ?: ""
            textSize = 12f
            setTextColor(Color.GRAY)
            visibility = if (ad.advertiser.isNullOrBlank()) View.GONE else View.VISIBLE
        }
        val headline = TextView(this).apply {
            text = ad.headline ?: ""
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.BLACK)
            setPadding(0, 10, 0, 4)
        }
        val body = TextView(this).apply {
            text = ad.body ?: ad.advertiser ?: ""
            textSize = 13f
            setTextColor(Color.DKGRAY)
            setPadding(0, 0, 0, 10)
            visibility = if (text.isNullOrBlank()) View.GONE else View.VISIBLE
        }
        val cta = TextView(this).apply {
            text = ad.callToAction ?: "Learn more"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(18, 12, 18, 12)
            background = GradientDrawable().apply {
                setColor(0xFF1877F2.toInt())
                cornerRadius = 10f
            }
        }
        column.addView(top)
        column.addView(icon, LinearLayout.LayoutParams(52, 52))
        column.addView(headline)
        column.addView(advertiser)
        column.addView(body)
        column.addView(cta)
        card.addView(column)
        card.headlineView = headline
        card.advertiserView = advertiser
        card.iconView = icon
        card.bodyView = body
        card.callToActionView = cta
        card.registerNativeAd(ad, null)
        rootLayout.addView(card, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM
        ).apply { setMargins(12, 0, 12, 18) })
        android.util.Log.d("MyTubeAds", "Native ad displayed")
        // Preload the next ad while this one is visible; the next milestone can display it.
        loadNativeAd()
    }

    private val filePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        val uris = if (result.resultCode != Activity.RESULT_OK) {
            null
        } else {
            data?.clipData?.let { clip ->
                Array(clip.itemCount) { index -> clip.getItemAt(index).uri }
            } ?: data?.data?.let { arrayOf(it) }
        }
        // Clear the reference before invoking Chromium's callback so it can
        // never be delivered twice if callback handling triggers re-entrant work.
        val callback = fileCallback
        fileCallback = null
        callback?.onReceiveValue(uris)
    }

    private val localVideoPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val data = result.data
            val selected = mutableListOf<Uri>()
            data?.clipData?.let { clip ->
                for (index in 0 until clip.itemCount) selected.add(clip.getItemAt(index).uri)
            } ?: data?.data?.let { selected.add(it) }
            selected.forEach { uri ->
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            }
            saveLocalVideoUris(selected)
            showLocalVideoLibrary()
        }
    }

    private val mediaPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val request = pendingWebPermission ?: return@registerForActivityResult
        val allowed = grants.values.all { it }
        if (allowed) request.grant(request.resources) else request.deny()
        pendingWebPermission = null
    }

    /**
     * Replace an otherwise blank WebView after a main-frame load failure with
     * a clear retry surface. Keep the technical error in Logcat for diagnosis.
     */
    private fun showWebLoadError(errorCode: Int, description: String?) {
        if (isFinishing || isDestroyed || !::rootLayout.isInitialized) return
        runOnUiThread {
            if (isFinishing || isDestroyed || webLoadErrorOverlay != null) return@runOnUiThread
            val panel = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(28, 28, 28, 28)
                setBackgroundColor(Color.WHITE)
            }
            val title = TextView(this).apply {
                text = "Klyro couldn't load"
                textSize = 22f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.BLACK)
                gravity = Gravity.CENTER
            }
            val detail = TextView(this).apply {
                text = "Check your internet connection, then try again. (Error $errorCode)"
                textSize = 14f
                setTextColor(Color.DKGRAY)
                gravity = Gravity.CENTER
                setPadding(0, 12, 0, 20)
            }
            val retry = TextView(this).apply {
                text = "Retry"
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(28, 14, 28, 14)
                background = GradientDrawable().apply {
                    setColor(0xFFFF3D00.toInt())
                    cornerRadius = 28f
                }
                setOnClickListener {
                    webLoadErrorOverlay?.let(rootLayout::removeView)
                    webLoadErrorOverlay = null
                    webView.loadUrl("https://appassets.androidplatform.net/assets/index.html")
                }
            }
            panel.addView(title)
            panel.addView(detail)
            panel.addView(retry, LinearLayout.LayoutParams(-2, -2))
            webLoadErrorOverlay = panel
            rootLayout.addView(panel, FrameLayout.LayoutParams(-1, -1))
            android.util.Log.e("KlyroWebView", "Main-frame load failed ($errorCode): ${description.orEmpty()}")
        }
    }

    private fun clearWebLoadError() {
        val overlay = webLoadErrorOverlay ?: return
        webLoadErrorOverlay = null
        if (::rootLayout.isInitialized) rootLayout.removeView(overlay)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(255, 61, 0)
        window.navigationBarColor = android.graphics.Color.BLACK

        rootLayout = FrameLayout(this)
        webView = WebView(this)
        rootLayout.addView(webView, FrameLayout.LayoutParams(-1, -1))
        setContentView(rootLayout)
        handleIncomingVideoIntent(intent)
        installRestrictedWebMessageBridge()
        ensureUploadNotificationChannel()
        initializeFirebaseServices()
        initializeAds()

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = true
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            cacheMode = WebSettings.LOAD_DEFAULT
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            // Enable Chromium Safe Browsing on Android versions that support it.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                safeBrowsingEnabled = true
            }
            userAgentString = "$userAgentString KlyroAndroid/1.0"
        }

        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                clearWebLoadError()
            }

            override fun onPageCommitVisible(view: WebView, url: String) {
                clearWebLoadError()
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: android.webkit.WebResourceError
            ) {
                super.onReceivedError(view, request, error)
                if (request.isForMainFrame) showWebLoadError(error.errorCode, error.description?.toString())
            }

            override fun onReceivedHttpError(
                view: WebView,
                request: WebResourceRequest,
                response: android.webkit.WebResourceResponse
            ) {
                super.onReceivedHttpError(view, request, response)
                if (request.isForMainFrame && response.statusCode >= 400) {
                    showWebLoadError(response.statusCode, response.reasonPhrase)
                }
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                assetLoader.shouldInterceptRequest(request.url)

            override fun onReceivedSslError(
                view: WebView,
                handler: SslErrorHandler,
                error: android.net.http.SslError
            ) {
                // Never allow a certificate error to be bypassed in the embedded app.
                handler.cancel()
            }

            override fun onRenderProcessGone(
                view: WebView,
                detail: android.webkit.RenderProcessGoneDetail
            ): Boolean {
                // A crashed Chromium renderer cannot safely be reused. Close this activity
                // cleanly so Android does not terminate the entire app process.
                Toast.makeText(
                    this@MainActivity,
                    if (detail.didCrash()) "Klyro's page stopped unexpectedly. Reopen the app to continue."
                    else "Klyro restarted to recover device memory. Reopen the app to continue.",
                    Toast.LENGTH_LONG
                ).show()
                finish()
                return true
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val isTrustedAppAsset = uri.scheme == "https" &&
                    uri.host == "appassets.androidplatform.net" &&
                    (uri.port == -1 || uri.port == 443) &&
                    uri.path?.startsWith("/assets/") == true
                if (isTrustedAppAsset) return false

                if (uri.scheme == "https") {
                    return try {
                        startActivity(Intent(Intent.ACTION_VIEW, uri))
                        true
                    } catch (_: Exception) {
                        true
                    }
                }

                // Block cleartext, file, intent, and unknown navigation schemes.
                return true
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(message: android.webkit.ConsoleMessage): Boolean {
                if (message.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR) {
                    android.util.Log.e(
                        "KlyroWebConsole",
                        "${message.message()} at ${message.sourceId()}:${message.lineNumber()}"
                    )
                }
                return true
            }

            override fun onShowFileChooser(
                webView: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: FileChooserParams
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("video/*", "image/*", "audio/*"))
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
                }
                return try {
                    filePicker.launch(intent)
                    true
                } catch (_: Exception) {
                    // Complete the WebView callback even if Android cannot open the picker.
                    if (fileCallback === callback) {
                        fileCallback = null
                        callback.onReceiveValue(null)
                    }
                    false
                }
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                val origin = request.origin
                val trustedOrigin = origin.scheme == "https" &&
                    origin.host == "appassets.androidplatform.net" &&
                    (origin.port == -1 || origin.port == 443)
                val supportedResources = setOf(
                    PermissionRequest.RESOURCE_VIDEO_CAPTURE,
                    PermissionRequest.RESOURCE_AUDIO_CAPTURE
                )
                if (!trustedOrigin || request.resources.isEmpty() ||
                    !request.resources.all { it in supportedResources }
                ) {
                    request.deny()
                    return
                }
                runOnUiThread {
                    val needed = mutableListOf<String>()
                    if (request.resources.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE) &&
                        ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                    ) needed.add(Manifest.permission.CAMERA)
                    if (request.resources.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE) &&
                        ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
                    ) needed.add(Manifest.permission.RECORD_AUDIO)
                    if (needed.isEmpty()) request.grant(request.resources)
                    else {
                        // A WebView can issue overlapping permission requests. Resolve the
                        // older one before replacing it so no Chromium callback is stranded.
                        pendingWebPermission?.deny()
                        pendingWebPermission = request
                        try {
                            mediaPermissionLauncher.launch(needed.toTypedArray())
                        } catch (_: Exception) {
                            if (pendingWebPermission == request) pendingWebPermission = null
                            request.deny()
                        }
                    }
                }
            }

            override fun onPermissionRequestCanceled(request: PermissionRequest) {
                if (pendingWebPermission == request) pendingWebPermission = null
            }
        }

        webView.setDownloadListener(DownloadListener { url, _, contentDisposition, mimeType, _ ->
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                startActivity(intent)
            } catch (_: Exception) {
                Toast.makeText(this, "Unable to open download", Toast.LENGTH_SHORT).show()
            }
        })

        val restoredWebState = if (savedInstanceState == null) {
            null
        } else {
            try {
                webView.restoreState(savedInstanceState)
            } catch (failure: Exception) {
                android.util.Log.w("KlyroWebView", "Could not restore the previous WebView state.", failure)
                null
            }
        }
        // restoreState can return null when Android has no usable navigation
        // snapshot. Always load the bundled app rather than leaving a blank screen.
        if (restoredWebState == null) {
            webView.loadUrl("https://appassets.androidplatform.net/assets/index.html")
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (offlinePlayerOverlay != null) {
                    closeOfflinePlayer()
                    return
                }
                if (androidBackCheckPending) return
                androidBackCheckPending = true
                webView.evaluateJavascript("(function(){return !!(window.klyroHandleAndroidBack && window.klyroHandleAndroidBack());})()") { value ->
                    androidBackCheckPending = false
                    if (value == "true") {
                        lastBackPressedAt = 0L
                        return@evaluateJavascript
                    }
                    if (webView.canGoBack()) {
                        webView.goBack()
                        lastBackPressedAt = 0L
                        return@evaluateJavascript
                    }
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (now - lastBackPressedAt < 2000L) {
                        finish()
                    } else {
                        lastBackPressedAt = now
                        Toast.makeText(this@MainActivity, "Press back again to exit Klyro", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        })
    }

    private fun localVideoUris(): MutableList<Uri> {
        val stored = getSharedPreferences("klyro_local_videos", MODE_PRIVATE).getString("uris", "[]") ?: "[]"
        val result = mutableListOf<Uri>()
        try {
            val array = JSONArray(stored)
            for (i in 0 until array.length()) result.add(Uri.parse(array.getString(i)))
        } catch (_: Exception) {}
        return result
    }

    private fun saveLocalVideoUris(newUris: List<Uri>) {
        val all = (localVideoUris() + newUris).distinctBy { it.toString() }.take(500)
        val array = JSONArray()
        all.forEach { array.put(it.toString()) }
        getSharedPreferences("klyro_local_videos", MODE_PRIVATE).edit().putString("uris", array.toString()).apply()
    }

    private fun localVideoTitle(uri: Uri): String {
        return try {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) ?: "Local video" else "Local video"
            } ?: "Local video"
        } catch (_: Exception) { "Local video" }
    }

    private fun showLocalVideoLibrary() {
        val videos = localVideoUris()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 12, 20, 12)
        }
        if (videos.isEmpty()) {
            content.addView(TextView(this).apply {
                text = "Your library is empty. Add videos from your phone to build your local library."
                textSize = 14f
                setTextColor(Color.DKGRAY)
                setPadding(8, 18, 8, 18)
            })
        } else {
            videos.sortedBy { localVideoTitle(it).lowercase() }.forEach { uri ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(6, 10, 6, 10)
                }
                val title = TextView(this).apply {
                    text = localVideoTitle(uri)
                    textSize = 14f
                    setTextColor(Color.BLACK)
                    maxLines = 2
                    setPadding(4, 8, 8, 8)
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    setOnClickListener { showOfflinePlayer(uri) }
                }
                val play = TextView(this).apply {
                    text = "PLAY"
                    textSize = 12f
                    setTextColor(0xFF1877F2.toInt())
                    setPadding(12, 12, 12, 12)
                    setOnClickListener { showOfflinePlayer(uri) }
                }
                val remove = TextView(this).apply {
                    text = "✕"
                    textSize = 18f
                    setTextColor(Color.GRAY)
                    setPadding(12, 12, 8, 12)
                    setOnClickListener {
                        val remaining = localVideoUris().filterNot { it == uri }
                        val array = JSONArray()
                        remaining.forEach { array.put(it.toString()) }
                        getSharedPreferences("klyro_local_videos", MODE_PRIVATE).edit().putString("uris", array.toString()).apply()
                        try { contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
                        showLocalVideoLibrary()
                    }
                }
                row.addView(title)
                row.addView(play)
                row.addView(remove)
                content.addView(row)
                content.addView(View(this).apply { setBackgroundColor(0xFFEAEAEA.toInt()) }, LinearLayout.LayoutParams(-1, 1))
            }
        }
        val scroll = ScrollView(this).apply { addView(content) }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Local videos")
            .setView(scroll)
            .setPositiveButton("Add videos", null)
            .setNegativeButton("Close", null)
            .create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { dialog.dismiss(); (webView.getTag() as? Unit); launchLocalVideoPicker() } }
        dialog.show()
    }

    private fun launchLocalVideoPicker() {
        try {
            localVideoPicker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "video/*"
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            })
        } catch (_: Exception) {
            Toast.makeText(this, "Could not open videos on this device.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleIncomingVideoIntent(incoming: Intent?) {
        if (incoming?.action != Intent.ACTION_VIEW) return
        val uri = incoming.data ?: return
        if (incoming.type?.startsWith("video/") != true && contentResolver.getType(uri)?.startsWith("video/") != true) return
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
            // Many file managers grant temporary read access only; that is enough for this playback session.
        }
        showOfflinePlayer(uri)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingVideoIntent(intent)
    }

    override fun onPause() {
        // Keep screenshot protection while the private vault session is active,
        // including the Android app-switcher snapshot. The vault stays locked on background.
        if (!privateVaultScreenProtection) window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        if (appLockEnabled()) appLockNeedsGate = true
        // Stop visible media promptly when the user leaves Klyro; do not keep
        // WebView animations/video decoding running behind other apps.
        if (::webView.isInitialized) {
            webView.evaluateJavascript("window.klyroHandleAppBackground && window.klyroHandleAppBackground()", null)
            webView.onPause()
        }
        val offlinePlayer = offlinePlayerOverlay?.getChildAt(0) as? VideoView
        offlinePlaybackWasPlayingBeforePause = try {
            offlinePlayer?.isPlaying == true
        } catch (failure: Exception) {
            android.util.Log.w("KlyroDownloads", "Could not inspect offline playback state.", failure)
            false
        }
        try { offlinePlayer?.pause() }
        catch (failure: Exception) {
            android.util.Log.w("KlyroDownloads", "Could not pause offline playback.", failure)
        }
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (appLockNeedsGate && appLockEnabled()) showAppLockGate()
        // Resume only if playback was active before backgrounding. If app lock is
        // enabled, leave it paused so media cannot start behind the lock screen.
        if (offlinePlaybackWasPlayingBeforePause && !appLockEnabled() && !isFinishing && !isDestroyed) {
            try { (offlinePlayerOverlay?.getChildAt(0) as? VideoView)?.start() }
            catch (failure: Exception) {
                android.util.Log.w("KlyroDownloads", "Could not resume offline playback.", failure)
            }
        }
        offlinePlaybackWasPlayingBeforePause = false
        if (::webView.isInitialized && !isFinishing && !isDestroyed) {
            webView.onResume()
            webView.evaluateJavascript("window.klyroHandleAppForeground && window.klyroHandleAppForeground()", null)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::webView.isInitialized && !isDestroyed) {
            try {
                webView.saveState(outState)
            } catch (failure: Exception) {
                android.util.Log.w("KlyroWebView", "Could not save WebView navigation state.", failure)
            }
        }
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        // Release VideoView and detach its overlay before the Activity context is destroyed.
        closeOfflinePlayer()
        fileCallback?.onReceiveValue(null)
        fileCallback = null
        pendingWebPermission?.deny()
        pendingWebPermission = null
        nativeAd?.destroy()
        nativeAd = null
        activeNativeAd?.destroy()
        activeNativeAd = null
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.removeJavascriptInterface("KlyroTranslate")
            webView.removeJavascriptInterface("KlyroQr")
            (webView.parent as? android.view.ViewGroup)?.removeView(webView)
            webView.destroy()
        }
        super.onDestroy()
    }
}

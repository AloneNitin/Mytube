package com.alonenitin.mytube

import android.content.ContentResolver
import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

internal data class NativeCloudinaryUpload(
    val secureUrl: String,
    val resourceType: String,
    val thumbnailUrl: String
)

/**
 * Uploads user-selected media through the existing unsigned Cloudinary preset.
 * The preset is public by design; no API secret is embedded in the Android app.
 */
internal object NativeCloudinaryUploader {
    private const val CLOUD_NAME = "cfshiajg"
    private const val UPLOAD_PRESET = "Mytube_preset"
    private const val MAX_IMAGE_BYTES = 20L * 1024 * 1024
    private const val MAX_VIDEO_BYTES = 150L * 1024 * 1024

    fun upload(contentResolver: ContentResolver, uri: Uri, mimeType: String, onProgress: (Long, Long) -> Unit = { _, _ -> }): NativeCloudinaryUpload {
        require(KlyroMediaMimePolicy.isSupported(mimeType)) { "Choose a valid image or video file." }
        val isImage = mimeType.startsWith("image/")
        val isVideo = mimeType.startsWith("video/")
        val resource = if (isImage) "image" else "video"
        val maxBytes = if (isImage) MAX_IMAGE_BYTES else MAX_VIDEO_BYTES
        require(uri.scheme == "content" || uri.scheme == "file") { "Choose media from this device." }
        val size = if (uri.scheme == "file") {
            File(uri.path ?: "").takeIf { it.isFile }?.length() ?: -1L
        } else {
            contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        }
        require(KlyroUploadSizePolicy.isAllowed(size, maxBytes)) {
            "File is too large. Maximum allowed: ${maxBytes / (1024 * 1024)} MB."
        }

        val boundary = "Klyro-${UUID.randomUUID()}"
        val connection = (URL("https://api.cloudinary.com/v1_1/$CLOUD_NAME/$resource/upload")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 20_000
            readTimeout = 180_000
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setChunkedStreamingMode(64 * 1024)
        }

        try {
            connection.outputStream.use { output ->
                fun field(name: String, value: String) {
                    output.write("--$boundary\r\n".toByteArray())
                    output.write("Content-Disposition: form-data; name=\"$name\"\r\n\r\n".toByteArray())
                    output.write(value.toByteArray())
                    output.write("\r\n".toByteArray())
                }
                field("upload_preset", UPLOAD_PRESET)
                output.write("--$boundary\r\n".toByteArray())
                output.write("Content-Disposition: form-data; name=\"file\"; filename=\"klyro-upload\"\r\n".toByteArray())
                output.write("Content-Type: $mimeType\r\n\r\n".toByteArray())
                val inputStream = if (uri.scheme == "file") {
                    File(uri.path ?: "").takeIf { it.isFile }?.let { FileInputStream(it) }
                } else {
                    contentResolver.openInputStream(uri)
                }
                val totalBytes = inputStream?.use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        total += count
                        require(total <= maxBytes) {
                            "File is too large. Maximum allowed: ${maxBytes / (1024 * 1024)} MB."
                        }
                        output.write(buffer, 0, count)
                        onProgress(total, size)
                    }
                    total
                } ?: throw IllegalStateException("Could not open the selected file.")
                require(totalBytes > 0L) { "The selected file is empty. Choose a non-empty image or video." }
                output.write("\r\n--$boundary--\r\n".toByteArray())
            }

            val status = connection.responseCode
            val response = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = JSONObject(response.ifBlank { "{}" })
            if (status !in 200..299) {
                val message = json.optJSONObject("error")?.optString("message")
                throw IllegalStateException(message?.takeIf { it.isNotBlank() } ?: "Cloudinary upload failed (HTTP $status).")
            }
            val secureUrl = json.optString("secure_url")
            require(CloudinaryDownloadUrlPolicy.isAllowed(secureUrl)) {
                "Upload service returned an unexpected media URL."
            }
            val parsed = URL(secureUrl)
            val thumbnailUrl = if (resource == "video") {
                val path = parsed.path.orEmpty()
                val transformed = path.replaceFirst("/video/upload/", "/video/upload/so_0,f_jpg/")
                    .replace(Regex("\\.[^./]+$"), ".jpg")
                URL(parsed.protocol, parsed.host, parsed.port, transformed).toString()
            } else secureUrl
            return NativeCloudinaryUpload(secureUrl, resource, thumbnailUrl)
        } finally {
            connection.disconnect()
        }
    }
}

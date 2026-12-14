package com.alonenitin.mytube

import java.net.URI

/**
 * Accepts only canonical Cloudinary delivery URLs before handing them to
 * Android DownloadManager. This is input validation, not server authorization.
 */
internal object CloudinaryDownloadUrlPolicy {
    fun isAllowed(rawUrl: String): Boolean {
        if (rawUrl.isBlank() || rawUrl.length > 4_096 || rawUrl.any { it.isISOControl() || it == '\\' }) return false
        return try {
            val uri = URI(rawUrl)
            if (!uri.isAbsolute || uri.scheme != "https" ||
                !uri.host.equals("res.cloudinary.com", ignoreCase = true) ||
                (uri.port != -1 && uri.port != 443) ||
                uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null
            ) return false

            val rawPath = uri.rawPath ?: return false
            if (!rawPath.startsWith("/") || rawPath.contains('\\')) return false
            val segments = rawPath.split('/').drop(1)
            if (segments.size < 4 || segments.any { it.isEmpty() || it == "." || it == ".." }) return false
            if (!segments[0].matches(Regex("[A-Za-z0-9_-]+"))) return false
            if (segments[1] !in setOf("image", "video") || segments[2] != "upload") return false

            // Encoded separators and dots can be interpreted differently by
            // downstream URL handlers; reject them instead of normalizing.
            segments.drop(3).all {
                !Regex("(?i)%2f|%5c|%2e").containsMatchIn(it)
            }
        } catch (_: Exception) {
            false
        }
    }
}

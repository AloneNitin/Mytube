package com.alonenitin.mytube

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudinaryDownloadUrlPolicyTest {
    @Test fun acceptsCanonicalCloudinaryDeliveryUrls() {
        assertTrue(CloudinaryDownloadUrlPolicy.isAllowed("https://res.cloudinary.com/demo/image/upload/v123/photo.jpg"))
        assertTrue(CloudinaryDownloadUrlPolicy.isAllowed("https://res.cloudinary.com/demo/video/upload/folder/clip.mp4"))
        assertTrue(CloudinaryDownloadUrlPolicy.isAllowed("https://res.cloudinary.com:443/demo/image/upload/photo.webp"))
    }

    @Test fun rejectsUntrustedOriginsAndSchemes() {
        listOf(
            "http://res.cloudinary.com/demo/image/upload/photo.jpg",
            "https://res.cloudinary.com.attacker.example/demo/image/upload/photo.jpg",
            "https://attacker.example/demo/image/upload/photo.jpg",
            "https://user@res.cloudinary.com/demo/image/upload/photo.jpg",
            "https://res.cloudinary.com:8443/demo/image/upload/photo.jpg"
        ).forEach { assertFalse(it, CloudinaryDownloadUrlPolicy.isAllowed(it)) }
    }

    @Test fun rejectsOversizedUrlsAndBackslashAmbiguity() {
        assertFalse(CloudinaryDownloadUrlPolicy.isAllowed("https://res.cloudinary.com/demo/image/upload/" + "a".repeat(4_100) + ".jpg"))
        assertFalse(CloudinaryDownloadUrlPolicy.isAllowed("https://res.cloudinary.com/demo\\image/upload/photo.jpg"))
        assertFalse(CloudinaryDownloadUrlPolicy.isAllowed("https://res.cloudinary.com/demo/image/upload/folder\\\\photo.jpg"))
    }

    @Test fun rejectsUnexpectedUrlComponentsAndPaths() {
        listOf(
            "https://res.cloudinary.com/demo/image/upload/photo.jpg?token=abc",
            "https://res.cloudinary.com/demo/image/upload/photo.jpg#fragment",
            "https://res.cloudinary.com/demo/raw/upload/document.pdf",
            "https://res.cloudinary.com/demo/image/fetch/photo.jpg",
            "https://res.cloudinary.com/demo/image/upload",
            "https://res.cloudinary.com/demo/image/upload/../secret.jpg",
            "https://res.cloudinary.com/demo/image/upload/%2e%2e/secret.jpg",
            "https://res.cloudinary.com/demo/image/upload/folder%2fsecret.jpg",
            ""
        ).forEach { assertFalse(it, CloudinaryDownloadUrlPolicy.isAllowed(it)) }
    }
}

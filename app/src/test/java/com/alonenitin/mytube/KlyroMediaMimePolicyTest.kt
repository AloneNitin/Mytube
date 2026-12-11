package com.alonenitin.mytube

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KlyroMediaMimePolicyTest {
    @Test
    fun acceptsCommonImageAndVideoTypes() {
        listOf("image/jpeg", "image/png", "image/heic", "video/mp4", "video/quicktime").forEach {
            assertTrue(it, KlyroMediaMimePolicy.isSupported(it))
        }
    }

    @Test
    fun rejectsOtherTypesAndMalformedHeaderValues() {
        listOf(
            "", "application/pdf", "audio/mpeg", "image/", "video/mp4; charset=utf-8",
            "image/jpeg\\r\\nX-Injected: yes", " image/jpeg", "image/jpeg ",
            "image\\u0000/jpeg", "image/" + "a".repeat(130)
        ).forEach {
            assertFalse(it, KlyroMediaMimePolicy.isSupported(it))
        }
    }
}

package com.alonenitin.mytube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeStoryReplyPayloadTest {
    @Test fun buildsLegacyCompatibleStoryReplyMessage() {
        val payload = buildKlyroStoryReplyPayload(
            senderUid = "viewer-1",
            recipientUid = "creator-1",
            replyText = "  Great Story!  ",
            storyUrl = "https://res.cloudinary.com/demo/image/upload/story.jpg",
            storyMediaType = "image",
            createdAt = 1234L
        )

        assertEquals("viewer-1", payload["from"])
        assertEquals("creator-1", payload["to"])
        assertEquals("story_reply", payload["type"])
        assertEquals("Great Story!", payload["text"])
        assertEquals(1234L, payload["created"])
        assertEquals(false, payload["read"])
        assertNull(payload["reaction"])
        assertNull(payload["replyTo"])
        @Suppress("UNCHECKED_CAST")
        val share = payload["share"] as Map<String, String>
        assertEquals("https://res.cloudinary.com/demo/image/upload/story.jpg", share["url"])
        assertEquals("image", share["type"])
    }

    @Test fun trimsAndBoundsStoryReplyTextToTwoThousandCharacters() {
        val payload = buildKlyroStoryReplyPayload(
            "viewer-1", "creator-1", "  " + "x".repeat(2_010) + "  ",
            "https://example.com/story.mp4", "video", 55L
        )
        val text = payload["text"] as String
        assertEquals(2_000, text.length)
        assertTrue(text.all { it == 'x' })
        assertFalse(text.startsWith(" "))
        assertFalse(text.endsWith(" "))
    }

    @Test fun preservesStoryMediaTypeInShareSnapshot() {
        val payload = buildKlyroStoryReplyPayload(
            "viewer-1", "creator-1", "Nice", "https://example.com/story.mp4", "video", 99L
        )
        @Suppress("UNCHECKED_CAST")
        val share = payload["share"] as Map<String, String>
        assertEquals("video", share["type"])
    }
}

package com.alonenitin.mytube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeStoryReplyPayloadTest {
    @Test fun buildsNotificationUsingExistingInboxSchema() {
        val payload = buildKlyroStoryReplyNotification(
            senderUid = "viewer-1",
            senderName = "Viewer",
            recipientUid = "creator-1",
            replyText = "  Great Story!  ",
            createdAt = 1234L
        )
        assertEquals("viewer-1", payload["fromUid"])
        assertEquals("Viewer", payload["from"])
        assertEquals("creator-1", payload["to"])
        assertEquals("story_reply", payload["type"])
        assertEquals("Great Story!", payload["message"])
        assertEquals(false, payload["read"])
        assertEquals(1234L, payload["created"])
        assertEquals(7, payload.size)
    }

    @Test fun trimsAndBoundsNotificationTextToOneThousandCharacters() {
        val payload = buildKlyroStoryReplyNotification(
            "viewer-1", "Viewer", "creator-1", "  " + "x".repeat(1_010) + "  ", 55L
        )
        val message = payload["message"] as String
        assertEquals(1_000, message.length)
        assertTrue(message.all { it == 'x' })
        assertFalse(message.startsWith(" "))
        assertFalse(message.endsWith(" "))
    }

    @Test fun boundsSenderDisplayName() {
        val payload = buildKlyroStoryReplyNotification(
            "viewer-1", "N".repeat(140), "creator-1", "Nice", 99L
        )
        assertEquals(120, (payload["from"] as String).length)
    }

    @Test fun buildsMinimalStoryReactionRecord() {
        val payload = buildKlyroStoryReactionPayload("viewer-1", 1234L)
        assertEquals(mapOf("viewerUid" to "viewer-1", "created" to 1234L), payload)
        assertEquals(2, payload.size)
    }
}

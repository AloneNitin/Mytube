package com.alonenitin.mytube

import org.junit.Assert.assertEquals
import org.junit.Test

class KlyroDmConversationTest {
    @Test fun groupsMessagesByOtherParticipantAndUsesNewestMessage() {
        val rows = listOf(
            KlyroDmMessage("1", "me", "alice", "older", 10L, true),
            KlyroDmMessage("2", "bob", "me", "from bob", 30L, false),
            KlyroDmMessage("3", "me", "alice", "newer", 40L, true),
            KlyroDmMessage("4", "alice", "me", "reply", 20L, false)
        )
        val result = buildKlyroDmConversations(rows, "me")
        assertEquals(listOf("alice", "bob"), result.map { it.peerUid })
        assertEquals("newer", result[0].latest.text)
        assertEquals(1, result[0].unreadCount)
        assertEquals(1, result[1].unreadCount)
    }

    @Test fun ignoresMessagesThatDoNotInvolveCurrentUser() {
        val rows = listOf(
            KlyroDmMessage("1", "alice", "bob", "unrelated", 10L, false),
            KlyroDmMessage("2", "me", "me", "self", 20L, false),
            KlyroDmMessage("3", "me", "alice", "valid", 30L, false)
        )
        val result = buildKlyroDmConversations(rows, "me")
        assertEquals(listOf("alice"), result.map { it.peerUid })
        assertEquals("valid", result.single().latest.text)
    }

    @Test fun emptyInboxReturnsNoConversations() {
        assertEquals(emptyList<KlyroDmConversation>(), buildKlyroDmConversations(emptyList(), "me"))
    }

    @Test fun outgoingUnreadMessagesDoNotCountAsUnreadForCurrentUser() {
        val rows = listOf(KlyroDmMessage("1", "me", "alice", "sent", 10L, false))
        assertEquals(0, buildKlyroDmConversations(rows, "me").single().unreadCount)
    }
}

package com.alonenitin.mytube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NativeDirectMessagePayloadTest {
    @Test fun buildsMessageWithExactAllowedTextSchema() {
        val payload = buildKlyroTextMessagePayload("sender", "recipient", "  Hello there  ", 123L)
        assertEquals(
            mapOf(
                "from" to "sender", "to" to "recipient", "type" to "text",
                "text" to "Hello there", "created" to 123L, "read" to false,
                "reaction" to null, "replyTo" to null
            ),
            payload
        )
    }

    @Test fun rejectsBlankOversizedAndSelfDirectedMessages() {
        assertThrows(IllegalArgumentException::class.java) {
            buildKlyroTextMessagePayload("a", "b", "   ", 1L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            buildKlyroTextMessagePayload("a", "b", "x".repeat(2_001), 1L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            buildKlyroTextMessagePayload("a", "a", "Hello", 1L)
        }
    }

    @Test fun boundsTextAtTwoThousandCharacters() {
        val payload = buildKlyroTextMessagePayload("a", "b", "x".repeat(2_000), 1L)
        assertEquals(2_000, payload["text"]?.toString()?.length)
    }

    @Test fun buildsDeterministicPendingRequestSchema() {
        assertEquals(
            mapOf("from" to "sender", "to" to "recipient", "status" to "pending", "created" to 456L),
            buildKlyroDmRequestPayload("sender", "recipient", 456L)
        )
    }

    @Test fun rejectsInvalidRequestParticipantsAndTimestamp() {
        assertThrows(IllegalArgumentException::class.java) {
            buildKlyroDmRequestPayload("same", "same", 1L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            buildKlyroDmRequestPayload("sender", "recipient", -1L)
        }
    }
    @Test fun includesValidatedReplyReferenceInMessagePayload() {
        val reply = mapOf("id" to "message-1", "text" to "Original", "from" to "alice")
        val payload = buildKlyroTextMessagePayload("me", "alice", "Reply", 789L, reply)
        assertEquals(reply, payload["replyTo"])
    }

    @Test fun rejectsMalformedReplyReference() {
        assertThrows(IllegalArgumentException::class.java) {
            buildKlyroTextMessagePayload("me", "alice", "Reply", 789L, mapOf("id" to "only-id"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            buildKlyroTextMessagePayload("me", "alice", "Reply", 789L,
                mapOf("id" to "x".repeat(129), "text" to "ok", "from" to "alice"))
        }
    }

}

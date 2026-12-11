package com.alonenitin.mytube

import org.junit.Assert.assertEquals
import org.junit.Test

class NativeNotificationFilterTest {
    private fun notification(id: String, created: Long, read: Boolean) =
        NativeKlyroNotification(id, "Creator", "creator-$id", "story_reply", "", created, read)

    @Test fun allFilterKeepsReadAndUnreadInNewestFirstOrder() {
        val input = listOf(notification("old", 10L, false), notification("new", 30L, true), notification("mid", 20L, false))
        assertEquals(listOf("new", "mid", "old"), filterKlyroNotifications(input, unreadOnly = false).map { it.id })
    }

    @Test fun unreadFilterExcludesReadAndKeepsNewestFirstOrder() {
        val input = listOf(notification("old", 10L, false), notification("new", 30L, true), notification("mid", 20L, false))
        assertEquals(listOf("mid", "old"), filterKlyroNotifications(input, unreadOnly = true).map { it.id })
    }

    @Test fun unreadFilterReturnsEmptyWhenEverythingIsRead() {
        val input = listOf(notification("one", 10L, true), notification("two", 20L, true))
        assertEquals(emptyList<String>(), filterKlyroNotifications(input, unreadOnly = true).map { it.id })
    }
}

package com.alonenitin.mytube

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeStoryVisibilityTest {
    @Test fun publicStoriesAreVisibleToSignedOutAndSignedInViewers() {
        assertTrue(isKlyroStoryVisibleToViewer("public", "creator", null, emptySet()))
        assertTrue(isKlyroStoryVisibleToViewer("public", "creator", "viewer", emptySet()))
    }

    @Test fun followersStoriesAreVisibleOnlyToOwnerOrFollowers() {
        assertTrue(isKlyroStoryVisibleToViewer("followers", "creator", "creator", emptySet()))
        assertTrue(isKlyroStoryVisibleToViewer("followers", "creator", "viewer", setOf("creator")))
        assertFalse(isKlyroStoryVisibleToViewer("followers", "creator", "viewer", emptySet()))
        assertFalse(isKlyroStoryVisibleToViewer("followers", "creator", null, emptySet()))
    }

    @Test fun privateAndUnknownStoriesAreHiddenFromOtherViewers() {
        assertTrue(isKlyroStoryVisibleToViewer("private", "creator", "creator", emptySet()))
        assertFalse(isKlyroStoryVisibleToViewer("private", "creator", "viewer", setOf("creator")))
        assertFalse(isKlyroStoryVisibleToViewer("close_friends", "creator", "viewer", setOf("creator")))
        assertFalse(isKlyroStoryVisibleToViewer("", "creator", null, emptySet()))
    }

    @Test fun archivedAndExpiredStoriesAreNotEligible() {
        assertFalse(isKlyroStoryEligibleForViewer("public", "creator", null, emptySet(), 99L, 100L, false))
        assertFalse(isKlyroStoryEligibleForViewer("public", "creator", null, emptySet(), 101L, 100L, true))
    }

    @Test fun activeUnarchivedStoriesRespectAudience() {
        assertTrue(isKlyroStoryEligibleForViewer("public", "creator", null, emptySet(), 101L, 100L, false))
        assertTrue(isKlyroStoryEligibleForViewer("followers", "creator", "viewer", setOf("creator"), 101L, 100L, false))
        assertFalse(isKlyroStoryEligibleForViewer("followers", "creator", "viewer", emptySet(), 101L, 100L, false))
    }

    @Test fun storyExpiringAtCurrentInstantIsAlreadyExpired() {
        assertFalse(isKlyroStoryEligibleForViewer("public", "creator", "viewer", emptySet(), 100L, 100L, false))
    }

    @Test fun ownerCanSeeOwnActivePrivateStoryButNotArchivedOrExpiredStory() {
        assertTrue(isKlyroStoryEligibleForViewer("private", "creator", "creator", emptySet(), 101L, 100L, false))
        assertFalse(isKlyroStoryEligibleForViewer("private", "creator", "creator", emptySet(), 100L, 100L, false))
        assertFalse(isKlyroStoryEligibleForViewer("private", "creator", "creator", emptySet(), 101L, 100L, true))
    }
}

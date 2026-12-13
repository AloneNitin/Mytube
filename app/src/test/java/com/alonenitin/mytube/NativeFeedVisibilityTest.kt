package com.alonenitin.mytube

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeFeedVisibilityTest {
    @Test fun legacyPublicProfilesCanUseTheirUidDocumentKeyWhenUidFieldIsMissing() {
        assertTrue(resolveKlyroPublicProfileUid("creator-uid", null) == "creator-uid")
        assertTrue(resolveKlyroPublicProfileUid("creator-uid", "") == "creator-uid")
    }

    @Test fun publicProfileUidMustMatchItsDocumentKey() {
        assertTrue(resolveKlyroPublicProfileUid("creator-uid", "creator-uid") == "creator-uid")
        assertTrue(resolveKlyroPublicProfileUid("creator-uid", "another-user") == null)
        assertTrue(resolveKlyroPublicProfileUid("", null) == null)
    }

    @Test fun publicPostsAreVisibleToSignedOutAndSignedInViewers() {
        assertTrue(isKlyroPostVisibleToViewer("public", "creator", null, emptySet()))
        assertTrue(isKlyroPostVisibleToViewer("public", "creator", "viewer", emptySet()))
    }

    @Test fun followersPostsAreVisibleOnlyToOwnerOrFollowers() {
        assertTrue(isKlyroPostVisibleToViewer("followers", "creator", "creator", emptySet()))
        assertTrue(isKlyroPostVisibleToViewer("followers", "creator", "viewer", setOf("creator")))
        assertFalse(isKlyroPostVisibleToViewer("followers", "creator", "viewer", emptySet()))
        assertFalse(isKlyroPostVisibleToViewer("followers", "creator", null, emptySet()))
    }

    @Test fun privateAndUnknownAudiencesAreNotVisibleToOtherViewers() {
        assertTrue(isKlyroPostVisibleToViewer("private", "creator", "creator", emptySet()))
        assertFalse(isKlyroPostVisibleToViewer("private", "creator", "viewer", setOf("creator")))
        assertFalse(isKlyroPostVisibleToViewer("close_friends", "creator", "viewer", setOf("creator")))
        assertFalse(isKlyroPostVisibleToViewer("", "creator", null, emptySet()))
    }
}

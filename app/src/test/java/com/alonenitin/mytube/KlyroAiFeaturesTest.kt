package com.alonenitin.mytube

import org.junit.Assert.*
import org.junit.Test

class KlyroAiFeaturesTest {
    @Test fun feedScoreIsBoundedAndRewardsRelevantSignals() {
        val baseline = KlyroAiFeatures.feedScore(KlyroAiFeatures.FeedSignals("a", "u", ageHours = 24.0))
        val relevant = KlyroAiFeatures.feedScore(KlyroAiFeatures.FeedSignals(
            "b", "u", likes = 50, comments = 12, viewerFollowsAuthor = true, viewerLiked = true, ageHours = 1.0
        ))
        assertTrue(relevant > baseline)
        assertTrue(KlyroAiFeatures.feedScore(KlyroAiFeatures.FeedSignals("x", "u", likes = -10, ageHours = -2.0)) in 0.0..40.0)
    }

    @Test fun rankingIsDeterministicAndOnlyReordersProvidedCandidates() {
        val input = listOf(
            KlyroAiFeatures.FeedSignals("old", "a", ageHours = 100.0),
            KlyroAiFeatures.FeedSignals("new", "b", likes = 30, ageHours = 1.0)
        )
        val ranked = KlyroAiFeatures.rankAuthorizedFeed(input)
        assertEquals(setOf("old", "new"), ranked.map { it.postId }.toSet())
        assertEquals("new", ranked.first().postId)
        assertEquals(ranked, KlyroAiFeatures.rankAuthorizedFeed(input))
    }

    @Test fun safetySignalsAreAdvisoryAndReturnReasons() {
        val clean = KlyroAiFeatures.inspectContent("A new photo from today")
        assertFalse(clean.suspicious)
        val spam = KlyroAiFeatures.inspectContent("Buy followers now https://a.test https://b.test https://c.test https://d.test")
        assertTrue(spam.suspicious)
        assertTrue(spam.reasons.contains("many_links"))
        assertTrue(spam.reasons.contains("engagement_spam_phrase"))
    }

    @Test fun creatorMetricsHandleZeroAndNegativeCounts() {
        val empty = KlyroAiFeatures.creatorInsights(0, 5, 2)
        assertEquals(0.0, empty.engagementRate, 0.0)
        val measured = KlyroAiFeatures.creatorInsights(100, 6, 2)
        assertEquals(8.0, measured.engagementRate, 0.001)
        assertEquals(6.0, measured.likeRate, 0.001)
        assertEquals(2.0, measured.commentRate, 0.001)
    }

    @Test fun hashtagSuggestionsAreUniqueBoundedAndOffline() {
        assertEquals(listOf("#klyro", "#creator"), KlyroAiFeatures.suggestHashtags("Klyro creator Klyro", 5))
        assertTrue(KlyroAiFeatures.suggestHashtags("one two", 0).isEmpty())
    }

    @Test fun captionIdeasAreEditableBoundedAndGoalAware() {
        val education = KlyroAiFeatures.suggestCaptionIdeas("Solar energy", "students", "education")
        assertEquals(3, education.size)
        assertTrue(education.all { it.contains("Solar energy") })
        assertTrue(education.first().contains("useful fact"))
        assertTrue(KlyroAiFeatures.suggestCaptionIdeas("   ").isEmpty())
        assertTrue(KlyroAiFeatures.suggestCaptionIdeas("A".repeat(200), goal = "unknown").all { it.length < 200 })
    }
}

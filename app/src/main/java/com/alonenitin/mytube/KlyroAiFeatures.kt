package com.alonenitin.mytube

import java.util.Locale
import kotlin.math.max

/**
 * Lightweight, deterministic Klyro AI foundations.
 *
 * These are local ranking/insight helpers, not a trained model and not a replacement
 * for server-side authorization or human moderation. No network, model runtime, or
 * Rudra dependency is used. Callers must pass only content already authorized for
 * the current viewer.
 */
internal object KlyroAiFeatures {
    data class FeedSignals(
        val postId: String,
        val authorUid: String,
        val likes: Int = 0,
        val comments: Int = 0,
        val viewerFollowsAuthor: Boolean = false,
        val viewerLiked: Boolean = false,
        val ageHours: Double = 24.0
    )

    data class SafetySignals(
        val suspicious: Boolean,
        val reasons: List<String>
    )

    data class CreatorInsights(
        val engagementRate: Double,
        val likeRate: Double,
        val commentRate: Double,
        val summary: String
    )

    /** Returns a bounded score. It never decides whether a post is authorized/visible. */
    fun feedScore(signals: FeedSignals): Double {
        val likes = max(0, signals.likes).coerceAtMost(1_000_000)
        val comments = max(0, signals.comments).coerceAtMost(1_000_000)
        val age = signals.ageHours.coerceIn(0.0, 24.0 * 365.0)
        val interaction = (kotlin.math.ln1p(likes.toDouble()) * 1.0) +
            (kotlin.math.ln1p(comments.toDouble()) * 2.0)
        val relationship = if (signals.viewerFollowsAuthor) 2.0 else 0.0
        val affinity = if (signals.viewerLiked) 0.5 else 0.0
        val freshness = 4.0 / (1.0 + age / 12.0)
        return (interaction + relationship + affinity + freshness).coerceIn(0.0, 40.0)
    }

    /** Stable ranking for an already-authorized candidate list; no extra reads are performed. */
    fun rankAuthorizedFeed(candidates: List<FeedSignals>): List<FeedSignals> =
        candidates.sortedWith(
            compareByDescending<FeedSignals> { feedScore(it) }
                .thenBy { it.postId }
        )

    /**
     * Conservative advisory spam signals. Results must be reviewed; never auto-ban,
     * auto-delete, or hide content based only on this heuristic.
     */
    fun inspectContent(text: String): SafetySignals {
        val normalized = text.lowercase(Locale.ROOT)
        val reasons = buildList {
            if (Regex("https?://").findAll(normalized).count() >= 4) add("many_links")
            if (Regex("(.)\\1{9,}").containsMatchIn(normalized)) add("repeated_characters")
            if (Regex("\\b(free followers|buy followers|guaranteed likes)\\b").containsMatchIn(normalized)) {
                add("engagement_spam_phrase")
            }
            if (text.length > 5_000) add("unusually_long_text")
        }
        return SafetySignals(suspicious = reasons.isNotEmpty(), reasons = reasons)
    }

    /** Basic creator metrics from counts supplied by the caller; no invented analytics. */
    fun creatorInsights(
        impressions: Long,
        likes: Long,
        comments: Long
    ): CreatorInsights {
        val safeImpressions = max(0L, impressions)
        val safeLikes = max(0L, likes)
        val safeComments = max(0L, comments)
        if (safeImpressions == 0L) {
            return CreatorInsights(0.0, 0.0, 0.0, "Not enough reach data yet.")
        }
        val likeRate = safeLikes.toDouble() / safeImpressions * 100.0
        val commentRate = safeComments.toDouble() / safeImpressions * 100.0
        val engagement = (safeLikes.toDouble() + safeComments.toDouble()) / safeImpressions.toDouble() * 100.0
        val summary = when {
            engagement >= 8.0 -> "Strong engagement. Keep learning from this format."
            engagement >= 3.0 -> "Steady engagement. Test one creative improvement."
            else -> "Try a clearer opening and a more specific audience prompt."
        }
        return CreatorInsights(engagement, likeRate, commentRate, summary)
    }

    /**
     * Offline creator-writing aid. Produces editable prompts, not auto-published copy.
     * Inputs are user-provided and remain on-device; callers must never auto-submit.
     */
    fun suggestCaptionIdeas(topic: String, audience: String = "", goal: String = "engagement"): List<String> {
        val safeTopic = topic.trim().replace(Regex("\\s+"), " ").take(120)
        if (safeTopic.isBlank()) return emptyList()
        val safeAudience = audience.trim().replace(Regex("\\s+"), " ").take(80)
        val audiencePhrase = if (safeAudience.isBlank()) "your audience" else safeAudience
        val safeGoal = goal.lowercase(Locale.ROOT).takeIf {
            it in setOf("engagement", "education", "community", "storytelling")
        } ?: "engagement"
        val prompts = when (safeGoal) {
            "education" -> listOf(
                "One thing to know about $safeTopic: [add your useful fact].",
                "Here is a simple way to understand $safeTopic. What would you like explained next?",
                "Save this if you want to revisit this $safeTopic tip."
            )
            "community" -> listOf(
                "Let's talk about $safeTopic. What has your experience been?",
                "Share your perspective on $safeTopic with $audiencePhrase.",
                "Tag someone who would enjoy this conversation about $safeTopic."
            )
            "storytelling" -> listOf(
                "The moment that changed how I see $safeTopic: [tell your real story].",
                "A small story about $safeTopic, and what I learned from it.",
                "What happened next taught me something about $safeTopic."
            )
            else -> listOf(
                "What's your take on $safeTopic?",
                "Which part of $safeTopic should I cover next?",
                "Send this to someone interested in $safeTopic."
            )
        }
        return prompts
    }

    /** Offline writing aid: extracts safe, compact hashtag suggestions from user text. */
    fun suggestHashtags(caption: String, limit: Int = 8): List<String> {
        val safeLimit = limit.coerceIn(0, 12)
        if (safeLimit == 0) return emptyList()
        val stopWords = setOf("the", "and", "for", "with", "this", "that", "from", "your", "you", "are")
        return Regex("[\\p{L}\\p{N}]{3,24}")
            .findAll(caption.lowercase(Locale.ROOT))
            .map { it.value }
            .filterNot { it in stopWords }
            .distinct()
            .take(safeLimit)
            .map { "#$it" }
            .toList()
    }
}

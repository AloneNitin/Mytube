package com.alonenitin.mytube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KlyroAiModelCatalogTest {
    @Test
    fun candidateIsPinnedToAnImmutableRevision() {
        assertTrue(KlyroAiModelCatalog.isPinnedCandidateValid())
        assertEquals(40, KlyroAiModelCatalog.REVISION.length)
        assertEquals(64, KlyroAiModelCatalog.MODEL_SHA256.length)
        assertTrue(KlyroAiModelCatalog.MODEL_URL.contains(KlyroAiModelCatalog.REVISION))
    }

    @Test
    fun modelDownloadHasAnExplicitBound() {
        assertTrue(KlyroAiModelCatalog.MODEL_SIZE_BYTES <= KlyroAiModelCatalog.MAX_MODEL_SIZE_BYTES)
        assertTrue(KlyroAiModelCatalog.MODEL_SIZE_BYTES > 0L)
    }

    @Test
    fun modelUrlMustUsePinnedHttpsHost() {
        assertTrue(KlyroAiModelCatalog.MODEL_URL.startsWith("https://huggingface.co/"))
        assertFalse(KlyroAiModelCatalog.MODEL_URL.contains("@"))
        assertFalse(KlyroAiModelCatalog.MODEL_URL.contains("main/"))
    }
}

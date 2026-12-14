package com.alonenitin.mytube

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KlyroUploadSizePolicyTest {
    @Test
    fun acceptsUnknownAndNonEmptyFilesWithinLimit() {
        assertTrue(KlyroUploadSizePolicy.isAllowed(-1L, 100L))
        assertTrue(KlyroUploadSizePolicy.isAllowed(1L, 100L))
        assertTrue(KlyroUploadSizePolicy.isAllowed(100L, 100L))
    }

    @Test
    fun rejectsEmptyOversizedAndInvalidLimits() {
        assertFalse(KlyroUploadSizePolicy.isAllowed(0L, 100L))
        assertFalse(KlyroUploadSizePolicy.isAllowed(101L, 100L))
        assertFalse(KlyroUploadSizePolicy.isAllowed(1L, 0L))
        assertFalse(KlyroUploadSizePolicy.isAllowed(1L, -1L))
    }
}

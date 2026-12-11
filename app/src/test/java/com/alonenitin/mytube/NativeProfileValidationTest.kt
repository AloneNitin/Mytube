package com.alonenitin.mytube

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeProfileValidationTest {
    @Test fun acceptsValidPublicUsernames() {
        listOf("nitin123", "klyro_creator", "creator.name", "A1b").forEach {
            assertTrue(it, isValidKlyroUsername(it))
        }
    }

    @Test fun rejectsInvalidPublicUsernames() {
        listOf(
            "", "ab", "a".repeat(31), ".creator", "_creator", "creator.",
            "creator_", "two..dots", "has space", "has-dash", "name@domain"
        ).forEach { assertFalse(it, isValidKlyroUsername(it)) }
    }
}

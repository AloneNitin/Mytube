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

    @Test fun acceptsUsernameLengthBoundaries() {
        assertTrue("three-character minimum", isValidKlyroUsername("abc"))
        assertTrue("thirty-character maximum", isValidKlyroUsername("a".repeat(30)))
    }

    @Test fun acceptsInternationalLettersAndDigits() {
        assertTrue(isValidKlyroUsername("créateur7"))
        assertTrue(isValidKlyroUsername("用户123"))
    }

    @Test fun rejectsInvalidPublicUsernames() {
        listOf(
            "", "ab", "a".repeat(31), ".creator", "_creator", "creator.",
            "creator_", "two..dots", "has space", "has-dash", "name@domain"
        ).forEach { assertFalse(it, isValidKlyroUsername(it)) }
    }
}

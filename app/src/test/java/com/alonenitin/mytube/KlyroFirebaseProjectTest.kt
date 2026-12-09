package com.alonenitin.mytube

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KlyroFirebaseProjectTest {
    @Test
    fun acceptsTheConfiguredKlyroAndroidProject() {
        assertTrue(KlyroFirebaseProject.matches("mytube-64f4b", "1:847617014950:android:f9b63059c44fef4df50867"))
    }

    @Test
    fun rejectsAnotherFirebaseProject() {
        assertFalse(KlyroFirebaseProject.matches("another-project", "1:847617014950:android:f9b63059c44fef4df50867"))
    }

    @Test
    fun rejectsAnotherAndroidAppRegistration() {
        assertFalse(KlyroFirebaseProject.matches("mytube-64f4b", "1:847617014950:android:wrong"))
    }

    @Test
    fun rejectsMissingConfigurationValues() {
        assertFalse(KlyroFirebaseProject.matches(null, null))
    }
}

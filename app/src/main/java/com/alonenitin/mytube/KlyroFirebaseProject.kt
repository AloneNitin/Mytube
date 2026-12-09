package com.alonenitin.mytube

/**
 * Guards native Firebase startup against connecting to a different project
 * than the existing Klyro web application.
 */
internal object KlyroFirebaseProject {
    const val PROJECT_ID = "mytube-64f4b"
    const val ANDROID_APP_ID = "1:847617014950:android:f9b63059c44fef4df50867"

    fun matches(projectId: String?, applicationId: String?): Boolean =
        projectId == PROJECT_ID && applicationId == ANDROID_APP_ID
}

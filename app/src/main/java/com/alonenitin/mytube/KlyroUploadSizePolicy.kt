package com.alonenitin.mytube

/** Shared upload-size guard; unknown provider lengths are checked while streaming. */
internal object KlyroUploadSizePolicy {
    fun isAllowed(reportedSizeBytes: Long, maximumBytes: Long): Boolean =
        maximumBytes > 0L && (reportedSizeBytes < 0L ||
            reportedSizeBytes in 1L..maximumBytes)
}

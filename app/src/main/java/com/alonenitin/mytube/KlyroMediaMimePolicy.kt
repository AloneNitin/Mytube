package com.alonenitin.mytube

/**
 * Restricts upload content types to simple image/video MIME tokens.
 * This prevents malformed values from being inserted into multipart headers.
 */
internal object KlyroMediaMimePolicy {
    private val supportedPattern =
        Regex("""^(image|video)/[A-Za-z0-9][A-Za-z0-9!#$&^_.+-]{0,126}$""")

    fun isSupported(value: String): Boolean =
        value.length <= 140 && supportedPattern.matches(value)
}

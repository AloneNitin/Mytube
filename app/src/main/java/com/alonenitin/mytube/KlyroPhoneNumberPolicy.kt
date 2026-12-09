package com.alonenitin.mytube

/**
 * Validates phone numbers in E.164 format before Firebase Phone Auth is called.
 * This is input validation only; Firebase still verifies ownership via SMS.
 */
internal object KlyroPhoneNumberPolicy {
    private val e164Pattern = Regex("^\\\\+[1-9]\\\\d{7,14}$")

    fun isValidE164(value: String): Boolean = e164Pattern.matches(value)
}

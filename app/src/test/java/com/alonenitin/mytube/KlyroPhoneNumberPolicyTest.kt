package com.alonenitin.mytube

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KlyroPhoneNumberPolicyTest {
    @Test
    fun acceptsValidInternationalNumbers() {
        assertTrue(KlyroPhoneNumberPolicy.isValidE164("+14155552671"))
        assertTrue(KlyroPhoneNumberPolicy.isValidE164("+919876543210"))
    }

    @Test
    fun rejectsMissingCountryCodeAndLocalFormatting() {
        assertFalse(KlyroPhoneNumberPolicy.isValidE164("9876543210"))
        assertFalse(KlyroPhoneNumberPolicy.isValidE164(" +919876543210"))
        assertFalse(KlyroPhoneNumberPolicy.isValidE164("+91 9876543210"))
    }

    @Test
    fun rejectsInvalidCountryPrefixAndLength() {
        assertFalse(KlyroPhoneNumberPolicy.isValidE164("+0123456789"))
        assertFalse(KlyroPhoneNumberPolicy.isValidE164("+1234567"))
        assertFalse(KlyroPhoneNumberPolicy.isValidE164("+1234567890123456"))
    }
    @Test
    fun rejectsWhitespaceAndNonDigitCharacters() {
        assertFalse(KlyroPhoneNumberPolicy.isValidE164(""))
        assertFalse(KlyroPhoneNumberPolicy.isValidE164("+91-9876543210"))
        assertFalse(KlyroPhoneNumberPolicy.isValidE164("+91abc543210"))
    }

}

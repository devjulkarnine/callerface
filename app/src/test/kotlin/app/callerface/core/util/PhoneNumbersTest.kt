package app.callerface.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Number normalisation is the foundation of every lookup: a number that is
 * normalised differently than the source expects produces a silent miss.
 */
class PhoneNumbersTest {

    @Test
    fun `international number with plus is kept`() {
        assertEquals("+14155552671", PhoneNumbers.toE164("+1 415 555 2671", "US"))
    }

    @Test
    fun `international double zero prefix becomes plus`() {
        assertEquals("+4915123456789", PhoneNumbers.toE164("0049 151 23456789", "DE"))
    }

    @Test
    fun `national number is given the region country code`() {
        assertEquals("+4915123456789", PhoneNumbers.toE164("0151 23456789", "DE"))
    }

    @Test
    fun `german trunk prefix is removed`() {
        assertEquals("+4930123456", PhoneNumbers.toE164("030 123456", "DE"))
    }

    @Test
    fun `us national number gets the country code`() {
        assertEquals("+14155552671", PhoneNumbers.toE164("(415) 555-2671", "US"))
    }

    @Test
    fun `a number that already carries the country code is not given it twice`() {
        // A US toll free number typed without a plus.
        assertEquals("+18005551234", PhoneNumbers.toE164("18005551234", "US"))
        assertEquals("+18005551234", PhoneNumbers.toE164("1-800-555-1234", "US"))
        // The same rule for a two digit country code.
        assertEquals("+4915123456789", PhoneNumbers.toE164("4915123456789", "DE"))
    }

    @Test
    fun `a national number that starts with the country code digit is still national`() {
        // Ten digits is a US national number, not an international one.
        assertEquals("+14155552671", PhoneNumbers.toE164("4155552671", "US"))
    }

    @Test
    fun `garbage input produces an empty string`() {
        assertEquals("", PhoneNumbers.toE164("abc", "US"))
        assertEquals("", PhoneNumbers.toE164("", "US"))
        assertEquals("", PhoneNumbers.toE164("123", "US"))
    }

    @Test
    fun `too long a number is rejected`() {
        assertEquals("", PhoneNumbers.toE164("+1234567890123456789", "US"))
    }

    @Test
    fun `unknown region keeps the digits with a plus`() {
        assertEquals("+4155552671", PhoneNumbers.toE164("4155552671", "ZZ"))
    }

    @Test
    fun `digits only strips formatting`() {
        assertEquals("14155552671", PhoneNumbers.digitsOf("+1 (415) 555-2671"))
    }

    @Test
    fun `display formatting is regional`() {
        assertEquals("(415) 555-2671", PhoneNumbers.formatForDisplay("+14155552671", "US"))
        assertEquals("+49 151 2345 6789", PhoneNumbers.formatForDisplay("+4915123456789", "DE"))
        assertEquals("+44 7400 123456", PhoneNumbers.formatForDisplay("+447400123456", "GB"))
    }

    @Test
    fun `numbers match on the last digits across formats`() {
        assertTrue(PhoneNumbers.matches("+4915123456789", "+15123456789"))
        assertFalse(PhoneNumbers.matches("+4915123456789", "+4999999999999"))
    }

    @Test
    fun `identical numbers always match`() {
        assertTrue(PhoneNumbers.matches("+14155552671", "+14155552671"))
    }

    @Test
    fun `region calling codes are known for the common regions`() {
        assertEquals("1", PhoneNumbers.regionCallingCode("US"))
        assertEquals("44", PhoneNumbers.regionCallingCode("GB"))
        assertEquals("49", PhoneNumbers.regionCallingCode("DE"))
        assertEquals("91", PhoneNumbers.regionCallingCode("IN"))
        assertEquals(null, PhoneNumbers.regionCallingCode("ZZ"))
    }
}

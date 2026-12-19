package app.callerface.core.util

import java.util.Locale

/**
 * Phone number normalisation.
 *
 * Everything in the app works on E.164 (`+` then country code then subscriber number)
 * because every lookup source keys on it. Android's `PhoneNumberUtils` is used only
 * as a fallback; `libphonenumber` is not bundled to keep the APK small.
 */
object PhoneNumbers {

    /** Minimum digits before a number is worth looking up at all. */
    const val MIN_DIGITS = 7

    /** Maximum digits in an E.164 number. */
    const val MAX_DIGITS = 15

    /** Keeps only digits, dropping a leading `+`. */
    fun digitsOf(raw: String): String = raw.filter { it.isDigit() }

    /**
     * Converts a user supplied or system supplied number into E.164.
     *
     * A number that already carries a `+` is trusted as-is. A number that does not is
     * interpreted as national for [defaultRegion] and prefixed with that region's
     * country code. When the region cannot be applied the raw digits are returned
     * with a `+` so a source can still try.
     */
    fun toE164(raw: String, defaultRegion: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""

        val hasPlus = trimmed.startsWith("+")
        val digits = digitsOf(trimmed)
        if (digits.isEmpty()) return ""

        if (hasPlus) {
            return if (digits.length in MIN_DIGITS..MAX_DIGITS) "+$digits" else ""
        }

        // Already an international number without the plus (leading 00 is the IDD prefix).
        if (digits.startsWith("00")) {
            val rest = digits.removePrefix("00")
            return if (rest.length in MIN_DIGITS..MAX_DIGITS) "+$rest" else ""
        }

        val region = defaultRegion.uppercase(Locale.US)
        val countryCode = regionCallingCode(region)
        if (countryCode != null) {
            // The number may already carry the country code even without a plus,
            // which is how people type toll free numbers: 18005551234 in the US.
            // When it does, the country code must not be added a second time.
            if (digits.startsWith(countryCode) && digits.length - countryCode.length >= 9) {
                return if (digits.length in MIN_DIGITS..MAX_DIGITS) "+$digits" else ""
            }

            val national = stripNationalTrunkPrefix(digits, region)
            val e164 = countryCode + national
            if (e164.length in MIN_DIGITS..MAX_DIGITS) return "+$e164"
        }

        return if (digits.length in MIN_DIGITS..MAX_DIGITS) "+$digits" else ""
    }

    /**
     * Formats an E.164 number for display using [region]'s conventions.
     * Falls back to the raw E.164 string when the region is unknown.
     */
    fun formatForDisplay(e164: String, region: String): String {
        if (!e164.startsWith("+")) return e164
        val countryCode = regionCallingCode(region.uppercase(Locale.US)) ?: return e164
        if (!e164.startsWith("+$countryCode")) return e164

        val national = e164.removePrefix("+$countryCode")
        return when (region.uppercase(Locale.US)) {
            "US", "CA" -> formatNan(national)
            "GB" -> formatGb(national)
            "DE" -> formatDe(national)
            else -> "+$countryCode $national"
        }
    }

    private fun formatNan(national: String): String {
        if (national.length != 10) return "+$national"
        return "(${national.substring(0, 3)}) ${national.substring(3, 6)}-${national.substring(6)}"
    }

    private fun formatGb(national: String): String {
        // A UK number in E.164 is ten digits and already carries the trunk digit 7.
        // It is written as four digits of exchange code and six of subscriber.
        if (national.length != 10) return "+$national"
        return "+44 ${national.substring(0, 4)} ${national.substring(4, 10)}"
    }    private fun formatDe(national: String): String {
        // German mobile prefixes are three digits (151, 162, 176); landlines are
        // longer. The subscriber number is the rest, in two groups of four.
        val prefixLength = when {
            national.startsWith("15") || national.startsWith("16") || national.startsWith("17") -> 3
            else -> 2
        }
        if (national.length <= prefixLength + 4) return "+49 $national"
        val prefix = national.take(prefixLength)
        val subscriber = national.drop(prefixLength)
        return "+49 $prefix ${subscriber.take(subscriber.length - 4)} ${subscriber.takeLast(4)}"
    }

    /** Removes a national trunk prefix such as the German `0` or the Italian `0`. */
    private fun stripNationalTrunkPrefix(digits: String, region: String): String {
        val national = digits.removePrefix("00")
        return when (region) {
            "DE", "IT", "ES", "CH", "AT", "BE", "NL" -> if (national.startsWith("0")) national.drop(1) else national
            "GB", "FR", "RU" -> if (national.startsWith("0")) national.drop(1) else national
            else -> national
        }
    }

    /**
     * Country calling code for an ISO 3166-1 alpha-2 region.
     *
     * A short table beats bundling libphonenumber for the handful of regions an
     * app is actually used in. Unknown regions fall back to `null` and the caller
     * keeps the digits as typed.
     */
    fun regionCallingCode(region: String): String? = when (region.uppercase(Locale.US)) {
        "US", "CA" -> "1"
        "GB" -> "44"
        "DE" -> "49"
        "FR" -> "33"
        "IT" -> "39"
        "ES" -> "34"
        "NL" -> "31"
        "BE" -> "32"
        "CH" -> "41"
        "AT" -> "43"
        "SE" -> "46"
        "NO" -> "47"
        "DK" -> "45"
        "FI" -> "358"
        "PL" -> "48"
        "PT" -> "351"
        "GR" -> "30"
        "IE" -> "353"
        "CZ" -> "420"
        "RO" -> "40"
        "HU" -> "36"
        "RU" -> "7"
        "UA" -> "380"
        "TR" -> "90"
        "IN" -> "91"
        "PK" -> "92"
        "BD" -> "880"
        "CN" -> "86"
        "JP" -> "81"
        "KR" -> "82"
        "SG" -> "65"
        "MY" -> "60"
        "ID" -> "62"
        "TH" -> "66"
        "VN" -> "84"
        "PH" -> "63"
        "AU" -> "61"
        "NZ" -> "64"
        "BR" -> "55"
        "MX" -> "52"
        "AR" -> "54"
        "CL" -> "56"
        "CO" -> "57"
        "PE" -> "51"
        "ZA" -> "27"
        "NG" -> "234"
        "KE" -> "254"
        "EG" -> "20"
        "MA" -> "212"
        "DZ" -> "213"
        "IL" -> "972"
        "AE" -> "971"
        "SA" -> "966"
        "QA" -> "974"
        "KW" -> "965"
        "GH" -> "233"
        "TZ" -> "255"
        "UG" -> "256"
        "ET" -> "251"
        "NP" -> "977"
        "LK" -> "94"
        "MM" -> "95"
        "KH" -> "855"
        "LA" -> "856"
        "MN" -> "976"
        "KZ" -> "7"
        "UZ" -> "998"
        "GE" -> "995"
        "AM" -> "374"
        "AZ" -> "994"
        "CY" -> "357"
        "LU" -> "352"
        "HR" -> "385"
        "RS" -> "381"
        "BG" -> "359"
        "RO" -> "40"
        "SI" -> "386"
        "SK" -> "421"
        "LT" -> "370"
        "LV" -> "371"
        "EE" -> "372"
        "IS" -> "354"
        "MT" -> "356"
        "AL" -> "355"
        "BA" -> "387"
        "MK" -> "389"
        "MD" -> "373"
        "BY" -> "375"
        "IR" -> "98"
        "IQ" -> "964"
        "JO" -> "962"
        "LB" -> "961"
        "SY" -> "963"
        "YE" -> "967"
        "OM" -> "968"
        "AF" -> "93"
        "PK" -> "92"
        "BT" -> "975"
        "MV" -> "960"
        "FJ" -> "679"
        "PG" -> "675"
        "WS" -> "685"
        "TO" -> "676"
        "VU" -> "678"
        "NC" -> "687"
        "PF" -> "689"
        "CK" -> "682"
        "SB" -> "677"
        "VU" -> "678"
        else -> null
    }

    /**
     * Last ten digits of an E.164 number.
     *
     * Used as a matching key for contacts, because a number stored locally may be
     * national while the incoming call is international.
     */
    fun lastDigits(e164: String, count: Int = 10): String = digitsOf(e164).takeLast(count)

    /**
     * True when two numbers plausably refer to the same subscriber.
     *
     * Exact E.164 equality wins. Otherwise the last [MIN_MATCH_DIGITS] digits are
     * compared, which is the only reliable rule across countries.
     */
    fun matches(a: String, b: String, minMatchDigits: Int = 7): Boolean {
        if (a == b) return true
        val da = digitsOf(a)
        val db = digitsOf(b)
        if (da.length < minMatchDigits || db.length < minMatchDigits) return false
        return da.takeLast(minMatchDigits) == db.takeLast(minMatchDigits)
    }
}

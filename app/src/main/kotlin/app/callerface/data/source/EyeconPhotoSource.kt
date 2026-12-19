package app.callerface.data.source

import app.callerface.core.model.CallerIdentity
import app.callerface.core.model.LookupOutcome
import app.callerface.core.model.LookupSource
import app.callerface.core.model.LookupSourceId
import app.callerface.core.model.NameSource
import app.callerface.core.model.SourceTrust
import app.callerface.data.photo.PhotoStore
import app.callerface.data.remote.HttpGateway
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fetches the caller's photo, the way Eyecon's own app does.
 *
 * The app's endpoint:
 *
 * ```
 * GET https://api.eyecon-app.com/app/pic
 *     ?cli=<e164 digits>
 *     &is_callerid=true
 *     &size=big
 *     &type=0
 *     &cancelfresh=0
 *     &cv=<app version>
 * ```
 *
 * with the same `e-auth` header family the name lookup uses. The response is an
 * image, not JSON, so it is fetched separately from the name lookup and written
 * to the photo store.
 *
 * This is the "icon" half of Eyecon: the picture that lets you recognise a
 * caller before you pick up.
 */
@Singleton
class EyeconPhotoSource @Inject constructor(
    private val http: HttpGateway,
    private val photoStore: PhotoStore,
    private val cidProvider: suspend () -> String?,
) : LookupSource {

    override val id: LookupSourceId = LookupSourceId.EYECON
    override val displayName: String = "Eyecon photo"
    override val trust: SourceTrust = SourceTrust.COMMUNITY

    override suspend fun isAvailable(): Boolean = !cidProvider().isNullOrBlank()

    override suspend fun lookup(number: String): LookupOutcome {
        val cid = cidProvider()?.trim()
        if (cid.isNullOrBlank()) return LookupOutcome.Failed("No Eyecon client id configured")

        val digits = number.filter { it.isDigit() }
        if (digits.length < 7) return LookupOutcome.NotFound

        val url = buildString {
            append("https://api.eyecon-app.com/app/pic")
            append("?cli=").append(digits)
            append("&is_callerid=true")
            append("&size=big")
            append("&type=0")
            append("&cancelfresh=0")
            append("&cv=").append(CV_VERSION)
        }

        val headers = mapOf(
            "Accept" to "image/*",
            "e-auth-v" to "e1",
            "e-auth" to cid,
            "e-auth-c" to authChecksum(cid),
            "e-auth-k" to AUTH_KEY,
        )

        return when (
            val raw = http.getBytes(url, headers = headers, maxBytes = 4 * 1024 * 1024)
        ) {
            is HttpGateway.BinaryResult.Failure -> LookupOutcome.Failed(raw.reason, raw.cause)
            is HttpGateway.BinaryResult.Success -> {
                val bytes = raw.body
                // The service answers with a small error document when it has no
                // picture. That is not a photo.
                if (!looksLikeImage(bytes)) return LookupOutcome.NotFound

                val name = photoStore.save(bytes)
                    ?: return LookupOutcome.Failed("The downloaded photo could not be stored")

                LookupOutcome.Found(
                    CallerIdentity(
                        number = number,
                        localPhotoPath = photoStore.file(name).absolutePath,
                        nameSource = NameSource.PHOTO_ONLY,
                        source = LookupSourceId.EYECON,
                    ),
                )
            }
        }
    }

    /** True when the bytes start with a JPEG or PNG signature. */
    internal fun looksLikeImage(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        // JPEG: FF D8 FF
        if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()) {
            return true
        }
        // PNG: 89 50 4E 47
        if (bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        ) {
            return true
        }
        return false
    }

    /** The same checksum the app computes for its name lookup. */
    private fun authChecksum(cid: String): String {
        var total = 0
        for (segment in cid.split('-')) {
            if (segment.isEmpty()) continue
            val ch = segment[0]
            when {
                ch in '0'..'9' -> total += ch - '0'
                ch in 'a'..'f' -> total += 10 + (ch - 'a')
                ch in 'A'..'F' -> total += 10 + (ch - 'A')
            }
        }
        return total.toString()
    }

    private companion object {
        const val AUTH_KEY = "PgdtSBeR0MumR7fO"
        const val CV_VERSION = "vc_785_vn_4.2026.08.27.2228_a"
    }
}

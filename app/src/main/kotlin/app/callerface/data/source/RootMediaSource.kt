package app.callerface.data.source

import app.callerface.core.model.CallerIdentity
import app.callerface.core.model.LookupOutcome
import app.callerface.core.model.LookupSource
import app.callerface.core.model.LookupSourceId
import app.callerface.core.model.NameSource
import app.callerface.core.model.SourceTrust
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads profile photos straight off the device.
 *
 * On a rooted phone the messenger apps' media directories are readable. WhatsApp
 * keeps profile pictures in a folder named after the contact's phone number, so a
 * lookup can find a photo for a number that is not in the user's contacts and that
 * no directory service knows about.
 *
 * This is the one lookup path that needs no network, no key and no third party
 * service, and it is the strongest reason to build this app on a rooted device.
 *
 * The source degrades quietly: when there is no root, no permission, or the folder
 * layout has changed, it simply reports that it is unavailable.
 */
@Singleton
class RootMediaSource @Inject constructor() : LookupSource {

    override val id: LookupSourceId = LookupSourceId.ROOT_WHATSAPP
    override val displayName: String = "Device media (root)"
    override val trust: SourceTrust = SourceTrust.COMMUNITY

    private var rootAvailable: Boolean? = null

    override suspend fun isAvailable(): Boolean {
        rootAvailable?.let { return it }
        val ok = hasRoot()
        rootAvailable = ok
        return ok
    }

    override suspend fun lookup(number: String): LookupOutcome {
        if (!isAvailable()) return LookupOutcome.Failed("No root access")

        val digits = number.filter { it.isDigit() }
        if (digits.length < 7) return LookupOutcome.NotFound

        val candidates = photoCandidates(digits)
        val hit = withContext(Dispatchers.IO) {
            candidates.firstNotNullOfOrNull { dir -> findPhoto(dir) }
        } ?: return LookupOutcome.NotFound

        return LookupOutcome.Found(
            CallerIdentity(
                number = number,
                localPhotoPath = hit.absolutePath,
                nameSource = NameSource.PHOTO_ONLY,
                source = LookupSourceId.ROOT_WHATSAPP,
            ),
        )
    }

    /**
     * The directories a messenger app may keep profile pictures in.
     *
     * Several layouts are listed because apps change them between versions and
     * forks keep their own.
     */
    private fun photoCandidates(digits: String): List<File> {
        val base = listOf(
            "/data/data/com.whatsapp/media/Profile Pictures",
            "/data/user/0/com.whatsapp/media/Profile Pictures",
            "/data/media/com.whatsapp/Profile Pictures",
            "/sdcard/Android/media/com.whatsapp/Profile Pictures",
            "/data/data/com.whatsapp/media/profile pictures",
        )
        val suffix = digits.takeLast(9)
        return base.flatMap { dir ->
            listOf(
                File(dir, "$digits.jpg"),
                File(dir, "$digits.jpeg"),
                File(dir, "$digits.png"),
                File(dir, "$suffix.jpg"),
                File(dir, "$suffix.jpeg"),
                File(dir, "$suffix.png"),
            )
        }
    }

    /** The newest readable image inside a directory, if any. */
    private fun findPhoto(dir: File): File? {
        if (!dir.isDirectory) return null
        val best = dir.listFiles { f -> f.isFile && f.length() > 0 }?.maxByOrNull { it.lastModified() }
        return best?.takeIf { it.canRead() }
    }

    /**
     * Checks for a usable root without throwing.
     *
     * This shells out, so it runs on the IO dispatcher and is bounded by a timeout.
     * A device that shows a `su` prompt, or a `su` binary that hangs, must not be
     * able to stall the caller card.
     */
    private suspend fun hasRoot(): Boolean = withContext(Dispatchers.IO) {
        withTimeoutOrNull(ROOT_PROBE_TIMEOUT_MILLIS) {
            try {
                val process = ProcessBuilder("su", "-c", "id")
                    .redirectErrorStream(true)
                    .start()
                val output = process.inputStream.bufferedReader().use { it.readText() }
                process.waitFor(ROOT_PROBE_TIMEOUT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)
                output.contains("uid=0")
            } catch (e: Exception) {
                false
            }
        } ?: false
    }

    private companion object {
        const val ROOT_PROBE_TIMEOUT_MILLIS = 3_000L
    }
}

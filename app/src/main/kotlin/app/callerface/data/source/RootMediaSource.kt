package app.callerface.data.source

import android.content.Context
import app.callerface.core.root.MessengerProfileResolver
import app.callerface.core.root.RootShell
import app.callerface.core.model.CallerIdentity
import app.callerface.core.model.LookupOutcome
import app.callerface.core.model.LookupSource
import app.callerface.core.model.LookupSourceId
import app.callerface.core.model.NameSource
import app.callerface.core.model.SourceTrust
import app.callerface.data.photo.PhotoStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Finds profile pictures straight off the device.
 *
 * On a rooted phone the messenger apps' media directories are readable. That
 * makes this the only lookup path that produces a photo for a number that no
 * directory service knows about, and it needs no network at all.
 *
 * Every messenger stores pictures differently, so each one gets a resolver:
 *
 *  - **WhatsApp** stores pictures named after the number, and newer versions key
 *    them by a row id that only the contacts database can map back.
 *  - **Telegram** points at the public image cache from its account database.
 *  - **Signal** keeps its pictures in the app's private media directory.
 *  - **Viber** keeps them under its own media folder.
 *
 * The source degrades quietly: no root, no permission, or a folder layout that
 * has changed, and it simply reports that it has nothing.
 */
@Singleton
class RootMediaSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val shell: RootShell,
    private val photoStore: PhotoStore,
) : LookupSource {

    override val id: LookupSourceId = LookupSourceId.ROOT_WHATSAPP
    override val displayName: String = "Device media"
    override val trust: SourceTrust = SourceTrust.COMMUNITY

    private var rootAvailable: Boolean? = null

    /** The resolvers, in the order they are tried. */
    private val resolvers: List<MessengerProfileResolver> by lazy {
        val cache = File(context.cacheDir, "rootmedia")
        listOf(
            WhatsAppProfileResolver(shell, cache),
            TelegramProfileResolver(shell, cache),
            SimpleFolderProfileResolver(
                appName = "Signal",
                shell = shell,
                directories = listOf(
                    "/data/data/org.thoughtcrime.securesms/media",
                    "/data/user/0/org.thoughtcrime.securesms/media",
                ),
                photoDirectory = "profile",
            ),
            SimpleFolderProfileResolver(
                appName = "Viber",
                shell = shell,
                directories = listOf(
                    "/data/data/com.viber.voip/media",
                    "/data/user/0/com.viber.voip/media",
                ),
                photoDirectory = "Profile Pictures",
            ),
        )
    }

    override suspend fun isAvailable(): Boolean {
        rootAvailable?.let { return it }
        val ok = shell.isRooted()
        rootAvailable = ok
        return ok
    }

    override suspend fun lookup(number: String): LookupOutcome {
        if (!isAvailable()) return LookupOutcome.Failed("No root access")

        val digits = number.filter { it.isDigit() }
        if (digits.length < 7) return LookupOutcome.NotFound

        val path = findPhoto(digits) ?: return LookupOutcome.NotFound

        // The photo lives in another app's private directory. It is copied into
        // the app's own storage so the image loader can read it later.
        val stored = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = File(path).takeIf { it.canRead() }?.readBytes()
                    ?: return@runCatching null
                photoStore.save(bytes)
            }.getOrNull()
        } ?: return LookupOutcome.Failed("The profile photo could not be read")

        return LookupOutcome.Found(
            CallerIdentity(
                number = number,
                localPhotoPath = photoStore.file(stored).absolutePath,
                nameSource = NameSource.PHOTO_ONLY,
                source = LookupSourceId.ROOT_WHATSAPP,
            ),
        )
    }

    /** Asks each resolver in turn until one has a picture. */
    private suspend fun findPhoto(digits: String): String? {
        for (resolver in resolvers) {
            val found = runCatching { resolver.findPhoto("+$digits") }.getOrNull()
            if (found != null) return found
        }
        return null
    }

    /**
     * Finds a picture in a folder, by trying the file names a number produces.
     *
     * Used by messengers that keep pictures under a predictable name.
     */
    class SimpleFolderProfileResolver(
        override val appName: String,
        private val shell: app.callerface.core.root.RootShell,
        private val directories: List<String>,
        private val photoDirectory: String,
    ) : MessengerProfileResolver {

        override suspend fun findPhoto(number: String): String? {
            val digits = number.filter { it.isDigit() }
            if (digits.length < 7) return null

            for (base in directories) {
                val dir = "$base/$photoDirectory"
                if (!shell.isDirectory(dir)) continue
                for (name in names(digits)) {
                    val path = "$dir/$name"
                    if (shell.exists(path)) return path
                }
            }
            return null
        }

        /** The file names a number may be stored under. */
        fun names(digits: String): List<String> {
            val result = mutableListOf<String>()
            result.add("$digits.jpg")
            result.add("$digits.jpeg")
            result.add("$digits.png")
            // The national form, which is the number without its country code.
            for (length in listOf(10, 9, 8)) {
                if (digits.length > length) {
                    val national = digits.takeLast(length)
                    result.add("$national.jpg")
                    result.add("$national.jpeg")
                }
            }
            return result
        }
    }
}

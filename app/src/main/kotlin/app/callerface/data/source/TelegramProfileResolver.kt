package app.callerface.data.source

import android.database.sqlite.SQLiteDatabase
import app.callerface.core.root.MessengerProfileResolver
import app.callerface.core.root.RootShell
import java.io.File

/**
 * Finds Telegram profile pictures on a rooted device.
 *
 * Telegram keeps its cache in the app's private storage and points at the
 * public image folder from the database, so the lookup is:
 *
 *  1. copy `tg.db` out with root,
 *  2. read the `users` table for the row whose phone matches,
 *  3. take the `photo` column, which is a file name in the public Telegram
 *     images folder.
 *
 * Telegram's phone column is stored with a country code and an index, for
 * example `8613800000000`, so the number is matched on its last digits.
 */
class TelegramProfileResolver(
    private val shell: RootShell,
    private val cacheDir: File,
    private val clock: () -> Long = System::currentTimeMillis,
) : MessengerProfileResolver {

    override val appName: String = "Telegram"

    override suspend fun findPhoto(number: String): String? {
        val digits = number.filter { it.isDigit() }
        if (digits.length < 7) return null

        val db = cachedDatabase() ?: return null

        return try {
            val open = SQLiteDatabase.openDatabase(
                db.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY,
            )
            try {
                queryForPhoto(open, digits)
            } finally {
                open.close()
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Finds the photo file name for a number.
     *
     * Telegram's schema is stable enough to query directly, but the columns are
     * still discovered at runtime so a schema change does not crash the lookup.
     */
    private suspend fun queryForPhoto(db: SQLiteDatabase, digits: String): String? {
        val columns = try {
            db.rawQuery("PRAGMA table_info(users)", null).use { cursor ->
                val result = mutableListOf<String>()
                while (cursor.moveToNext()) {
                    result.add(cursor.getString(cursor.getColumnIndexOrThrow("name")))
                }
                result
            }
        } catch (e: Exception) {
            return null
        }

        val phoneColumn = columns.firstOrNull { it == "phone" } ?: return null
        val photoColumn = columns.firstOrNull { it == "photo" } ?: return null

        // The stored phone has no country code, so the number is matched on its
        // trailing digits.
        val suffixes = suffixCandidates(digits)
        for (suffix in suffixes) {
            val sql = "SELECT $photoColumn FROM users WHERE $phoneColumn LIKE ? LIMIT 5"
            db.rawQuery(sql, arrayOf("%$suffix")).use { cursor ->
                while (cursor.moveToNext()) {
                    val value = cursor.getString(0)
                    if (value.isNullOrBlank()) continue
                    for (candidate in expandPhotoPath(value)) {
                        if (shell.exists(candidate)) return candidate
                    }
                }
            }
        }
        return null
    }

    /**
     * The trailing digit sequences a stored phone number could end with.
     *
     * Telegram stores the phone without a country code, so a number can match on
     * any number of its trailing digits.
     */
    fun suffixCandidates(digits: String): List<String> {
        val result = mutableListOf<String>()
        for (length in minOf(digits.length, 11) downTo 7) {
            result.add(digits.takeLast(length))
        }
        return result
    }

    /**
     * Turns a stored file name into candidate paths.
     *
     * The value is normally a bare file name in the public Telegram images
     * folder, but it can also be a full path.
     */
    fun expandPhotoPath(value: String): List<String> {
        val candidates = linkedSetOf<String>()
        if (value.startsWith("/")) {
            candidates.add(value)
        } else {
            for (dir in IMAGE_DIRS) {
                candidates.add("$dir/$value")
            }
        }
        return candidates.toList()
    }

    /** Copies the account database out of the app's private storage, cached. */
    private suspend fun cachedDatabase(): File? {
        val target = File(cacheDir, "tg.db")
        val age = clock() - target.lastModified()
        if (target.isFile && age < DATABASE_CACHE_MILLIS) return target

        for (source in DATABASE_PATHS) {
            if (!shell.exists(source)) continue
            if (shell.copyToReadable(source, target)) return target
        }
        return null
    }

    private companion object {
        /** Where Telegram keeps its public image cache. */
        val IMAGE_DIRS = listOf(
            "/storage/emulated/0/Telegram/Telegram Images",
            "/sdcard/Telegram/Telegram Images",
            "/data/data/org.telegram.messenger/cache",
        )

        /** Where the account database lives across versions. */
        val DATABASE_PATHS = listOf(
            "/data/data/org.telegram.messenger/databases/tg.db",
            "/data/user/0/org.telegram.messenger/databases/tg.db",
        )

        /** How long a copied database stays valid. */
        const val DATABASE_CACHE_MILLIS = 30 * 60 * 1000L
    }
}

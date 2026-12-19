package app.callerface.data.source

import android.database.sqlite.SQLiteDatabase
import app.callerface.core.root.MessengerProfileResolver
import app.callerface.core.root.RootShell
import java.io.File

/**
 * Finds WhatsApp profile pictures on a rooted device.
 *
 * Two strategies, tried in order:
 *
 *  1. **The media folder.** WhatsApp has kept profile pictures as
 *     `<country code><number>.jpg` under a `Profile Pictures` directory for
 *     years. The file name is the number, so a lookup is a file existence check.
 *
 *  2. **The contacts database.** Newer versions key the picture by a row id, so
 *     the picture file name does not contain the number. `wa.db` maps the row to
 *     the number, so the database is copied out with root, read with the
 *     platform SQLite reader, and the picture path is taken from the row.
 *
 * The database copy is cached, because copying it on every lookup would be slow
 * and would thrash the device's storage.
 */
class WhatsAppProfileResolver(
    private val shell: RootShell,
    private val cacheDir: File,
    private val clock: () -> Long = System::currentTimeMillis,
) : MessengerProfileResolver {

    override val appName: String = "WhatsApp"

    override suspend fun findPhoto(number: String): String? {
        val digits = number.filter { it.isDigit() }
        if (digits.length < 7) return null

        findInMediaFolder(digits)?.let { return it }
        return findInDatabase(digits)
    }

    /**
     * Looks for a picture named after the number.
     *
     * The candidate list covers the country code being part of the file name and
     * the number being stored with a leading zero.
     */
    private suspend fun findInMediaFolder(digits: String): String? {
        for (dir in MEDIA_DIRS) {
            if (!shell.isDirectory(dir)) continue
            for (name in candidateNames(digits)) {
                val path = "$dir/$name"
                if (shell.exists(path)) return path
            }
        }
        return null
    }

    /**
     * The file names WhatsApp may have used for a number.
     *
     * The number can appear on its own, with the country code dropped, or with
     * the country code kept. The country code dropped form is why the trailing
     * ten digits are tried as well: that is a national number in most countries.
     */
    fun candidateNames(digits: String): List<String> {
        val names = linkedSetOf<String>()
        names.add("$digits.jpg")
        names.add("$digits.jpeg")
        names.add("$digits.png")
        // The national form, which is the number without its country code.
        for (length in listOf(10, 9, 8)) {
            if (digits.length > length) {
                val national = digits.takeLast(length)
                names.add("$national.jpg")
                names.add("$national.jpeg")
            }
        }
        return names.toList()
    }

    /**
     * Reads the contacts database to find the picture row for a number.
     *
     * The database is copied with root and then read with the platform SQLite
     * reader, so the device does not need a `sqlite3` binary.
     */
    private suspend fun findInDatabase(digits: String): String? {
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
     * Queries the contacts tables for a photo path.
     *
     * The schema differs between WhatsApp versions, so the tables and columns are
     * discovered at runtime rather than assumed.
     */
    private suspend fun queryForPhoto(db: SQLiteDatabase, digits: String): String? {
        val tables = db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type='table'",
            null,
        ).use { cursor ->
            val result = mutableListOf<String>()
            while (cursor.moveToNext()) result.add(cursor.getString(0))
            result
        }

        val candidates = tables.filter { it in CANDIDATE_TABLES }
        for (table in candidates) {
            val columns = columnsOf(db, table) ?: continue
            val numberColumn = columns.firstOrNull { it in NUMBER_COLUMNS } ?: continue
            val photoColumn = columns.firstOrNull { it in PHOTO_COLUMNS } ?: continue

            val sql = "SELECT $photoColumn FROM $table WHERE $numberColumn LIKE ? LIMIT 5"
            db.rawQuery(sql, arrayOf("%$digits%")).use { cursor ->
                while (cursor.moveToNext()) {
                    val value = cursor.getString(0)
                    if (value.isNullOrBlank()) continue
                    // The value is often a bare file name, sometimes a full path.
                    for (candidate in expandPhotoPath(value)) {
                        if (shell.exists(candidate)) return candidate
                    }
                }
            }
        }
        return null
    }

    /** The column names of a table, or null when the table cannot be read. */
    private fun columnsOf(db: SQLiteDatabase, table: String): List<String>? = try {
        db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            val result = mutableListOf<String>()
            while (cursor.moveToNext()) {
                result.add(cursor.getString(cursor.getColumnIndexOrThrow("name")))
            }
            result
        }
    } catch (e: Exception) {
        null
    }

    /**
     * Turns a database value into candidate paths.
     *
     * WhatsApp stores either an absolute path or a file name that lives under one
     * of the media directories.
     */
    fun expandPhotoPath(value: String): List<String> {
        val candidates = linkedSetOf<String>()
        if (value.startsWith("/")) {
            candidates.add(value)
        } else {
            for (dir in MEDIA_DIRS) {
                candidates.add("$dir/$value")
            }
        }
        return candidates.toList()
    }

    /**
     * Copies the contacts database out of the app's private storage.
     *
     * The copy is cached for a while, because copying a database on every lookup
     * would be slow and would hammer the storage.
     */
    private suspend fun cachedDatabase(): File? {
        val target = File(cacheDir, "wa.db")
        val age = clock() - target.lastModified()
        if (target.isFile && age < DATABASE_CACHE_MILLIS) return target

        for (source in DATABASE_PATHS) {
            if (!shell.exists(source)) continue
            if (shell.copyToReadable(source, target)) return target
        }
        return null
    }

    private companion object {
        /** Where WhatsApp keeps its profile pictures across versions. */
        val MEDIA_DIRS = listOf(
            "/data/data/com.whatsapp/media/Profile Pictures",
            "/data/user/0/com.whatsapp/media/Profile Pictures",
            "/data/media/com.whatsapp/Profile Pictures",
            "/sdcard/Android/media/com.whatsapp/Profile Pictures",
            "/storage/emulated/0/Android/media/com.whatsapp/Profile Pictures",
            "/data/data/com.whatsapp/media/profile pictures",
        )

        /** Where the contacts database lives across versions. */
        val DATABASE_PATHS = listOf(
            "/data/data/com.whatsapp/databases/wa.db",
            "/data/user/0/com.whatsapp/databases/wa.db",
        )

        /** The tables that can hold a contact row. */
        val CANDIDATE_TABLES = listOf("wa_contacts", "contacts", "wa_contacts_v2")

        /** Columns that can hold the phone number. */
        val NUMBER_COLUMNS = listOf("jid", "number", "phone_number", "msisdn")

        /** Columns that can hold the photo path. */
        val PHOTO_COLUMNS = listOf("photo", "photo_path", "profile_photo", "avatar", "picture")

        /** How long a copied database stays valid. */
        const val DATABASE_CACHE_MILLIS = 30 * 60 * 1000L
    }
}

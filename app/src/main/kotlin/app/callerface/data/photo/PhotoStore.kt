package app.callerface.data.photo

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stores fetched caller photos on disk.
 *
 * Photos live as small square JPEGs in the app's private directory. The database
 * only holds the file name, so the cache can be pruned or wiped without touching
 * the lookup rows.
 *
 * The photo is centre cropped and scaled down, because a caller's face is all
 * that matters and the full image can be megabytes.
 */
@Singleton
class PhotoStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    private val dir: File
        get() = File(context.filesDir, "photos").apply { if (!exists()) mkdirs() }

    /** The file a photo name refers to. */
    fun file(name: String): File = File(dir, name)

    /** True when a photo with this name exists. */
    fun exists(name: String): Boolean = name.isNotEmpty() && file(name).isFile

    /**
     * Saves a downloaded image, cropping it to a square and scaling it down.
     *
     * @return the stored file name, or null when the bytes were not an image.
     */
    suspend fun save(bytes: ByteArray): String? = withContext(Dispatchers.IO) {
        val bitmap = runCatching {
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull() ?: return@withContext null

        try {
            val cropped = squareCrop(bitmap)
            val scaled = if (cropped.width > SIZE) {
                android.graphics.Bitmap.createScaledBitmap(cropped, SIZE, SIZE, true)
            } else {
                cropped
            }
            val name = "${System.nanoTime()}.jpg"
            file(name).outputStream().use { out ->
                scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, out)
            }
            name
        } catch (e: Exception) {
            null
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    /** Removes a stored photo. */
    suspend fun delete(name: String) = withContext(Dispatchers.IO) {
        if (name.isNotEmpty()) file(name).delete()
    }

    /** Total size of the photo cache in bytes. */
    suspend fun sizeBytes(): Long = withContext(Dispatchers.IO) {
        dir.listFiles()?.sumOf { it.length() } ?: 0L
    }

    /** Removes every stored photo. */
    suspend fun clear() = withContext(Dispatchers.IO) {
        dir.listFiles()?.forEach { it.delete() }
    }

    /** Centre crops a bitmap to a square. */
    private fun squareCrop(src: android.graphics.Bitmap): android.graphics.Bitmap {
        val side = minOf(src.width, src.height)
        val left = (src.width - side) / 2
        val top = (src.height - side) / 2
        return android.graphics.Bitmap.createBitmap(src, left, top, side, side)
    }

    private companion object {
        /** The stored edge length in pixels. */
        const val SIZE = 512
    }
}

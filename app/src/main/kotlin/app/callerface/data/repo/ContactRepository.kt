package app.callerface.data.repo

import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import app.callerface.core.util.PhoneNumbers
import app.callerface.data.db.ContactDao
import app.callerface.data.db.ContactEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The app's own contact store.
 *
 * Contacts are mirrored into the local database on first run so that the call
 * screening service can check "is this a contact" without holding the contacts
 * permission at screening time and without a slow provider query on every call.
 */
@Singleton
class ContactRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val contactDao: ContactDao,
) {

    fun observeAll(): Flow<List<ContactEntity>> = contactDao.observeAll()

    fun observeFavorites(): Flow<List<ContactEntity>> = contactDao.observeFavorites()

    fun observeCount(): Flow<Int> = contactDao.observeCount()

    suspend fun get(number: String): ContactEntity? = contactDao.get(number)

    suspend fun setFavorite(number: String, favorite: Boolean) =
        contactDao.setFavorite(number, favorite)

    suspend fun setBlocked(number: String, blocked: Boolean) =
        contactDao.setBlocked(number, blocked)

    /**
     * Mirrors the system contacts into the local store.
     *
     * @param region the user's region, used to turn national numbers into E.164.
     * @return the result, which says whether the contacts permission was the
     *   reason nothing was synced.
     */
    suspend fun syncFromSystem(region: String): SyncResult = withContext(Dispatchers.IO) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.READ_CONTACTS,
        ) == PackageManager.PERMISSION_GRANTED

        if (!granted) {
            return@withContext SyncResult(0, permissionDenied = true)
        }

        var count = 0
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.PHOTO_URI,
        )

        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                null,
            )?.use { cursor ->
                val numberIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val nameIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val photoIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.PHOTO_URI)

                while (cursor.moveToNext()) {
                    val rawNumber = cursor.getString(numberIndex) ?: continue
                    val e164 = PhoneNumbers.toE164(rawNumber, region)
                    if (e164.isEmpty()) continue

                    val name = cursor.getString(nameIndex)
                    val photo = cursor.getString(photoIndex)

                    contactDao.upsert(
                        ContactEntity(
                            number = e164,
                            displayName = name,
                            photoUri = photo,
                            avatarSeed = e164.hashCode(),
                        ),
                    )
                    count++
                }
            }
        } catch (e: SecurityException) {
            return@withContext SyncResult(0, permissionDenied = true)
        } catch (e: Exception) {
            return@withContext SyncResult(0, failed = true)
        }
        SyncResult(count)
    }
}

/** The outcome of a contact sync. */
data class SyncResult(
    val count: Int,
    val permissionDenied: Boolean = false,
    val failed: Boolean = false,
)

package app.callerface.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import app.callerface.core.model.CallerIdentity
import app.callerface.core.model.LookupSourceId
import app.callerface.core.model.NameSource
import app.callerface.core.model.SpamVerdict
import kotlinx.coroutines.flow.Flow

/** A cached lookup result for one number. */
@Entity(tableName = "caller_cache")
data class CallerCacheEntity(
    @PrimaryKey val number: String,
    val displayName: String?,
    val nameSource: NameSource,
    val photoUrl: String?,
    val localPhotoPath: String?,
    val spamVerdict: SpamVerdict,
    val spamScore: Int,
    val reportCount: Int,
    val carrier: String?,
    val location: String?,
    val category: String?,
    val isVerified: Boolean,
    val businessId: String?,
    val source: LookupSourceId,
    val fetchedAt: Long,
)

/** A number the user blocked by hand, or a rule that matched. */
@Entity(tableName = "block_rules")
data class BlockRuleEntity(
    @PrimaryKey val number: String,
    val label: String?,
    val reason: String?,
    val isRegex: Boolean = false,
    val createdAt: Long,
    val hitCount: Int = 0,
)

/** A record of a call that came in, used for the history screen and for blocking repeats. */
@Entity(tableName = "call_events")
data class CallEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val number: String,
    val startedAt: Long,
    val durationMillis: Long = 0,
    val wasBlocked: Boolean = false,
    val wasMissed: Boolean = false,
    val resolvedName: String? = null,
    val verdict: SpamVerdict = SpamVerdict.UNKNOWN,
)

/** A user owned contact that the app enriches and displays with an avatar. */
@Entity(tableName = "contacts")
data class ContactEntity(
    @PrimaryKey val number: String,
    val displayName: String?,
    val photoUri: String?,
    val photoPath: String? = null,
    val avatarSeed: Int = 0,
    val isFavorite: Boolean = false,
    val isBlocked: Boolean = false,
    val lastSeenAt: Long = 0,
    val timesSeen: Int = 0,
)

@Dao
interface CallerCacheDao {

    @Query("SELECT * FROM caller_cache WHERE number = :number LIMIT 1")
    suspend fun get(number: String): CallerCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CallerCacheEntity)

    @Query("DELETE FROM caller_cache WHERE fetchedAt < :before")
    suspend fun prune(before: Long): Int

    @Query("SELECT COUNT(*) FROM caller_cache")
    suspend fun count(): Int
}

@Dao
interface BlockRuleDao {

    @Query("SELECT * FROM block_rules WHERE number = :number LIMIT 1")
    suspend fun get(number: String): BlockRuleEntity?

    @Query("SELECT * FROM block_rules")
    fun observeAll(): Flow<List<BlockRuleEntity>>

    @Query("SELECT * FROM block_rules WHERE isRegex = 0")
    suspend fun allExact(): List<BlockRuleEntity>

    @Query("SELECT * FROM block_rules WHERE isRegex = 1")
    suspend fun allRegex(): List<BlockRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: BlockRuleEntity)

    @Query("UPDATE block_rules SET hitCount = hitCount + 1 WHERE number = :number")
    suspend fun recordHit(number: String)

    @Query("DELETE FROM block_rules WHERE number = :number")
    suspend fun delete(number: String)

    @Query("SELECT COUNT(*) FROM block_rules")
    fun observeCount(): Flow<Int>
}

@Dao
interface CallEventDao {

    @Insert
    suspend fun insert(entity: CallEventEntity): Long

    @Query("SELECT * FROM call_events ORDER BY startedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int = 200): Flow<List<CallEventEntity>>

    @Query("SELECT * FROM call_events WHERE number = :number ORDER BY startedAt DESC LIMIT 1")
    suspend fun lastFor(number: String): CallEventEntity?

    @Query("SELECT COUNT(*) FROM call_events WHERE number = :number AND startedAt > :since")
    suspend fun countSince(number: String, since: Long): Int

    @Query("UPDATE call_events SET resolvedName = :name, verdict = :verdict WHERE id = :id")
    suspend fun attachIdentity(id: Long, name: String?, verdict: SpamVerdict)

    @Query("DELETE FROM call_events WHERE startedAt < :before")
    suspend fun prune(before: Long): Int
}

@Dao
interface ContactDao {

    @Query("SELECT * FROM contacts WHERE number = :number LIMIT 1")
    suspend fun get(number: String): ContactEntity?

    @Query("SELECT * FROM contacts WHERE number = :number LIMIT 1")
    fun observe(number: String): Flow<ContactEntity?>

    @Query("SELECT * FROM contacts ORDER BY displayName COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<ContactEntity>>

    @Query("SELECT * FROM contacts WHERE isFavorite = 1 ORDER BY displayName COLLATE NOCASE ASC")
    fun observeFavorites(): Flow<List<ContactEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: ContactEntity)

    @Query("UPDATE contacts SET isFavorite = :favorite WHERE number = :number")
    suspend fun setFavorite(number: String, favorite: Boolean)

    @Query("UPDATE contacts SET isBlocked = :blocked WHERE number = :number")
    suspend fun setBlocked(number: String, blocked: Boolean)

    @Query("UPDATE contacts SET lastSeenAt = :at, timesSeen = timesSeen + 1 WHERE number = :number")
    suspend fun touch(number: String, at: Long)

    @Query("SELECT COUNT(*) FROM contacts")
    fun observeCount(): Flow<Int>

    /**
     * True when a contact exists whose number ends with the same last digits.
     *
     * A contact stored nationally (`0152 1234567`) must still match an incoming
     * international call (`+49 152 1234567`), so the last ten digits are compared.
     */
    @Query("SELECT COUNT(*) FROM contacts WHERE REPLACE(number, ' ', '') LIKE '%' || :suffix")
    suspend fun matchesLastDigits(suffix: String): Int
}

/** Room cannot store enums without a converter. */
class Converters {
    @TypeConverter
    fun nameSourceToString(value: NameSource): String = value.name

    @TypeConverter
    fun stringToNameSource(value: String): NameSource =
        runCatching { NameSource.valueOf(value) }.getOrDefault(NameSource.UNKNOWN)

    @TypeConverter
    fun verdictToString(value: SpamVerdict): String = value.name

    @TypeConverter
    fun stringToVerdict(value: String): SpamVerdict =
        runCatching { SpamVerdict.valueOf(value) }.getOrDefault(SpamVerdict.UNKNOWN)

    @TypeConverter
    fun sourceToString(value: LookupSourceId): String = value.name

    @TypeConverter
    fun stringToSource(value: String): LookupSourceId =
        runCatching { LookupSourceId.valueOf(value) }.getOrDefault(LookupSourceId.NONE)
}

@Database(
    entities = [
        CallerCacheEntity::class,
        BlockRuleEntity::class,
        CallEventEntity::class,
        ContactEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class CallerFaceDatabase : RoomDatabase() {
    abstract fun callerCacheDao(): CallerCacheDao
    abstract fun blockRuleDao(): BlockRuleDao
    abstract fun callEventDao(): CallEventDao
    abstract fun contactDao(): ContactDao

    companion object {
        const val NAME = "callerface.db"
    }
}

/** Maps a cached row back into the domain model. */
fun CallerCacheEntity.toIdentity(): CallerIdentity = CallerIdentity(
    number = number,
    displayName = displayName,
    nameSource = nameSource,
    photoUrl = photoUrl,
    localPhotoPath = localPhotoPath,
    spamVerdict = spamVerdict,
    spamScore = spamScore,
    reportCount = reportCount,
    carrier = carrier,
    location = location,
    category = category,
    isVerified = isVerified,
    businessId = businessId,
    source = source,
    fetchedAt = fetchedAt,
)

/** Maps the domain model into a cache row. */
fun CallerIdentity.toCacheEntity(): CallerCacheEntity = CallerCacheEntity(
    number = number,
    displayName = displayName,
    nameSource = nameSource,
    photoUrl = photoUrl,
    localPhotoPath = localPhotoPath,
    spamVerdict = spamVerdict,
    spamScore = spamScore,
    reportCount = reportCount,
    carrier = carrier,
    location = location,
    category = category,
    isVerified = isVerified,
    businessId = businessId,
    source = source,
    fetchedAt = fetchedAt,
)

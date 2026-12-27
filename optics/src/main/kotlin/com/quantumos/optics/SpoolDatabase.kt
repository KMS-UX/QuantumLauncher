package com.quantumos.optics

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "spool_logs")
data class SpoolLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** The picture this frame shows: the film version, or the original until there is one. */
    val uriString: String,
    val timestamp: Long,
    /** With [shutterSpeed] and [aperture], what the camera reported, if [exposureMeasured]. */
    val iso: Int,
    val shutterSpeed: String,
    /** Null unless the unit measured a position at the time. */
    val latitude: Double?,
    val longitude: Double?,
    val heading: Float?,
    val pitch: Float?,
    val filmProfile: String,
    val isDeveloping: Boolean = false,
    val devStartTime: Long = 0L,
    val aperture: String = "",
    /** False for frames from before version 3, whose ISO and shutter are only what the dial said. */
    val exposureMeasured: Boolean = false,
    val positionAccuracy: Float? = null,
    /** The untouched photo. Null for frames from before version 3, which didn't keep one. */
    val originalUri: String? = null,
    val frameNumber: Int = 0
)

@Dao
interface SpoolLogDao {
    @Query("SELECT * FROM spool_logs ORDER BY timestamp DESC, id DESC")
    fun getAllLogs(): Flow<List<SpoolLog>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: SpoolLog): Long

    @Query("SELECT MAX(frameNumber) FROM spool_logs")
    suspend fun highestFrame(): Int?

    /** The film version is in the gallery: the frame shows it from now on. */
    @Query("UPDATE spool_logs SET uriString = :uri, filmProfile = :film WHERE id = :id")
    suspend fun setFilmVersion(id: Long, uri: String, film: String)

    /** A photo held in the app has reached the gallery. */
    @Query("UPDATE spool_logs SET uriString = CASE WHEN uriString = :oldUri THEN :newUri ELSE uriString END, originalUri = CASE WHEN originalUri = :oldUri THEN :newUri ELSE originalUri END WHERE uriString = :oldUri OR originalUri = :oldUri")
    suspend fun movePhoto(oldUri: String, newUri: String)

    @Query("UPDATE spool_logs SET isDeveloping = 0 WHERE id = :id")
    suspend fun completeDevelopment(id: Long)

    @Query("DELETE FROM spool_logs WHERE id = :id")
    suspend fun deleteLogById(id: Long)

    @Query("DELETE FROM spool_logs")
    suspend fun deleteAllLogs()
}

/*
 * Version 2 filled latitude and longitude with a position nothing had measured (Shinjuku, or what the
 * +/- buttons made of it), so every frame loses it here and says it has none. SQLite can't make a
 * column optional in place, hence the new table. Frames also get their number, oldest first.
 */
internal val SPOOL_2_TO_3 = listOf(
    "CREATE TABLE IF NOT EXISTS `spool_logs_new` (" +
        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uriString` TEXT NOT NULL, " +
        "`timestamp` INTEGER NOT NULL, `iso` INTEGER NOT NULL, `shutterSpeed` TEXT NOT NULL, " +
        "`latitude` REAL, `longitude` REAL, `heading` REAL, `pitch` REAL, " +
        "`filmProfile` TEXT NOT NULL, `isDeveloping` INTEGER NOT NULL, `devStartTime` INTEGER NOT NULL, " +
        "`aperture` TEXT NOT NULL, `exposureMeasured` INTEGER NOT NULL, `positionAccuracy` REAL, " +
        "`originalUri` TEXT, `frameNumber` INTEGER NOT NULL)",
    "INSERT INTO `spool_logs_new` (`id`, `uriString`, `timestamp`, `iso`, `shutterSpeed`, `latitude`, " +
        "`longitude`, `heading`, `pitch`, `filmProfile`, `isDeveloping`, `devStartTime`, `aperture`, " +
        "`exposureMeasured`, `positionAccuracy`, `originalUri`, `frameNumber`) " +
        "SELECT a.`id`, a.`uriString`, a.`timestamp`, a.`iso`, a.`shutterSpeed`, NULL, NULL, a.`heading`, " +
        "a.`pitch`, a.`filmProfile`, a.`isDeveloping`, a.`devStartTime`, '', 0, NULL, NULL, " +
        "(SELECT COUNT(*) FROM `spool_logs` b WHERE b.`timestamp` < a.`timestamp` " +
        "OR (b.`timestamp` = a.`timestamp` AND b.`id` <= a.`id`)) FROM `spool_logs` a",
    "DROP TABLE `spool_logs`",
    "ALTER TABLE `spool_logs_new` RENAME TO `spool_logs`",
)

@Database(entities = [SpoolLog::class], version = 3, exportSchema = false)
abstract class SpoolDatabase : RoomDatabase() {
    abstract fun spoolLogDao(): SpoolLogDao

    companion object {
        @Volatile
        private var INSTANCE: SpoolDatabase? = null

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                for (sql in SPOOL_2_TO_3) db.execSQL(sql)
            }
        }

        // No fallbackToDestructiveMigration: it would answer any later change of the table by
        // emptying the Operator's spool. A new version needs its own migration.
        fun getDatabase(context: Context): SpoolDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SpoolDatabase::class.java,
                    "spool_database"
                )
                .addMigrations(MIGRATION_2_3)
                .build()
                .also { INSTANCE = it }
            }
        }
    }
}

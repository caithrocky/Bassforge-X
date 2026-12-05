package com.example.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "speaker_profiles")
data class SpeakerProfileEntity(
    @PrimaryKey val deviceKey: String,
    val deviceName: String,
    val deviceTypeName: String,
    val bassEnabled: Boolean,
    val bassProfileName: String,
    val bassIntensityPercent: Int,
    val enhancedGainDb: Float,
    val normalGainPercent: Int,
    val eqEnabled: Boolean,
    val eqPresetName: String,
    val eqBandModeName: String,
    val eqGainsCsv: String,
    val limiterEnabled: Boolean,
    val limiterCeilingDb: Float,
    val compressionRatio: Float,
    val bassEnergyLimitRatio: Float,
    val dcOffsetFilterEnabled: Boolean,
    val autoGainRecovery: Boolean,
    val overloadWarningEnabled: Boolean,
    val smartBassAdaptation: Boolean,
    val smartVocalClarity: Boolean,
    val cinemaMode: Boolean,
    val nightMode: Boolean,
    val safeHighPassHz: Float,
    val lastUsedTimestamp: Long
)

@Entity(tableName = "local_tracks")
data class LocalTrackEntity(
    @PrimaryKey val uriString: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val mimeType: String,
    val dateAdded: Long
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val trackUrisJoined: String,
    val createdAt: Long
)

@Dao
interface SpeakerProfileDao {
    @Query("SELECT * FROM speaker_profiles ORDER BY lastUsedTimestamp DESC")
    fun observeAllProfiles(): Flow<List<SpeakerProfileEntity>>

    @Query("SELECT * FROM speaker_profiles WHERE deviceKey = :key LIMIT 1")
    suspend fun getProfileByKey(key: String): SpeakerProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(entity: SpeakerProfileEntity)

    @Query("DELETE FROM speaker_profiles WHERE deviceKey = :key")
    suspend fun deleteProfile(key: String)

    @Query("DELETE FROM speaker_profiles")
    suspend fun clearAll()
}

@Dao
interface MusicLibraryDao {
    @Query("SELECT * FROM local_tracks ORDER BY dateAdded DESC")
    fun observeAllTracks(): Flow<List<LocalTrackEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTracks(tracks: List<LocalTrackEntity>)

    @Query("DELETE FROM local_tracks WHERE uriString = :uriString")
    suspend fun deleteTrack(uriString: String)

    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun observeAllPlaylists(): Flow<List<PlaylistEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylist(playlist: PlaylistEntity): Long

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)
}

@Database(
    entities = [SpeakerProfileEntity::class, LocalTrackEntity::class, PlaylistEntity::class],
    version = 2,
    exportSchema = false
)
abstract class BassForgeDatabase : RoomDatabase() {
    abstract fun speakerProfileDao(): SpeakerProfileDao
    abstract fun musicLibraryDao(): MusicLibraryDao

    companion object {
        @Volatile
        private var INSTANCE: BassForgeDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    UPDATE speaker_profiles
                    SET safeHighPassHz = CASE
                        WHEN deviceTypeName = 'PHONE_SPEAKER' AND safeHighPassHz >= 100.0 THEN 55.0
                        WHEN deviceTypeName = 'BLUETOOTH_SPEAKER' AND safeHighPassHz >= 50.0 THEN 34.0
                        ELSE safeHighPassHz
                    END,
                    enhancedGainDb = CASE WHEN enhancedGainDb < 4.5 THEN 5.0 ELSE enhancedGainDb END,
                    bassIntensityPercent = CASE WHEN bassIntensityPercent < 70 THEN 75 ELSE bassIntensityPercent END,
                    limiterCeilingDb = -0.4,
                    compressionRatio = CASE WHEN compressionRatio > 2.8 THEN 2.4 ELSE compressionRatio END,
                    bassEnergyLimitRatio = CASE WHEN bassEnergyLimitRatio < 0.78 THEN 0.85 ELSE bassEnergyLimitRatio END
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): BassForgeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    BassForgeDatabase::class.java,
                    "bassforge_x.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

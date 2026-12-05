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
    version = 1,
    exportSchema = false
)
abstract class BassForgeDatabase : RoomDatabase() {
    abstract fun speakerProfileDao(): SpeakerProfileDao
    abstract fun musicLibraryDao(): MusicLibraryDao

    companion object {
        @Volatile
        private var INSTANCE: BassForgeDatabase? = null

        fun getInstance(context: Context): BassForgeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    BassForgeDatabase::class.java,
                    "bassforge_x.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}

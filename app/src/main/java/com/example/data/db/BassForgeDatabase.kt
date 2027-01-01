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
    val volumeBoosterPercent: Int = 100,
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
    val groundShakerMode: Boolean = false,
    val wooferCoreEnabled: Boolean = true,
    val wooferProjectionPercent: Int = 85,
    val selectedCenterHz: Float = 70f,
    val safeHighPassHz: Float,
    val audioSplitEnabled: Boolean = false,
    val lastUsedTimestamp: Long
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

@Database(
    entities = [SpeakerProfileEntity::class],
    version = 8,
    exportSchema = false
)
abstract class BassForgeDatabase : RoomDatabase() {
    abstract fun speakerProfileDao(): SpeakerProfileDao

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

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS local_tracks")
                db.execSQL("DROP TABLE IF EXISTS playlists")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE speaker_profiles ADD COLUMN volumeBoosterPercent INTEGER NOT NULL DEFAULT 100")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE speaker_profiles ADD COLUMN selectedCenterHz REAL NOT NULL DEFAULT 70.0")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE speaker_profiles ADD COLUMN groundShakerMode INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE speaker_profiles ADD COLUMN wooferCoreEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE speaker_profiles ADD COLUMN wooferProjectionPercent INTEGER NOT NULL DEFAULT 85")
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE speaker_profiles ADD COLUMN audioSplitEnabled INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun getInstance(context: Context): BassForgeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    BassForgeDatabase::class.java,
                    "bassforge_x.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

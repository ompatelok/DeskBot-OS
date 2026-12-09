package com.deskbot.os.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        PostureEntity::class,
        SelectedConversation::class,
        AllowedAppEntity::class,
        DiscoveredConversation::class,
        DailySummaryEntity::class,
        AppBlockingRule::class,
        PostureDailyRollupEntity::class,
        WaterReminderEvent::class,
        AppLimitBreakEvent::class,
        OperatorProfileEntity::class,
        ProfileAliasEntity::class,
        AiSessionLogEntity::class,
        PendingOperationEntity::class
    ],
    version = 10,
    exportSchema = false
)
abstract class DeskBotDatabase : RoomDatabase() {
    abstract fun postureDao(): PostureDao
    abstract fun filterDao(): FilterDao
    abstract fun dailySummaryDao(): DailySummaryDao
    abstract fun appBlockingRuleDao(): AppBlockingRuleDao
    abstract fun postureRollupDao(): PostureRollupDao
    abstract fun waterReminderDao(): WaterReminderDao
    abstract fun appLimitBreakEventDao(): AppLimitBreakEventDao
    abstract fun profileDao(): ProfileDao
    abstract fun aiSessionLogDao(): AiSessionLogDao
    abstract fun pendingOperationDao(): PendingOperationDao

    companion object {
        @Volatile private var INSTANCE: DeskBotDatabase? = null

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE posture_logs ADD COLUMN profileId TEXT NOT NULL DEFAULT 'default'")
                db.execSQL("ALTER TABLE posture_logs ADD COLUMN isSample INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE daily_summaries ADD COLUMN profileId TEXT NOT NULL DEFAULT 'default'")
                db.execSQL("ALTER TABLE daily_summaries ADD COLUMN isSample INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE selected_conversations ADD COLUMN profileId TEXT NOT NULL DEFAULT 'default'")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS operator_profiles (
                        profileId TEXT NOT NULL PRIMARY KEY,
                        displayName TEXT NOT NULL,
                        legacyAiUserName TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                val now = System.currentTimeMillis()
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO operator_profiles (profileId, displayName, legacyAiUserName, createdAt, updatedAt)
                    VALUES ('default', 'Om Kasvala', 'Om Kasvala', $now, $now)
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS profile_aliases (
                        alias TEXT NOT NULL PRIMARY KEY,
                        profileId TEXT NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS ai_session_logs (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        deviceId TEXT NOT NULL,
                        sourceRecordId INTEGER NOT NULL,
                        profileId TEXT,
                        operatorName TEXT NOT NULL,
                        eventTimeUtc INTEGER NOT NULL,
                        aiState TEXT NOT NULL,
                        receivedAtUtc INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_ai_session_logs_deviceId_sourceRecordId ON ai_session_logs (deviceId, sourceRecordId)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS pending_operations (
                        operationId TEXT NOT NULL PRIMARY KEY,
                        deviceId TEXT NOT NULL,
                        topic TEXT NOT NULL,
                        payload TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        attemptCount INTEGER NOT NULL,
                        status TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        fun getDatabase(context: Context): DeskBotDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    DeskBotDatabase::class.java,
                    "deskbot_database"
                )
                    .addMigrations(MIGRATION_9_10)
                    .addCallback(object : Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            val now = System.currentTimeMillis()
                            db.execSQL(
                                """
                                INSERT OR IGNORE INTO operator_profiles (profileId, displayName, legacyAiUserName, createdAt, updatedAt)
                                VALUES ('default', 'Om Kasvala', 'Om Kasvala', $now, $now)
                                """.trimIndent()
                            )
                        }
                    })
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}

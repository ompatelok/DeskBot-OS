package com.deskbot.os.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "operator_profiles")
data class OperatorProfileEntity(
    @PrimaryKey val profileId: String,
    val displayName: String,
    val legacyAiUserName: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "profile_aliases")
data class ProfileAliasEntity(
    @PrimaryKey val alias: String,
    val profileId: String
)

@Entity(
    tableName = "ai_session_logs",
    indices = [Index(value = ["deviceId", "sourceRecordId"], unique = true)]
)
data class AiSessionLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val deviceId: String,
    val sourceRecordId: Long,
    val profileId: String?,
    val operatorName: String,
    val eventTimeUtc: Long,
    val aiState: String,
    val receivedAtUtc: Long = System.currentTimeMillis()
)

@Entity(tableName = "pending_operations")
data class PendingOperationEntity(
    @PrimaryKey val operationId: String,
    val deviceId: String,
    val topic: String,
    val payload: String,
    val createdAt: Long = System.currentTimeMillis(),
    val attemptCount: Int = 0,
    val status: String = "PENDING"
)

@Dao
interface ProfileDao {
    @Query("SELECT * FROM operator_profiles ORDER BY createdAt ASC")
    fun getAllProfiles(): Flow<List<OperatorProfileEntity>>

    @Query("SELECT * FROM operator_profiles ORDER BY createdAt ASC")
    suspend fun getAllProfilesSync(): List<OperatorProfileEntity>

    @Query("SELECT * FROM operator_profiles WHERE profileId = :profileId LIMIT 1")
    suspend fun getProfileById(profileId: String): OperatorProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: OperatorProfileEntity)

    @Query("DELETE FROM operator_profiles WHERE profileId = :profileId")
    suspend fun deleteProfile(profileId: String)

    @Query("SELECT * FROM profile_aliases")
    suspend fun getAllAliasesSync(): List<ProfileAliasEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAlias(alias: ProfileAliasEntity)

    @Query("DELETE FROM profile_aliases WHERE profileId = :profileId")
    suspend fun deleteAliasesForProfile(profileId: String)

    @Query(
        "SELECT profileId FROM operator_profiles WHERE LOWER(TRIM(legacyAiUserName)) = LOWER(TRIM(:name)) " +
            "OR LOWER(TRIM(displayName)) = LOWER(TRIM(:name)) LIMIT 1"
    )
    suspend fun findProfileIdByName(name: String): String?

    @Query("SELECT profileId FROM profile_aliases WHERE LOWER(TRIM(alias)) = LOWER(TRIM(:name)) LIMIT 1")
    suspend fun findProfileIdByAlias(name: String): String?
}

@Dao
interface AiSessionLogDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAllIgnore(logs: List<AiSessionLogEntity>): List<Long>

    @Query("SELECT * FROM ai_session_logs WHERE eventTimeUtc >= :sinceUtc ORDER BY eventTimeUtc DESC")
    fun getLogsSince(sinceUtc: Long): Flow<List<AiSessionLogEntity>>

    @Query(
        "SELECT * FROM ai_session_logs WHERE (:profileId IS NULL OR profileId = :profileId) " +
            "AND eventTimeUtc >= :sinceUtc ORDER BY eventTimeUtc DESC"
    )
    fun getLogsForProfileSince(profileId: String?, sinceUtc: Long): Flow<List<AiSessionLogEntity>>

    @Query("DELETE FROM ai_session_logs WHERE eventTimeUtc < :cutoffUtc")
    suspend fun deleteOlderThan(cutoffUtc: Long): Int

    @Query("DELETE FROM ai_session_logs WHERE profileId = :profileId")
    suspend fun deleteForProfile(profileId: String)

    @Query("UPDATE ai_session_logs SET profileId = NULL WHERE profileId = :profileId")
    suspend fun unassignProfile(profileId: String)
}

@Dao
interface PendingOperationDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(op: PendingOperationEntity)

    @Query("SELECT * FROM pending_operations WHERE status = 'PENDING' ORDER BY createdAt ASC")
    suspend fun getPendingSync(): List<PendingOperationEntity>

    @Query("SELECT COUNT(*) FROM pending_operations WHERE status = 'PENDING'")
    fun observePendingCount(): Flow<Int>

    @Query("UPDATE pending_operations SET attemptCount = attemptCount + 1, status = :status WHERE operationId = :operationId")
    suspend fun updateStatus(operationId: String, status: String)

    @Query("DELETE FROM pending_operations WHERE operationId = :operationId")
    suspend fun deleteById(operationId: String)
}

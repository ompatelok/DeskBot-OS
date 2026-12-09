package com.deskbot.os.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface FilterDao {
    @Query("SELECT * FROM allowed_apps")
    fun getAllowedApps(): Flow<List<AllowedAppEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAllowedApp(app: AllowedAppEntity)

    @Query("SELECT * FROM selected_conversations WHERE appPackage = :pkg AND isEnabled = 1 AND isMuted = 0")
    fun getSelectedConversations(pkg: String): Flow<List<SelectedConversation>>

    @Query("SELECT * FROM selected_conversations WHERE appPackage IN (:packages) AND isEnabled = 1 AND isMuted = 0")
    suspend fun getActiveConversationsSync(packages: List<String>): List<SelectedConversation>

    @Query("SELECT * FROM selected_conversations WHERE appPackage IN (:packages)")
    suspend fun getAllConversationsSync(packages: List<String>): List<SelectedConversation>

    @Query("SELECT * FROM selected_conversations WHERE appPackage IN (:packages) ORDER BY isMuted ASC, conversationTitle ASC")
    fun getAllConversationsForPackages(packages: List<String>): Flow<List<SelectedConversation>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSelectedConversation(conv: SelectedConversation)

    @Delete
    suspend fun deleteSelectedConversation(conv: SelectedConversation)

    @Query("UPDATE selected_conversations SET customNickname = :nickname WHERE id = :id")
    suspend fun updateNickname(id: Long, nickname: String?)

    @Query("UPDATE selected_conversations SET isEnabled = :isEnabled WHERE id = :id")
    suspend fun updateEnabled(id: Long, isEnabled: Boolean)

    @Query("UPDATE selected_conversations SET hidePreview = :hidePreview WHERE id = :id")
    suspend fun updateHidePreview(id: Long, hidePreview: Boolean)

    @Query("UPDATE selected_conversations SET isMuted = :isMuted, isEnabled = :isEnabled WHERE id = :id")
    suspend fun updateMuted(id: Long, isMuted: Boolean, isEnabled: Boolean = !isMuted)

    @Query("SELECT * FROM selected_conversations WHERE appPackage IN (:packages) AND profileId = :profileId")
    suspend fun getAllConversationsSyncForProfile(packages: List<String>, profileId: String): List<SelectedConversation>

    @Query("SELECT * FROM selected_conversations WHERE appPackage IN (:packages) AND profileId = :profileId ORDER BY isMuted ASC, conversationTitle ASC")
    fun getAllConversationsForPackagesAndProfile(packages: List<String>, profileId: String): Flow<List<SelectedConversation>>

    @Query("DELETE FROM selected_conversations WHERE profileId = :profileId")
    suspend fun clearSelectedConversationsForProfile(profileId: String)

    @Query("DELETE FROM selected_conversations")
    suspend fun clearAllSelectedConversations()

    @Query("SELECT * FROM discovered_conversations ORDER BY lastSeenTimestamp DESC")
    fun getDiscoveredConversations(): Flow<List<DiscoveredConversation>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun recordDiscovered(conv: DiscoveredConversation)

    @Query("DELETE FROM discovered_conversations WHERE conversationTitle = :title")
    suspend fun removeDiscovered(title: String)

    @Query("DELETE FROM discovered_conversations")
    suspend fun clearAllDiscovered()

    @Query("DELETE FROM discovered_conversations WHERE lastSeenTimestamp < :cutoffTimestamp")
    suspend fun purgeOldDiscoveredConversations(cutoffTimestamp: Long)
}

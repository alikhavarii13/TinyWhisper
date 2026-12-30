package com.example.core.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TranscriptDao {
    @Query("SELECT * FROM transcripts ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<TranscriptEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TranscriptEntity): Long

    @Query("DELETE FROM transcripts WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM transcripts")
    suspend fun clearAll()
}

@Dao
interface SnippetRuleDao {
    @Query("SELECT * FROM snippet_rules ORDER BY useCount DESC, createdAt DESC")
    fun observeAll(): Flow<List<SnippetRuleEntity>>

    @Query("SELECT * FROM snippet_rules WHERE isEnabled = 1 ORDER BY useCount DESC, LENGTH(spokenTrigger) DESC")
    fun observeEnabled(): Flow<List<SnippetRuleEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(rule: SnippetRuleEntity): Long

    @Update
    suspend fun update(rule: SnippetRuleEntity)

    @Delete
    suspend fun delete(rule: SnippetRuleEntity)

    @Query("DELETE FROM snippet_rules WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE snippet_rules SET useCount = useCount + 1 WHERE id = :id")
    suspend fun incrementUseCount(id: Long)
}

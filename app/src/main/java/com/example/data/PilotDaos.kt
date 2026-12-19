package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.model.CommandLog
import com.example.model.VoiceRoutine
import kotlinx.coroutines.flow.Flow

@Dao
interface RoutineDao {
    @Query("SELECT * FROM voice_routines ORDER BY isPinned DESC, useCount DESC, createdAt DESC")
    fun observeAll(): Flow<List<VoiceRoutine>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(routine: VoiceRoutine): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(routines: List<VoiceRoutine>)

    @Update
    suspend fun update(routine: VoiceRoutine)

    @Query("DELETE FROM voice_routines WHERE id = :id")
    suspend fun deleteById(id: Int)

    @Query("UPDATE voice_routines SET useCount = useCount + 1 WHERE id = :id")
    suspend fun incrementUseCount(id: Int)

    @Query("SELECT COUNT(*) FROM voice_routines")
    suspend fun count(): Int
}

@Dao
interface CommandLogDao {
    @Query("SELECT * FROM command_logs ORDER BY timestamp DESC")
    fun observeAll(): Flow<List<CommandLog>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: CommandLog): Long

    @Query("DELETE FROM command_logs WHERE id = :id")
    suspend fun deleteById(id: Int)

    @Query("DELETE FROM command_logs")
    suspend fun clearAll()
}

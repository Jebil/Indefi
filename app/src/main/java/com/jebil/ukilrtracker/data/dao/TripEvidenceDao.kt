package com.jebil.ukilrtracker.data.dao

import androidx.room.*
import com.jebil.ukilrtracker.data.entity.TripEvidence
import kotlinx.coroutines.flow.Flow

@Dao
interface TripEvidenceDao {
    @Query("SELECT * FROM trip_evidence WHERE profileId = :profileId ORDER BY date ASC")
    fun getEvidenceForProfile(profileId: Long): Flow<List<TripEvidence>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEvidence(evidence: TripEvidence): Long

    @Update
    suspend fun updateEvidence(evidence: TripEvidence)

    @Delete
    suspend fun deleteEvidence(evidence: TripEvidence)

    @Query("DELETE FROM trip_evidence WHERE id = :id")
    suspend fun deleteEvidenceById(id: Long)

    @Query("DELETE FROM trip_evidence WHERE profileId = :profileId AND source = 'RECOVERED'")
    suspend fun deleteRecoveredEvidenceForProfile(profileId: Long)

    @Query("UPDATE trip_evidence SET imagePath = :imagePath WHERE id = :evidenceId")
    suspend fun updateEvidenceImagePath(evidenceId: Long, imagePath: String)

    @Query("DELETE FROM trip_evidence WHERE profileId = :profileId")
    suspend fun deleteEvidenceForProfile(profileId: Long)
}

package com.jebil.ukilrtracker.data.dao

import androidx.room.*
import com.jebil.ukilrtracker.data.entity.Absence
import kotlinx.coroutines.flow.Flow

@Dao
interface AbsenceDao {
    @Query("SELECT * FROM absences WHERE profileId = :profileId ORDER BY departureDate ASC, returnDate ASC")
    fun getAbsencesForProfile(profileId: Long): Flow<List<Absence>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAbsence(absence: Absence): Long

    @Query("DELETE FROM absences WHERE profileId = :profileId")
    suspend fun deleteAbsencesForProfile(profileId: Long)

    @Query("SELECT * FROM absences WHERE id = :id")
    fun getAbsenceById(id: Long): Flow<Absence?>

    @Transaction
    suspend fun replaceAbsences(profileId: Long, absences: List<Absence>) {
        deleteAbsencesForProfile(profileId)
        absences.forEach { insertAbsence(it) }
    }
}

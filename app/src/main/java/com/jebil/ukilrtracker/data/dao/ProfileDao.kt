package com.jebil.ukilrtracker.data.dao

import androidx.room.*
import com.jebil.ukilrtracker.data.entity.Profile
import kotlinx.coroutines.flow.Flow

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profiles")
    fun getAllProfiles(): Flow<List<Profile>>

    @Query("SELECT * FROM profiles WHERE id = :id")
    fun getProfileById(id: Long): Flow<Profile?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProfile(profile: Profile): Long

    @Update
    suspend fun updateProfile(profile: Profile)

    @Query("UPDATE profiles SET dateOfArrival = :date WHERE id = :profileId")
    suspend fun updateArrivalDate(profileId: Long, date: java.time.LocalDate)

    @Delete
    suspend fun deleteProfile(profile: Profile)
}

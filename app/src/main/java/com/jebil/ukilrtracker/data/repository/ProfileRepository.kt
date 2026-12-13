package com.jebil.ukilrtracker.data.repository

import com.jebil.ukilrtracker.data.dao.ProfileDao
import com.jebil.ukilrtracker.data.entity.Profile
import kotlinx.coroutines.flow.Flow

class ProfileRepository(val profileDao: ProfileDao) {
    fun getAllProfiles(): Flow<List<Profile>> = profileDao.getAllProfiles()
    
    fun getProfileById(id: Long): Flow<Profile?> = profileDao.getProfileById(id)
    
    suspend fun insertProfile(profile: Profile) = profileDao.insertProfile(profile)
    
    suspend fun updateProfile(profile: Profile) = profileDao.updateProfile(profile)
    
    suspend fun deleteProfile(profile: Profile) = profileDao.deleteProfile(profile)
}

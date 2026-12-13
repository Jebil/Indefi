package com.jebil.ukilrtracker.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.jebil.ukilrtracker.data.repository.ProfileRepository
import com.jebil.ukilrtracker.data.repository.TripRepository
import com.jebil.ukilrtracker.domain.EligibilityService
import com.jebil.ukilrtracker.util.PreferencesManager

class ViewModelFactory(
    private val profileRepository: ProfileRepository,
    private val tripRepository: TripRepository,
    private val eligibilityService: EligibilityService,
    private val preferencesManager: PreferencesManager,
    private val onDataChanged: suspend () -> Unit = {}
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(ProfileViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return ProfileViewModel(profileRepository, preferencesManager, onDataChanged) as T
        }
        if (modelClass.isAssignableFrom(TripViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return TripViewModel(profileRepository, tripRepository, eligibilityService, onDataChanged) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}

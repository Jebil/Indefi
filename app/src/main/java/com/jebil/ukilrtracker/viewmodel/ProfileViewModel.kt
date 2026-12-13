package com.jebil.ukilrtracker.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jebil.ukilrtracker.data.entity.Profile
import com.jebil.ukilrtracker.data.entity.VisaType
import com.jebil.ukilrtracker.data.repository.ProfileRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import com.jebil.ukilrtracker.util.PreferencesManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import com.jebil.ukilrtracker.util.BackupManager
import android.net.Uri
import android.content.Context
import java.time.LocalDate

class ProfileViewModel(
    private val profileRepository: ProfileRepository,
    private val preferencesManager: PreferencesManager,
    private val onDataChanged: suspend () -> Unit = {}
) : ViewModel() {

    private val _isPro = MutableStateFlow(true)
    val isPro: StateFlow<Boolean> = _isPro.asStateFlow()

    val allProfiles: StateFlow<List<Profile>> = profileRepository.getAllProfiles()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    fun getProfileById(id: Long): kotlinx.coroutines.flow.Flow<Profile?> {
        return profileRepository.getProfileById(id)
    }

    fun addProfile(
        name: String,
        dateOfArrival: LocalDate?,
        passportNumber: String? = null,
        nationality: String? = null,
        dateOfBirth: LocalDate? = null,
        visaType: VisaType? = null
    ) {
        viewModelScope.launch {
            profileRepository.insertProfile(
                Profile(
                    name = name,
                    dateOfArrival = dateOfArrival,
                    passportNumber = passportNumber,
                    nationality = nationality,
                    dateOfBirth = dateOfBirth,
                    visaType = visaType
                )
            )
            onDataChanged()
        }
    }

    fun updateProfile(profile: Profile) {
        viewModelScope.launch {
            profileRepository.updateProfile(profile)
            onDataChanged()
        }
    }

    fun deleteProfile(profile: Profile) {
        viewModelScope.launch {
            profileRepository.deleteProfile(profile)
            onDataChanged()
        }
    }

    fun backupData(context: Context, uri: Uri, onSuccess: () -> Unit, onError: (String) -> Unit) {
        viewModelScope.launch {
            BackupManager.backupDatabase(context, uri)
                .onSuccess { onSuccess() }
                .onFailure { onError(it.message ?: "Unknown error") }
        }
    }

    fun restoreData(context: Context, uri: Uri, onSuccess: () -> Unit, onError: (String) -> Unit) {
        viewModelScope.launch {
            BackupManager.restoreDatabase(context, uri)
                .onSuccess { onSuccess() }
                .onFailure { onError(it.message ?: "Unknown error") }
        }
    }
}

package com.jebil.ukilrtracker.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jebil.ukilrtracker.data.entity.*
import com.jebil.ukilrtracker.data.repository.ProfileRepository
import com.jebil.ukilrtracker.data.repository.RescanSummary
import com.jebil.ukilrtracker.data.repository.TripRepository
import com.jebil.ukilrtracker.domain.ComplianceStatus
import com.jebil.ukilrtracker.domain.EligibilityService
import com.jebil.ukilrtracker.util.DetectedTrip
import com.jebil.ukilrtracker.util.ScanResult
import com.jebil.ukilrtracker.util.ScanType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate

class TripViewModel(
    private val profileRepository: ProfileRepository,
    private val tripRepository: TripRepository,
    private val eligibilityService: EligibilityService,
    private val onDataChanged: suspend () -> Unit = {}
) : ViewModel() {

    private val _profileId = MutableStateFlow<Long?>(null)

    private val _pendingScans = MutableStateFlow<ScanResult?>(null)
    val pendingScans: StateFlow<ScanResult?> = _pendingScans.asStateFlow()

    private val _rescanProgress = MutableStateFlow<Pair<Int, Int>?>(null)
    val rescanProgress: StateFlow<Pair<Int, Int>?> = _rescanProgress.asStateFlow()

    fun setPendingScans(result: ScanResult) { _pendingScans.value = result }

    fun appendPendingScans(result: ScanResult) {
        val current = _pendingScans.value
        val combinedTrips = (current?.trips.orEmpty() + result.trips)
            .distinctBy { "${it.date}_${it.location}_${it.type}_${it.imagePath}" }
        val combinedDates = (current?.dates.orEmpty() + result.dates + combinedTrips.mapNotNull { it.date })
            .distinct()
            .sorted()
        val firstTrip = combinedTrips.firstOrNull()
        _pendingScans.value = ScanResult(
            trips = combinedTrips,
            dates = combinedDates,
            origin = firstTrip?.takeIf { it.type == ScanType.DEPARTURE }?.location ?: current?.origin ?: result.origin,
            destination = firstTrip?.takeIf { it.type == ScanType.ARRIVAL }?.location ?: current?.destination ?: result.destination,
            type = firstTrip?.type ?: current?.type ?: result.type
        )
    }

    fun updatePendingTrips(trips: List<DetectedTrip>) {
        val current = _pendingScans.value
        val firstTrip = trips.firstOrNull()
        _pendingScans.value = ScanResult(
            trips = trips,
            dates = trips.mapNotNull { it.date }.distinct().sorted(),
            origin = firstTrip?.takeIf { it.type == ScanType.DEPARTURE }?.location ?: current?.origin,
            destination = firstTrip?.takeIf { it.type == ScanType.ARRIVAL }?.location ?: current?.destination,
            type = firstTrip?.type ?: current?.type ?: ScanType.UNKNOWN
        )
    }

    fun clearPendingScans() { _pendingScans.value = null }

    @OptIn(ExperimentalCoroutinesApi::class)
    val currentProfile: StateFlow<Profile?> = _profileId
        .filterNotNull()
        .flatMapLatest { profileRepository.getProfileById(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val absences: StateFlow<List<Absence>> = _profileId
        .filterNotNull()
        .flatMapLatest { tripRepository.getAbsencesForProfile(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val evidence: StateFlow<List<TripEvidence>> = _profileId
        .filterNotNull()
        .flatMapLatest { tripRepository.getEvidenceForProfile(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val allProfilesCompliance: StateFlow<Map<Long, ComplianceStatus>> = profileRepository.getAllProfiles()
        .flatMapLatest { profiles ->
            if (profiles.isEmpty()) return@flatMapLatest flowOf(emptyMap<Long, ComplianceStatus>())
            val flows = profiles.map { profile ->
                tripRepository.getAbsencesForProfile(profile.id).map { list ->
                    profile.id to eligibilityService.calculateCompliance(list.map { it.toTrip() }, profile)
                }
            }
            combine(flows) { it.toMap() }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val complianceStatus: StateFlow<ComplianceStatus?> = combine(absences, currentProfile) { list, profile ->
        if (profile != null) {
            val trips = list.map { it.toTrip() }
            eligibilityService.calculateCompliance(trips, profile)
        } else null
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun setProfileId(id: Long) { _profileId.value = id }

    fun addTrip(profileId: Long, startDate: LocalDate, endDate: LocalDate, origin: String?, destination: String?, purpose: String?) {
        viewModelScope.launch {
            tripRepository.addManualAbsence(profileId, startDate, endDate, origin, destination, purpose)
            onDataChanged()
        }
    }

    fun updateTrip(profileId: Long, absenceId: Long, startDate: LocalDate, endDate: LocalDate, origin: String?, destination: String?, purpose: String?) {
        viewModelScope.launch {
            tripRepository.updateManualAbsence(profileId, absenceId, startDate, endDate, origin, destination, purpose)
            onDataChanged()
        }
    }

    fun correlateAndSaveScansBatch(profileId: Long, detectedTrips: List<DetectedTrip>) {
        viewModelScope.launch {
            tripRepository.saveScansBatch(profileId, detectedTrips)
            onDataChanged()
        }
    }

    fun getEvidenceForProfile(profileId: Long) = tripRepository.getEvidenceForProfile(profileId)

    fun getAbsenceById(id: Long) = tripRepository.getAbsenceById(id)

    fun deleteAbsence(absence: Absence) {
        viewModelScope.launch {
            tripRepository.deleteAbsence(absence)
            onDataChanged()
        }
    }

    fun deleteEvidence(evidence: TripEvidence) {
        viewModelScope.launch {
            tripRepository.deleteEvidence(evidence)
            onDataChanged()
        }
    }

    fun simulateCompliance(trips: List<Trip>, profile: Profile): ComplianceStatus {
        return eligibilityService.calculateCompliance(trips, profile)
    }

    fun correlateAndSaveScan(profileId: Long, detectedTrip: DetectedTrip) {
        viewModelScope.launch {
            tripRepository.correlateAndSaveScan(profileId, detectedTrip)
            onDataChanged()
        }
    }

    fun refreshReconciliation(profileId: Long) {
        viewModelScope.launch {
            tripRepository.forceReconcile(profileId)
            onDataChanged()
        }
    }

    fun reprocessAllScans(
        profileId: Long,
        debugLogging: Boolean = false,
        onComplete: (RescanSummary) -> Unit = {}
    ) {
        if (_rescanProgress.value != null) return
        viewModelScope.launch {
            _rescanProgress.value = 0 to 0
            try {
                val summary = withContext(Dispatchers.IO) {
                    tripRepository.reprocessEvidence(
                        profileId = profileId,
                        useAi = true,
                        debugLogging = debugLogging,
                        onProgress = { processed, total ->
                            _rescanProgress.value = processed to total
                        }
                    )
                }
                onDataChanged()
                onComplete(summary)
            } finally {
                _rescanProgress.value = null
            }
        }
    }

    fun recreateDataFromSavedImages(context: android.content.Context, profileId: Long, onComplete: (Int) -> Unit) {
        viewModelScope.launch {
            val count = tripRepository.recreateDataFromSavedImages(context, profileId)
            onDataChanged()
            onComplete(count)
        }
    }

    fun cleanupUnreferencedStampImages(context: android.content.Context, onComplete: ((Int) -> Unit)? = null) {
        viewModelScope.launch {
            val count = tripRepository.cleanupUnreferencedStampImages(context)
            onComplete?.invoke(count)
        }
    }

    fun updateEvidenceImagePath(context: android.content.Context, evidenceId: Long, uri: android.net.Uri) {
        viewModelScope.launch {
            try {
                val resolvedPath = withContext(Dispatchers.IO) {
                    val stampsDir = File(context.filesDir, "stamps").apply { if (!exists()) mkdirs() }
                    val sourcePath = if (uri.scheme == "file") uri.path else null
                    val sourceFile = sourcePath?.let { File(it) }

                    if (sourceFile != null && sourceFile.exists() &&
                        sourceFile.canonicalPath.startsWith(stampsDir.canonicalPath)
                    ) {
                        sourceFile.absolutePath
                    } else {
                        val destFile = File(stampsDir, "stamp_${System.currentTimeMillis()}.jpg")
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(destFile).use { output ->
                                input.copyTo(output)
                            }
                        }
                        if (destFile.exists() && destFile.length() > 0L) destFile.absolutePath else null
                    }
                }
                if (resolvedPath != null) {
                    tripRepository.updateEvidenceImagePath(evidenceId, resolvedPath)
                }
            } catch (e: Exception) {
                android.util.Log.e("TripVM", "Failed to attach stamp image", e)
            }
        }
    }

    fun purgeRecoveredEvidence(profileId: Long) {
        viewModelScope.launch {
            tripRepository.purgeRecoveredEvidence(profileId)
            onDataChanged()
        }
    }
}

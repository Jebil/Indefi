package com.jebil.ukilrtracker.data.repository

import android.graphics.BitmapFactory
import android.util.Log
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.jebil.ukilrtracker.data.dao.*
import com.jebil.ukilrtracker.data.entity.*
import com.jebil.ukilrtracker.domain.ReconciliationService
import com.jebil.ukilrtracker.util.AiScanner
import com.jebil.ukilrtracker.util.AirportData
import com.jebil.ukilrtracker.util.DetectedTrip
import com.jebil.ukilrtracker.util.OcrParser
import com.jebil.ukilrtracker.util.ScanResult
import com.jebil.ukilrtracker.util.ScanType
import com.jebil.ukilrtracker.util.StampScanEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private const val TAG = "TripRepo"

data class RescanSummary(
    val imagesScanned: Int,
    val updatedCount: Int,
    val removedDuplicatesCount: Int,
    val suspiciousCount: Int = 0
)

class TripRepository(
    private val absenceDao: AbsenceDao,
    private val evidenceDao: TripEvidenceDao,
    private val profileDao: ProfileDao,
    private val reconService: ReconciliationService
) {
    private val saveMutex = Mutex()

    fun getAbsencesForProfile(profileId: Long): Flow<List<Absence>> = absenceDao.getAbsencesForProfile(profileId)
    
    fun getAbsenceById(id: Long): Flow<Absence?> = absenceDao.getAbsenceById(id)
    
    fun getEvidenceForProfile(profileId: Long): Flow<List<TripEvidence>> = evidenceDao.getEvidenceForProfile(profileId)

    suspend fun correlateAndSaveScan(profileId: Long, detectedTrip: DetectedTrip) = saveMutex.withLock {
        val date = detectedTrip.date ?: return@withLock
        val rawLocation = detectedTrip.location?.trim() ?: ""
        val location = AirportData.standardizeLocation(rawLocation) ?: rawLocation
        val type = detectedTrip.type

        Log.i(TAG, "SCAN_PROCESSOR: >>> START correlateAndSaveScan | Profile=$profileId, Date=$date, Port=$location, Type=$type")

        // 1. Save as raw evidence
        val evidence = TripEvidence(
            profileId = profileId,
            date = date,
            location = location,
            type = type,
            source = "SCAN",
            imagePath = detectedTrip.imagePath
        )
        val evidenceId = evidenceDao.insertEvidence(evidence)
        Log.i(TAG, "SCAN_PROCESSOR: Saved raw evidence ID=$evidenceId")

        // 2. Heal any suspicious blotted-ink years using companion stamps, then reconcile
        healSuspiciousEvidence(profileId)
        reconcileAll(profileId)
        Log.i(TAG, "SCAN_PROCESSOR: <<< END correlateAndSaveScan")
    }

    suspend fun saveScansBatch(profileId: Long, trips: List<DetectedTrip>) = saveMutex.withLock {
        Log.i(TAG, "BATCH_SCAN: >>> START saveScansBatch | Profile=$profileId, Count=${trips.size}")
        trips.forEach { detectedTrip ->
            val date = detectedTrip.date ?: return@forEach
            val rawLocation = detectedTrip.location?.trim() ?: ""
            val location = AirportData.standardizeLocation(rawLocation) ?: rawLocation
            val type = detectedTrip.type

            val evidence = TripEvidence(
                profileId = profileId,
                date = date,
                location = location,
                type = type,
                source = "SCAN",
                imagePath = detectedTrip.imagePath
            )
            evidenceDao.insertEvidence(evidence)
        }
        healSuspiciousEvidence(profileId)
        reconcileAll(profileId)
        Log.i(TAG, "BATCH_SCAN: <<< END saveScansBatch")
    }

    suspend fun reprocessEvidence(
        profileId: Long,
        useAi: Boolean = true,
        debugLogging: Boolean = false,
        onProgress: (processed: Int, total: Int) -> Unit = { _, _ -> },
        analyzeImageFile: (suspend (file: File, profileArrivalDate: LocalDate?) -> ScanResult?)? = null
    ): RescanSummary = saveMutex.withLock {
        Log.i(TAG, "REPROCESS: Starting re-analysis of saved stamp photos for Profile=$profileId")
        val profileArrivalDate = profileDao.getProfileById(profileId).first()?.dateOfArrival
        val allEvidence = evidenceDao.getEvidenceForProfile(profileId).first()

        val groupedByImage = allEvidence
            .filter { !it.imagePath.isNullOrBlank() && it.source != "MANUAL" }
            .groupBy { it.imagePath!! }
            .entries
            .mapNotNull { (path, rows) ->
                val file = File(path)
                if (file.exists()) Triple(path, file, rows.sortedBy { it.id }) else null
            }
            .sortedBy { (_, _, rows) -> rows.first().id }

        if (groupedByImage.isEmpty()) {
            Log.i(TAG, "REPROCESS: No saved scanned stamp photos found for Profile=$profileId")
            return@withLock RescanSummary(0, 0, 0)
        }

        val totalImages = groupedByImage.size
        onProgress(0, totalImages)

        val recognizer = if (analyzeImageFile == null) {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        } else {
            null
        }
        val aiReady = if (analyzeImageFile == null && useAi) {
            AiScanner.checkStatus() == FeatureStatus.AVAILABLE
        } else {
            false
        }

        var imagesScanned = 0
        var updatedCount = 0
        var removedDuplicatesCount = 0

        try {
            for ((imagePath, file, evidenceGroup) in groupedByImage) {
                try {
                    val scanResult = if (analyzeImageFile != null) {
                        analyzeImageFile(file, profileArrivalDate)
                    } else {
                        val bitmap = BitmapFactory.decodeFile(file.absolutePath)
                        if (bitmap != null) {
                            try {
                                StampScanEngine.analyzeBitmap(
                                    sourceBitmap = bitmap,
                                    textRecognizer = recognizer!!,
                                    isAiEnabled = aiReady,
                                    singleStampMode = bitmap.width >= bitmap.height,
                                    profileArrivalDate = profileArrivalDate,
                                    debugLogging = debugLogging
                                )
                            } finally {
                                bitmap.recycle()
                            }
                        } else {
                            null
                        }
                    }

                    val validTrips = scanResult?.trips?.filter { it.date != null }.orEmpty()
                    if (validTrips.isNotEmpty()) {
                        val overlap = minOf(validTrips.size, evidenceGroup.size)
                        for (idx in 0 until overlap) {
                            val existing = evidenceGroup[idx]
                            val trip = validTrips[idx]
                            val resolvedLocation = normalizeLocation(trip.location) ?: existing.location
                            val resolvedType = if (trip.type != ScanType.UNKNOWN) trip.type else existing.type
                            val candidateDate = trip.date!!
                            val keepExistingPlausibleDate =
                                !OcrParser.isSuspiciousStampDate(existing.date, profileArrivalDate) &&
                                    OcrParser.isSuspiciousStampDate(candidateDate, profileArrivalDate)
                            val resolvedDate = if (keepExistingPlausibleDate) existing.date else candidateDate

                            if (existing.date != resolvedDate ||
                                existing.location != resolvedLocation ||
                                existing.type != resolvedType
                            ) {
                                evidenceDao.updateEvidence(
                                    existing.copy(
                                        date = resolvedDate,
                                        location = resolvedLocation,
                                        type = resolvedType
                                    )
                                )
                                updatedCount++
                            }
                        }

                        if (evidenceGroup.size > validTrips.size) {
                            for (idx in validTrips.size until evidenceGroup.size) {
                                evidenceDao.deleteEvidenceById(evidenceGroup[idx].id)
                                removedDuplicatesCount++
                            }
                        } else if (validTrips.size > evidenceGroup.size) {
                            for (idx in evidenceGroup.size until validTrips.size) {
                                val extraTrip = validTrips[idx]
                                evidenceDao.insertEvidence(
                                    TripEvidence(
                                        profileId = profileId,
                                        date = extraTrip.date!!,
                                        location = normalizeLocation(extraTrip.location),
                                        type = extraTrip.type,
                                        source = "SCAN",
                                        imagePath = imagePath
                                    )
                                )
                                updatedCount++
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "REPROCESS: Error re-processing image $imagePath", e)
                } finally {
                    imagesScanned++
                    onProgress(imagesScanned, totalImages)
                }
            }
        } finally {
            recognizer?.close()
        }

        // Companion healing pass for any remaining suspicious blotted-ink years
        val (healedCount, suspiciousCount) = healSuspiciousEvidence(profileId, profileArrivalDate)
        updatedCount += healedCount

        reconcileAll(profileId)
        val summary = RescanSummary(
            imagesScanned = imagesScanned,
            updatedCount = updatedCount,
            removedDuplicatesCount = removedDuplicatesCount,
            suspiciousCount = suspiciousCount
        )
        Log.i(TAG, "REPROCESS: <<< END reprocessEvidence | $summary")
        return@withLock summary
    }

    private suspend fun healSuspiciousEvidence(
        profileId: Long,
        knownArrivalDate: LocalDate? = null
    ): Pair<Int, Int> {
        val refreshedEvidence = evidenceDao.getEvidenceForProfile(profileId).first().toMutableList()
        if (refreshedEvidence.isEmpty()) return 0 to 0

        val effectiveArrivalDate = knownArrivalDate
            ?: profileDao.getProfileById(profileId).first()?.dateOfArrival
            ?: reconService.calculateFirstArrival(refreshedEvidence)

        var healedCount = 0
        var suspiciousCount = 0
        for (i in refreshedEvidence.indices) {
            val item = refreshedEvidence[i]
            if (item.source == "MANUAL") continue
            if (OcrParser.isSuspiciousStampDate(item.date, effectiveArrivalDate)) {
                val healedDate = healSuspiciousYear(item, refreshedEvidence, effectiveArrivalDate)
                if (healedDate != null && healedDate != item.date) {
                    val healedItem = item.copy(date = healedDate)
                    evidenceDao.updateEvidence(healedItem)
                    refreshedEvidence[i] = healedItem
                    healedCount++
                    Log.i(TAG, "REPROCESS: Healed suspicious stamp year ${item.date} -> $healedDate for ${item.location}")
                } else {
                    suspiciousCount++
                }
            }
        }

        // Second pass: heal UK return stamps whose mechanical date wheel dropped the leading day tens digit
        // (e.g., "2 4 MAR 2024" read as 2024-03-04 when an orphaned overseas departure exists on 2024-03-24)
        for (i in refreshedEvidence.indices) {
            val item = refreshedEvidence[i]
            if (item.source == "MANUAL" || OcrParser.isSuspiciousStampDate(item.date, effectiveArrivalDate)) {
                continue
            }
            val healedDayDate = healDroppedDayTensDigit(item, refreshedEvidence, effectiveArrivalDate)
            if (healedDayDate != null && healedDayDate != item.date) {
                val healedItem = item.copy(date = healedDayDate)
                evidenceDao.updateEvidence(healedItem)
                refreshedEvidence[i] = healedItem
                healedCount++
                Log.i(TAG, "REPROCESS: Healed dropped day tens digit ${item.date} -> $healedDayDate for ${item.location}")
            }
        }
        return healedCount to suspiciousCount
    }

    private fun healDroppedDayTensDigit(
        candidate: TripEvidence,
        allEvidence: List<TripEvidence>,
        profileArrivalDate: LocalDate?
    ): LocalDate? {
        if (candidate.type != ScanType.ARRIVAL || !reconService.isUk(candidate.location)) return null
        if (candidate.date.dayOfMonth !in 1..9) return null

        val plausibleOthers = allEvidence.filter { other ->
            other.id != candidate.id && !OcrParser.isSuspiciousStampDate(other.date, profileArrivalDate)
        }
        val alreadyPairedWithOverseasDep = plausibleOthers.any { other ->
            other.type == ScanType.DEPARTURE &&
                !reconService.isUk(other.location) &&
                !other.date.isAfter(candidate.date) &&
                !other.date.isBefore(candidate.date.minusDays(2))
        }
        if (alreadyPairedWithOverseasDep) return null

        val allPlausible = allEvidence.filter { !OcrParser.isSuspiciousStampDate(it.date, profileArrivalDate) }
        val currentAbsences = reconService.reconcile(candidate.profileId, allPlausible, profileArrivalDate)
        val orphanedDepartures = currentAbsences.filter {
            it.isOngoing && it.departureDate != null && it.departurePort == null &&
                it.overseasDest == null && !it.overseasOrigin.isNullOrBlank()
        }

        val matchingDates = orphanedDepartures.mapNotNull { orphan ->
            val depDate = orphan.departureDate!!
            val inferredDate = when {
                depDate.year == candidate.date.year &&
                    depDate.monthValue == candidate.date.monthValue &&
                    depDate.dayOfMonth >= 10 &&
                    depDate.dayOfMonth % 10 == candidate.date.dayOfMonth -> depDate
                depDate.plusDays(1).year == candidate.date.year &&
                    depDate.plusDays(1).monthValue == candidate.date.monthValue &&
                    depDate.plusDays(1).dayOfMonth >= 10 &&
                    depDate.plusDays(1).dayOfMonth % 10 == candidate.date.dayOfMonth -> depDate.plusDays(1)
                else -> null
            } ?: return@mapNotNull null

            val alreadyHasUkArrival = plausibleOthers.any { ukArr ->
                ukArr.type == ScanType.ARRIVAL &&
                    reconService.isUk(ukArr.location) &&
                    !ukArr.date.isBefore(depDate) &&
                    !ukArr.date.isAfter(depDate.plusDays(2))
            }
            if (alreadyHasUkArrival) null else inferredDate
        }.distinct()

        return matchingDates.singleOrNull()
    }

    private fun healSuspiciousYear(
        candidate: TripEvidence,
        allEvidence: List<TripEvidence>,
        profileArrivalDate: LocalDate?
    ): LocalDate? {
        if (!OcrParser.isSuspiciousStampDate(candidate.date, profileArrivalDate)) return null
        val candidateIsUk = reconService.isUk(candidate.location)
        val plausibleOthers = allEvidence.filter { other ->
            other.id != candidate.id && !OcrParser.isSuspiciousStampDate(other.date, profileArrivalDate)
        }

        return when {
            candidate.type == ScanType.ARRIVAL && candidateIsUk -> {
                val matchingDates = plausibleOthers.mapNotNull { other ->
                    if (other.type != ScanType.DEPARTURE || reconService.isUk(other.location)) return@mapNotNull null
                    val inferredDate = when {
                        other.date.monthValue == candidate.date.monthValue &&
                            other.date.dayOfMonth == candidate.date.dayOfMonth -> other.date
                        other.date.plusDays(1).monthValue == candidate.date.monthValue &&
                            other.date.plusDays(1).dayOfMonth == candidate.date.dayOfMonth -> other.date.plusDays(1)
                        else -> null
                    } ?: return@mapNotNull null

                    val alreadyHasUkArrival = plausibleOthers.any { ukArr ->
                        ukArr.type == ScanType.ARRIVAL &&
                            reconService.isUk(ukArr.location) &&
                            !ukArr.date.isBefore(other.date) &&
                            !ukArr.date.isAfter(other.date.plusDays(2))
                    }
                    if (alreadyHasUkArrival) null else inferredDate
                }.distinct()
                matchingDates.singleOrNull()
            }

            candidate.type == ScanType.DEPARTURE && candidateIsUk -> {
                val matchingDates = plausibleOthers.mapNotNull { other ->
                    if (other.type != ScanType.ARRIVAL || reconService.isUk(other.location)) return@mapNotNull null
                    val inferredDate = when {
                        other.date.monthValue == candidate.date.monthValue &&
                            other.date.dayOfMonth == candidate.date.dayOfMonth -> other.date
                        other.date.minusDays(1).monthValue == candidate.date.monthValue &&
                            other.date.minusDays(1).dayOfMonth == candidate.date.dayOfMonth -> other.date.minusDays(1)
                        else -> null
                    } ?: return@mapNotNull null

                    val alreadyHasUkDeparture = plausibleOthers.any { ukDep ->
                        ukDep.type == ScanType.DEPARTURE &&
                            reconService.isUk(ukDep.location) &&
                            !ukDep.date.isAfter(other.date) &&
                            !ukDep.date.isBefore(other.date.minusDays(2))
                    }
                    if (alreadyHasUkDeparture) null else inferredDate
                }.distinct()
                matchingDates.singleOrNull()
            }

            candidate.type == ScanType.ARRIVAL && !candidateIsUk -> {
                val plausibleAbsences = reconService.reconcile(candidate.profileId, plausibleOthers, profileArrivalDate)
                val closedAbsences = plausibleAbsences.filter { !it.isOngoing && it.departureDate != null && it.returnDate != null }
                val orphanedDepartures = plausibleAbsences.filter {
                    it.isOngoing && it.departureDate != null && it.departurePort == null &&
                        it.overseasDest == null && !it.overseasOrigin.isNullOrBlank()
                }
                val candidates = orphanedDepartures.flatMap { orphan ->
                    val depDate = orphan.departureDate!!
                    val candidateYears = buildList {
                        add(depDate.year)
                        if (depDate.monthValue <= 3 && candidate.date.monthValue >= 10) {
                            add(depDate.year - 1)
                        }
                    }
                    candidateYears.mapNotNull { year ->
                        val inferredDate = safeLocalDate(year, candidate.date.monthValue, candidate.date.dayOfMonth)
                            ?: return@mapNotNull null
                        if (OcrParser.isSuspiciousStampDate(inferredDate, profileArrivalDate)) return@mapNotNull null
                        val spanDays = ChronoUnit.DAYS.between(inferredDate, depDate)
                        if (spanDays !in 0L..180L) return@mapNotNull null
                        val hasInterveningStamp = plausibleOthers.any { other ->
                            other.date.isAfter(inferredDate) && other.date.isBefore(depDate)
                        }
                        if (hasInterveningStamp) return@mapNotNull null
                        val overlapsClosed = closedAbsences.any { closed ->
                            !inferredDate.isBefore(closed.departureDate) && !inferredDate.isAfter(closed.returnDate)
                        }
                        if (overlapsClosed) return@mapNotNull null
                        inferredDate to (!candidate.location.isNullOrBlank() &&
                            candidate.location.equals(orphan.overseasOrigin, ignoreCase = true))
                    }
                }
                val preferred = candidates.filter { it.second }.ifEmpty { candidates }
                preferred.map { it.first }.distinct().singleOrNull()
            }

            candidate.type == ScanType.DEPARTURE && !candidateIsUk -> {
                val plausibleAbsences = reconService.reconcile(candidate.profileId, plausibleOthers, profileArrivalDate)
                val closedAbsences = plausibleAbsences.filter { !it.isOngoing && it.departureDate != null && it.returnDate != null }
                val orphanedArrivals = plausibleAbsences.filter {
                    it.isOngoing && it.departureDate != null && it.returnDate == null &&
                        it.overseasOrigin == null && (!it.overseasDest.isNullOrBlank() || !it.departurePort.isNullOrBlank())
                }
                val candidates = orphanedArrivals.flatMap { orphan ->
                    val arrDate = orphan.departureDate!!
                    val candidateYears = buildList {
                        add(arrDate.year)
                        if (arrDate.monthValue >= 10 && candidate.date.monthValue <= 3) {
                            add(arrDate.year + 1)
                        }
                    }
                    candidateYears.mapNotNull { year ->
                        val inferredDate = safeLocalDate(year, candidate.date.monthValue, candidate.date.dayOfMonth)
                            ?: return@mapNotNull null
                        if (OcrParser.isSuspiciousStampDate(inferredDate, profileArrivalDate)) return@mapNotNull null
                        val spanDays = ChronoUnit.DAYS.between(arrDate, inferredDate)
                        if (spanDays !in 0L..180L) return@mapNotNull null
                        val hasInterveningStamp = plausibleOthers.any { other ->
                            other.date.isAfter(arrDate) && other.date.isBefore(inferredDate)
                        }
                        if (hasInterveningStamp) return@mapNotNull null
                        val overlapsClosed = closedAbsences.any { closed ->
                            !inferredDate.isBefore(closed.departureDate) && !inferredDate.isAfter(closed.returnDate)
                        }
                        if (overlapsClosed) return@mapNotNull null
                        inferredDate to (!candidate.location.isNullOrBlank() &&
                            candidate.location.equals(orphan.overseasDest, ignoreCase = true))
                    }
                }
                val preferred = candidates.filter { it.second }.ifEmpty { candidates }
                preferred.map { it.first }.distinct().singleOrNull()
            }

            else -> null
        }
    }

    private fun safeLocalDate(year: Int, month: Int, day: Int): LocalDate? =
        runCatching { LocalDate.of(year, month, day) }.getOrNull()

    suspend fun recreateDataFromSavedImages(context: android.content.Context, profileId: Long): Int = saveMutex.withLock {
        Log.i(TAG, "RECREATION: Starting full data recreation from saved stamp images for Profile=$profileId")
        val stampsDir = File(context.filesDir, "stamps")
        if (!stampsDir.exists()) return@withLock 0

        val stampFiles = stampsDir.listFiles { _, name -> name.endsWith(".jpg", ignoreCase = true) }
        if (stampFiles.isNullOrEmpty()) return@withLock 0

        val profileArrivalDate = profileDao.getProfileById(profileId).first()?.dateOfArrival
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val aiReady = AiScanner.checkStatus() == FeatureStatus.AVAILABLE

        var processedCount = 0
        val existingEvidence = evidenceDao.getEvidenceForProfile(profileId).first().toMutableList()

        try {
            stampFiles.forEach { file ->
                try {
                    val bitmap = BitmapFactory.decodeFile(file.absolutePath)
                    if (bitmap != null) {
                        try {
                            val scanResult = StampScanEngine.analyzeBitmap(
                                sourceBitmap = bitmap,
                                textRecognizer = recognizer,
                                isAiEnabled = aiReady,
                                singleStampMode = bitmap.width >= bitmap.height,
                                profileArrivalDate = profileArrivalDate
                            )
                            scanResult.trips.filter { it.date != null }.forEach { trip ->
                                val exists = existingEvidence.any {
                                    it.date == trip.date && (it.type == trip.type || it.imagePath == file.absolutePath)
                                }
                                if (!exists) {
                                    val evidence = TripEvidence(
                                        profileId = profileId,
                                        date = trip.date!!,
                                        location = normalizeLocation(trip.location),
                                        type = trip.type,
                                        source = "RECOVERED",
                                        imagePath = file.absolutePath
                                    )
                                    val insertedId = evidenceDao.insertEvidence(evidence)
                                    existingEvidence.add(evidence.copy(id = insertedId))
                                    processedCount++
                                }
                            }
                        } finally {
                            bitmap.recycle()
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "RECREATION: Error parsing saved image ${file.name}", e)
                }
            }
        } finally {
            recognizer.close()
        }

        reconcileAll(profileId)
        Log.i(TAG, "RECREATION: <<< END recreateDataFromSavedImages | Recovered $processedCount evidence items")
        return@withLock processedCount
    }

    suspend fun cleanupUnreferencedStampImages(context: android.content.Context): Int = saveMutex.withLock {
        Log.i(TAG, "CLEANUP: Starting cleanup of unreferenced stamp images")
        val stampsDir = java.io.File(context.filesDir, "stamps")
        if (!stampsDir.exists()) return@withLock 0

        val stampFiles = stampsDir.listFiles { _, name -> name.endsWith(".jpg", ignoreCase = true) }
        if (stampFiles.isNullOrEmpty()) return@withLock 0

        val profiles = profileDao.getAllProfiles().first()
        val activeImagePaths = mutableSetOf<String>()

        profiles.forEach { profile ->
            val evidenceList = evidenceDao.getEvidenceForProfile(profile.id).first()
            evidenceList.mapNotNull { it.imagePath }.forEach { activeImagePaths.add(it) }
        }

        var deletedCount = 0
        stampFiles.forEach { file ->
            if (!activeImagePaths.contains(file.absolutePath)) {
                if (file.delete()) {
                    deletedCount++
                }
            }
        }

        Log.i(TAG, "CLEANUP: Deleted $deletedCount unreferenced stamp image files")
        return@withLock deletedCount
    }

    suspend fun updateManualAbsence(
        profileId: Long,
        absenceId: Long,
        startDate: LocalDate,
        endDate: LocalDate,
        origin: String?,
        destination: String?,
        purpose: String?
    ) = saveMutex.withLock {
        Log.i(TAG, "MANUAL_ENTRY: >>> START updateManualAbsence | Absence ID=$absenceId | $startDate to $endDate")
        
        val existingAbsence = absenceDao.getAbsenceById(absenceId).first()
        val oldImagePaths = mutableListOf<String>()
        val allEv = evidenceDao.getEvidenceForProfile(profileId).first()

        existingAbsence?.evidenceIds?.forEach { id ->
            val oldEv = allEv.find { it.id == id }
            oldEv?.imagePath?.let { oldImagePaths.add(it) }
            evidenceDao.deleteEvidenceById(id)
        }

        val depImagePath = oldImagePaths.firstOrNull()
        val arrImagePath = if (oldImagePaths.size > 1) oldImagePaths[1] else depImagePath
        val stdOrigin = normalizeLocation(origin)
        val stdDest = normalizeLocation(destination)
        val cleanPurpose = purpose?.trim()?.ifBlank { null }

        // Save UK Departure
        insertOrUpgradeManualEvidence(
            TripEvidence(
                profileId = profileId,
                date = startDate,
                location = stdOrigin,
                type = ScanType.DEPARTURE,
                source = "MANUAL",
                imagePath = depImagePath,
                purpose = cleanPurpose
            )
        )

        // Save Return / Destination record
        insertOrUpgradeManualEvidence(
            TripEvidence(
                profileId = profileId,
                date = endDate,
                location = stdDest,
                type = ScanType.ARRIVAL,
                source = "MANUAL",
                imagePath = arrImagePath,
                purpose = cleanPurpose
            )
        )

        reconcileAll(profileId)
        Log.i(TAG, "MANUAL_ENTRY: <<< END updateManualAbsence")
    }

    suspend fun addManualAbsence(profileId: Long, startDate: LocalDate, endDate: LocalDate, origin: String?, destination: String?, purpose: String?) = saveMutex.withLock {
        Log.i(TAG, "MANUAL_ENTRY: >>> START addManualAbsence | $startDate to $endDate")

        val stdOrigin = normalizeLocation(origin)
        val stdDest = normalizeLocation(destination)
        val cleanPurpose = purpose?.trim()?.ifBlank { null }

        // Save UK Departure
        insertOrUpgradeManualEvidence(
            TripEvidence(
                profileId = profileId,
                date = startDate,
                location = stdOrigin,
                type = ScanType.DEPARTURE,
                source = "MANUAL",
                purpose = cleanPurpose
            )
        )

        // Save Return / Destination record
        insertOrUpgradeManualEvidence(
            TripEvidence(
                profileId = profileId,
                date = endDate,
                location = stdDest,
                type = ScanType.ARRIVAL,
                source = "MANUAL",
                purpose = cleanPurpose
            )
        )

        reconcileAll(profileId)
        Log.i(TAG, "MANUAL_ENTRY: <<< END addManualAbsence")
    }

    private fun normalizeLocation(location: String?): String? {
        val trimmed = location?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return AirportData.standardizeLocation(trimmed) ?: trimmed
    }

    private suspend fun insertOrUpgradeManualEvidence(evidence: TripEvidence) {
        val insertedId = evidenceDao.insertEvidence(evidence)
        if (insertedId == -1L) {
            val existing = evidenceDao.getEvidenceForProfile(evidence.profileId).first().find {
                it.date == evidence.date &&
                    it.location == evidence.location &&
                    it.type == evidence.type
            }
            if (existing != null) {
                evidenceDao.updateEvidence(
                    existing.copy(
                        source = "MANUAL",
                        imagePath = evidence.imagePath ?: existing.imagePath,
                        purpose = evidence.purpose ?: existing.purpose
                    )
                )
            }
        }
    }

    suspend fun deleteEvidence(evidence: TripEvidence) = saveMutex.withLock {
        val profileId = evidence.profileId
        val candidatePath = evidence.imagePath
        Log.i(TAG, "DB: Deleting evidence item ID=${evidence.id}")
        evidenceDao.deleteEvidence(evidence)
        reconcileAll(profileId)
        deleteOrphanedStampFiles(listOfNotNull(candidatePath))
    }

    suspend fun updateEvidenceImagePath(evidenceId: Long, imagePath: String) = saveMutex.withLock {
        evidenceDao.updateEvidenceImagePath(evidenceId, imagePath)
    }

    suspend fun purgeRecoveredEvidence(profileId: Long) = saveMutex.withLock {
        Log.i(TAG, "PURGE: Purging raw RECOVERED evidence for Profile=$profileId")
        val candidatePaths = evidenceDao.getEvidenceForProfile(profileId).first()
            .filter { it.source == "RECOVERED" }
            .mapNotNull { it.imagePath }
        evidenceDao.deleteRecoveredEvidenceForProfile(profileId)
        reconcileAll(profileId)
        deleteOrphanedStampFiles(candidatePaths)
    }

    suspend fun deleteAbsence(absence: Absence) = saveMutex.withLock {
        Log.i(TAG, "ABSENCE_DELETE: >>> START Deleting absence ID=${absence.id} (purging ${absence.evidenceIds.size} evidence items)")
        val existingEvidence = evidenceDao.getEvidenceForProfile(absence.profileId).first()
        val candidatePaths = existingEvidence
            .filter { it.id in absence.evidenceIds }
            .mapNotNull { it.imagePath }
        absence.evidenceIds.forEach { id ->
            evidenceDao.deleteEvidenceById(id)
        }
        reconcileAll(absence.profileId)
        deleteOrphanedStampFiles(candidatePaths)
        Log.i(TAG, "ABSENCE_DELETE: <<< END")
    }

    private suspend fun deleteOrphanedStampFiles(candidatePaths: List<String>) {
        if (candidatePaths.isEmpty()) return
        val profiles = profileDao.getAllProfiles().first()
        val activePaths = mutableSetOf<String>()
        profiles.forEach { profile ->
            evidenceDao.getEvidenceForProfile(profile.id).first()
                .mapNotNull { it.imagePath }
                .forEach { activePaths.add(it) }
        }
        candidatePaths.distinct().forEach { path ->
            if (path !in activePaths) {
                runCatching {
                    val file = java.io.File(path)
                    if (file.exists() && file.isFile && file.parentFile?.name == "stamps") {
                        file.delete()
                    }
                }
            }
        }
    }

    private suspend fun reconcileAll(profileId: Long) {
        val allEvidence = evidenceDao.getEvidenceForProfile(profileId).first()
        Log.i(TAG, "DB_SYNC: Running global reconciliation on ${allEvidence.size} items.")

        // Sync initial UK arrival date first when not yet set, then reconcile using it
        val profile = profileDao.getProfileById(profileId).first()
        val effectiveArrivalDate = profile?.dateOfArrival ?: reconService.calculateFirstArrival(allEvidence)?.also { firstArrival ->
            Log.i(TAG, "PROFILE_SYNC: Setting initial Official UK Arrival Date to $firstArrival")
            profileDao.updateArrivalDate(profileId, firstArrival)
        }

        val reconciledAbsences = reconService.reconcile(profileId, allEvidence, effectiveArrivalDate)

        // Atomic update
        absenceDao.replaceAbsences(profileId, reconciledAbsences)
        Log.i(TAG, "DB_SYNC: Successfully replaced absence set with ${reconciledAbsences.size} unified records.")
    }
}

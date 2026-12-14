package com.jebil.ukilrtracker.domain

import com.jebil.ukilrtracker.data.entity.*
import com.jebil.ukilrtracker.util.ScanType
import android.util.Log
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private const val TAG = "ReconService"

class ReconciliationService {

    companion object {
        private val UK_MARKER_REGEXES = listOf(
            "UNITED KINGDOM", "GREAT BRITAIN", "BRITISH", "ENGLAND", "SCOTLAND", "WALES",
            "LONDON", "GLASGOW", "MANCHESTER", "EDINBURGH", "HEATHROW", "GATWICK",
            "STANSTED", "LUTON", "BIRMINGHAM", "BELFAST", "BRISTOL", "LIVERPOOL",
            "NEWCASTLE", "ABERDEEN", "CARDIFF", "SOUTHAMPTON", "LEEDS", "DOVER",
            "FOLKESTONE", "EUROSTAR", "ST PANCRAS",
            "UK", "GB", "GBR",
            "LHR", "LGW", "STN", "LTN", "LCY", "MAN", "EDI", "GLA", "BHX", "BFS",
            "BHD", "BRS", "LPL", "NCL", "ABZ", "CWL", "SOU", "EMA", "LBA"
        ).map { Regex("\\b$it\\b") } + Regex("(?:^|\\W)U\\.K\\.(?:\\W|$)")
    }

    fun reconcile(
        profileId: Long,
        evidenceList: List<TripEvidence>,
        profileArrivalDate: LocalDate? = null
    ): List<Absence> {
        if (evidenceList.isEmpty()) return emptyList()

        Log.i(TAG, "RECONCILER: Starting for profile $profileId with ${evidenceList.size} stamps.")

        // Exclude non-manual stamps strictly before the initial UK arrival journey (allow 1-day overnight outbound margin)
        val relevantEvidence = if (profileArrivalDate != null) {
            val cutoff = profileArrivalDate.minusDays(1)
            evidenceList.filter { ev ->
                isManual(ev) || !ev.date.isBefore(cutoff)
            }
        } else {
            evidenceList
        }
        if (relevantEvidence.isEmpty()) return emptyList()

        // 1. DEDUPLICATE: Keep distinct same-day locations/sources while merging exact duplicates.
        val deduped = relevantEvidence
            .groupBy {
                val normalizedLoc = it.location?.uppercase()?.trim()?.takeIf { loc -> loc.isNotBlank() } ?: "__NULL__"
                val isManual = it.source.equals("MANUAL", ignoreCase = true)
                "${it.date}|${inferType(it)}|$normalizedLoc|$isManual"
            }
            .map { (_, group) ->
                group.maxByOrNull { ev ->
                    var score = 0
                    if (!ev.location.isNullOrBlank()) score += 4
                    if (!ev.purpose.isNullOrBlank()) score += 2
                    if (!ev.imagePath.isNullOrBlank()) score += 1
                    score
                } ?: group.first()
            }

        val groupedByDate = deduped.groupBy { it.date }.toSortedMap()

        val absences = mutableListOf<AbsenceBuilder>()
        var currentAbsence: AbsenceBuilder? = null

        for ((_, dayItems) in groupedByDate) {
            val hasUkOrManualDepartureToday = dayItems.any { ev ->
                inferType(ev) == ScanType.DEPARTURE && (isManual(ev) || isUk(ev.location))
            }
            val hasOpenAbsenceFromPriorDay = currentAbsence != null
            val hasOverseasTransitDepartureToday = hasOpenAbsenceFromPriorDay && dayItems.any { dep ->
                inferType(dep) == ScanType.DEPARTURE &&
                    !isManual(dep) &&
                    !isUk(dep.location) &&
                    dayItems.any { arr ->
                        inferType(arr) == ScanType.ARRIVAL &&
                            !isManual(arr) &&
                            !isUk(arr.location) &&
                            !dep.location.equals(arr.location, ignoreCase = true)
                    }
            }

            val orderedDayItems = dayItems.sortedBy { ev ->
                sameDaySortPriority(
                    evidence = ev,
                    hasOpenAbsenceFromPriorDay = hasOpenAbsenceFromPriorDay,
                    hasUkOrManualDepartureToday = hasUkOrManualDepartureToday,
                    hasOverseasTransitDepartureToday = hasOverseasTransitDepartureToday
                )
            }

            for (evidence in orderedDayItems) {
                val effectiveType = inferType(evidence)
                val manual = isManual(evidence)

                if (manual) {
                    when (effectiveType) {
                        ScanType.DEPARTURE -> {
                            if (currentAbsence != null) {
                                absences.add(currentAbsence)
                            }
                            currentAbsence = AbsenceBuilder(profileId).apply {
                                departureDate = evidence.date
                                departurePort = evidence.location?.takeIf { it.isNotBlank() }
                                purpose = evidence.purpose?.takeIf { it.isNotBlank() }
                                hasManualEvidence = true
                                evidenceIds.add(evidence.id)
                            }
                        }
                        ScanType.ARRIVAL -> {
                            val closingBuilder = currentAbsence ?: AbsenceBuilder(profileId)
                            closingBuilder.apply {
                                returnDate = evidence.date
                                hasManualEvidence = true
                                evidenceIds.add(evidence.id)
                                if (purpose.isNullOrBlank() && !evidence.purpose.isNullOrBlank()) {
                                    purpose = evidence.purpose
                                }
                                val loc = evidence.location?.takeIf { it.isNotBlank() }
                                if (loc != null) {
                                    if (isUk(loc)) {
                                        returnPort = loc
                                    } else {
                                        overseasDest = loc
                                    }
                                }
                            }
                            absences.add(closingBuilder)
                            currentAbsence = null
                        }
                        else -> {}
                    }
                    continue
                }

                val hasOverseasStay = currentAbsence != null &&
                    (currentAbsence.overseasDest != null || currentAbsence.overseasOrigin != null)
                val isInitialUkArrivalMatch = profileArrivalDate != null &&
                    effectiveType == ScanType.ARRIVAL &&
                    evidence.date == profileArrivalDate &&
                    currentAbsence != null &&
                    currentAbsence.departureDate == null &&
                    !currentAbsence.hasOverseasArrival &&
                    currentAbsence.overseasOrigin != null
                val isUk = isInitialUkArrivalMatch || isUk(
                    evidence.location,
                    isReturnFromOverseas = hasOverseasStay && effectiveType == ScanType.ARRIVAL
                )

                // Check if current trip should be closed due to time gap between separate trips
                if (currentAbsence != null && currentAbsence.shouldFinalizeBefore(evidence, isUk, effectiveType)) {
                    absences.add(currentAbsence)
                    currentAbsence = null
                }

                // Check if this evidence can be merged into the current open absence on the same day
                if (currentAbsence != null && currentAbsence.canMerge(evidence, effectiveType)) {
                    currentAbsence.merge(evidence, effectiveType, isUk)
                    continue
                }

                when (effectiveType) {
                    ScanType.DEPARTURE -> {
                        if (isUk) {
                            // LEAVING UK: Always starts a new trip.
                            if (currentAbsence != null) {
                                absences.add(currentAbsence)
                            }
                            currentAbsence = AbsenceBuilder(profileId).apply {
                                departureDate = evidence.date
                                departurePort = evidence.location
                                purpose = evidence.purpose?.takeIf { it.isNotBlank() }
                                evidenceIds.add(evidence.id)
                            }
                        } else {
                            // DEPARTING OVERSEAS (e.g. leaving India):
                            if (currentAbsence == null) {
                                // Missing UK Departure
                                currentAbsence = AbsenceBuilder(profileId).apply {
                                    overseasOrigin = evidence.location
                                    purpose = evidence.purpose?.takeIf { it.isNotBlank() }
                                    markOverseasDeparture(evidence.date)
                                    evidenceIds.add(evidence.id)
                                }
                            } else {
                                currentAbsence.overseasOrigin = evidence.location
                                if (currentAbsence.purpose.isNullOrBlank() && !evidence.purpose.isNullOrBlank()) {
                                    currentAbsence.purpose = evidence.purpose
                                }
                                currentAbsence.markOverseasDeparture(evidence.date)
                                currentAbsence.evidenceIds.add(evidence.id)
                            }
                        }
                    }
                    ScanType.ARRIVAL -> {
                        if (isUk) {
                            // RETURNING TO UK: Ends the current trip.
                            if (currentAbsence == null) {
                                val lastClosed = absences.lastOrNull()
                                if (lastClosed != null && lastClosed.returnDate == evidence.date) {
                                    lastClosed.evidenceIds.add(evidence.id)
                                    if (lastClosed.returnPort == null && !evidence.location.isNullOrBlank()) {
                                        lastClosed.returnPort = evidence.location
                                    }
                                    if (lastClosed.purpose.isNullOrBlank() && !evidence.purpose.isNullOrBlank()) {
                                        lastClosed.purpose = evidence.purpose
                                    }
                                } else {
                                    // First Arrival in UK or dangling return
                                    val dangled = AbsenceBuilder(profileId).apply {
                                        returnDate = evidence.date
                                        returnPort = evidence.location
                                        purpose = evidence.purpose?.takeIf { it.isNotBlank() }
                                        evidenceIds.add(evidence.id)
                                    }
                                    absences.add(dangled)
                                }
                            } else {
                                // Properly ending a trip
                                currentAbsence.returnDate = evidence.date
                                currentAbsence.returnPort = evidence.location ?: currentAbsence.returnPort
                                if (currentAbsence.purpose.isNullOrBlank() && !evidence.purpose.isNullOrBlank()) {
                                    currentAbsence.purpose = evidence.purpose
                                }
                                currentAbsence.evidenceIds.add(evidence.id)
                                absences.add(currentAbsence)
                                currentAbsence = null
                            }
                        } else {
                            // ARRIVING OVERSEAS (e.g. landing in India):
                            if (currentAbsence == null) {
                                // Overseas start
                                currentAbsence = AbsenceBuilder(profileId).apply {
                                    overseasDest = evidence.location
                                    purpose = evidence.purpose?.takeIf { it.isNotBlank() }
                                    markOverseasArrival(evidence.date)
                                    evidenceIds.add(evidence.id)
                                }
                            } else {
                                // Middle of a trip or new leg
                                if (currentAbsence.overseasDest != null && currentAbsence.overseasDest != evidence.location) {
                                    currentAbsence.intermediateStops.add(currentAbsence.overseasDest!!)
                                }
                                currentAbsence.overseasDest = evidence.location
                                if (currentAbsence.purpose.isNullOrBlank() && !evidence.purpose.isNullOrBlank()) {
                                    currentAbsence.purpose = evidence.purpose
                                }
                                currentAbsence.markOverseasArrival(evidence.date)
                                currentAbsence.evidenceIds.add(evidence.id)
                            }
                        }
                    }
                    else -> {}
                }
            }
        }
        
        currentAbsence?.let { absences.add(it) }

        // Filter out 0-day same-day/initial-arrival scan noise unless it is ongoing or explicitly entered manually
        return absences.mapNotNull { builder ->
            val absence = builder.build()
            val isZeroDayNonAbsence = absence.departureDate != null &&
                absence.returnDate != null &&
                absence.toTrip().ukviAbsentDays == 0L &&
                (absence.departureDate == absence.returnDate ||
                    (profileArrivalDate != null && !absence.returnDate.isAfter(profileArrivalDate)))

            if (absence.isOngoing || builder.hasManualEvidence || !isZeroDayNonAbsence) {
                absence
            } else {
                null
            }
        }
    }

    private fun isManual(evidence: TripEvidence): Boolean =
        evidence.source.equals("MANUAL", ignoreCase = true)

    private fun sameDaySortPriority(
        evidence: TripEvidence,
        hasOpenAbsenceFromPriorDay: Boolean,
        hasUkOrManualDepartureToday: Boolean,
        hasOverseasTransitDepartureToday: Boolean = false
    ): Int {
        val type = inferType(evidence)
        val manual = isManual(evidence)
        val uk = isUk(evidence.location)
        val isReturningToUk = type == ScanType.ARRIVAL && (manual || uk || evidence.location.isNullOrBlank())
        val isLeavingUk = type == ScanType.DEPARTURE && (manual || uk)

        return if (hasOpenAbsenceFromPriorDay) {
            if (hasOverseasTransitDepartureToday) {
                when {
                    type == ScanType.DEPARTURE && !isLeavingUk -> 1
                    type == ScanType.ARRIVAL && !isReturningToUk -> 2
                    isReturningToUk -> 3
                    isLeavingUk -> 4
                    else -> 5
                }
            } else {
                when {
                    type == ScanType.ARRIVAL && !isReturningToUk && !hasUkOrManualDepartureToday -> 1
                    type == ScanType.DEPARTURE && !isLeavingUk -> 2
                    isReturningToUk -> 3
                    isLeavingUk -> 4
                    else -> 5
                }
            }
        } else {
            when {
                isLeavingUk -> 1
                type == ScanType.DEPARTURE -> 2
                type == ScanType.ARRIVAL && !isReturningToUk -> 3
                else -> 4
            }
        }
    }

    private fun inferType(evidence: TripEvidence): ScanType {
        return if (evidence.type != ScanType.UNKNOWN) evidence.type else ScanType.ARRIVAL
    }

    private class AbsenceBuilder(val profileId: Long) {
        var departureDate: LocalDate? = null
        var departurePort: String? = null
        var overseasDest: String? = null
        var returnDate: LocalDate? = null
        var returnPort: String? = null
        var overseasOrigin: String? = null
        var firstOverseasDate: LocalDate? = null
        var lastOverseasDate: LocalDate? = null
        var hasOverseasArrival: Boolean = false
        var pendingOverseasExitDate: LocalDate? = null
        var purpose: String? = null
        var hasManualEvidence: Boolean = false
        val intermediateStops = mutableListOf<String>()
        val evidenceIds = mutableListOf<Long>()

        fun recordOverseasDate(date: LocalDate) {
            if (firstOverseasDate == null || date.isBefore(firstOverseasDate)) {
                firstOverseasDate = date
            }
            if (lastOverseasDate == null || date.isAfter(lastOverseasDate)) {
                lastOverseasDate = date
            }
        }

        fun markOverseasArrival(date: LocalDate) {
            hasOverseasArrival = true
            pendingOverseasExitDate = null
            recordOverseasDate(date)
        }

        fun markOverseasDeparture(date: LocalDate) {
            pendingOverseasExitDate = date
            recordOverseasDate(date)
        }

        fun shouldFinalizeBefore(nextEvidence: TripEvidence, nextIsUk: Boolean, nextType: ScanType): Boolean {
            if (returnDate != null) return true // Already has UK return date

            val lastKnownDate = lastOverseasDate ?: departureDate ?: return false

            // If next evidence is a new UK departure, close current open trip
            if (nextIsUk && nextType == ScanType.DEPARTURE) {
                return true
            }

            // Guard against cross-year merging once an overseas departure was already recorded
            val exitDate = pendingOverseasExitDate
            if (exitDate != null) {
                val gapFromExit = ChronoUnit.DAYS.between(exitDate, nextEvidence.date)
                if (nextIsUk && nextType == ScanType.ARRIVAL && gapFromExit > 3) {
                    return true
                }
                if (!nextIsUk && nextType == ScanType.DEPARTURE && gapFromExit > 3) {
                    return true
                }
            }

            // If next evidence is an overseas ARRIVAL that is > 3 days after last overseas date
            // AND we already recorded an overseas origin (exit) OR overseas dest, this is a new trip!
            if (!nextIsUk && nextType == ScanType.ARRIVAL) {
                val gapDays = ChronoUnit.DAYS.between(lastKnownDate, nextEvidence.date)
                if (gapDays > 3 && (overseasOrigin != null || overseasDest != null)) {
                    return true
                }
            }

            return false
        }

        fun canMerge(evidence: TripEvidence, effectiveType: ScanType): Boolean {
            val sameDay = (departureDate == null || departureDate == evidence.date) &&
                          (returnDate == null || returnDate == evidence.date) &&
                          (firstOverseasDate == null || ChronoUnit.DAYS.between(firstOverseasDate, evidence.date) <= 1)
            
            if (!sameDay) return false

            return when (effectiveType) {
                ScanType.DEPARTURE -> departureDate == null || departurePort == null
                ScanType.ARRIVAL -> returnDate == null || returnPort == null
                else -> false
            }
        }

        fun merge(evidence: TripEvidence, effectiveType: ScanType, isUk: Boolean) {
            evidenceIds.add(evidence.id)
            if (purpose.isNullOrBlank() && !evidence.purpose.isNullOrBlank()) {
                purpose = evidence.purpose
            }
            if (effectiveType == ScanType.DEPARTURE) {
                if (isUk) {
                    departureDate = evidence.date
                    departurePort = evidence.location
                } else {
                    overseasOrigin = evidence.location
                    markOverseasDeparture(evidence.date)
                }
            } else if (effectiveType == ScanType.ARRIVAL) {
                if (isUk) {
                    returnDate = evidence.date
                    returnPort = evidence.location ?: returnPort
                } else {
                    overseasDest = evidence.location
                    markOverseasArrival(evidence.date)
                }
            }
        }

        fun build(): Absence {
            // If UK departure date was missing (no physical exit stamp), estimate departureDate from first overseas stamp date
            val effectiveDepartureDate = departureDate ?: firstOverseasDate
            val hasTripStart = departureDate != null || hasOverseasArrival

            // Under UK eGates / eVisas no UK entry stamp is stamped on return; infer UK return date
            // from the trip's recorded overseas departure when followed by a trip start.
            val effectiveReturnDate = returnDate ?: pendingOverseasExitDate?.takeIf { exitDate ->
                hasTripStart && (effectiveDepartureDate == null || !exitDate.isBefore(effectiveDepartureDate))
            }

            val isPartial = effectiveDepartureDate == null && effectiveReturnDate != null

            Log.d(TAG, "BUILDING ABSENCE: depDate=$effectiveDepartureDate, retDate=$effectiveReturnDate, overseasDest=$overseasDest, overseasOrig=$overseasOrigin, stops=${intermediateStops.size}")

            return Absence(
                profileId = profileId,
                departureDate = effectiveDepartureDate,
                departurePort = departurePort,
                overseasDest = overseasDest,
                returnDate = effectiveReturnDate,
                returnPort = returnPort,
                overseasOrigin = overseasOrigin,
                intermediateStops = intermediateStops.distinct(),
                evidenceIds = evidenceIds.distinct(),
                isOngoing = effectiveReturnDate == null && effectiveDepartureDate != null,
                isPartial = isPartial,
                purpose = purpose
            )
        }
    }

    fun isUk(location: String?, isReturnFromOverseas: Boolean = false): Boolean {
        if (location.isNullOrBlank()) return isReturnFromOverseas
        val normalized = location.uppercase().trim()

        // 1. Try extracting 3-letter IATA code in parentheses e.g. "Paris (CDG)" or "London (LHR)"
        val codeMatch = Regex(".*\\(([A-Z]{3})\\)$").find(normalized)
        if (codeMatch != null) {
            val code = codeMatch.groupValues[1]
            val airport = com.jebil.ukilrtracker.util.AirportData.getAllAirports().find { it.code == code }
            if (airport != null) {
                return airport.country.equals("GB", ignoreCase = true)
            }
        }

        // 2. Query AirportData fuzzy search
        val searchResults = com.jebil.ukilrtracker.util.AirportData.searchAirports(normalized)
        if (searchResults.isNotEmpty()) {
            return searchResults.first().country.equals("GB", ignoreCase = true)
        }

        // 3. Check UK text markers using word boundaries to prevent substring false positives
        return UK_MARKER_REGEXES.any { it.containsMatchIn(normalized) }
    }

    fun calculateFirstArrival(evidenceList: List<TripEvidence>): LocalDate? {
        val ukArrivals = evidenceList
            .filter { inferType(it) == ScanType.ARRIVAL && isUk(it.location) }
            .sortedBy { it.date }
        
        if (ukArrivals.isEmpty()) return null
        
        val firstUkArrival = ukArrivals.first()
        
        // Ensure there's no departure before this date
        val hasEarlierDeparture = evidenceList.any { inferType(it) == ScanType.DEPARTURE && it.date.isBefore(firstUkArrival.date) }
        
        return if (hasEarlierDeparture) null else firstUkArrival.date
    }
}

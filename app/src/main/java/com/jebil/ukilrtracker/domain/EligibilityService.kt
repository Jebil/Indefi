package com.jebil.ukilrtracker.domain

import com.jebil.ukilrtracker.data.entity.Profile
import com.jebil.ukilrtracker.data.entity.Trip
import com.jebil.ukilrtracker.util.analytics.AnalyticsManager
import java.time.Clock
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class ComplianceStatus(
    val totalAbsencesLast12Months: Long,
    val peakAbsencesAny12Months: Long,
    val peakWindowStart: LocalDate? = null,
    val isAtRisk: Boolean,
    val daysToFiveYears: Long,
    val statusMessage: String,
    val totalDaysInUK: Long,
    val clockResetDate: LocalDate? = null,
    val targetIlrDate: LocalDate? = null,
    val earliestApplicationDate: LocalDate? = null,
)

class EligibilityService(
    private val clock: Clock = Clock.systemDefaultZone(),
) {

    private data class AbsentRange(
        val start: LocalDate,
        val endInclusive: LocalDate,
    )

    fun calculateCompliance(trips: List<Trip>, profile: Profile): ComplianceStatus {
        val today = LocalDate.now(clock)
        val arrivalDate = profile.dateOfArrival
            ?: return ComplianceStatus(
                totalAbsencesLast12Months = 0,
                peakAbsencesAny12Months = 0,
                isAtRisk = true,
                daysToFiveYears = 0,
                statusMessage = "Pending first UK arrival scan",
                totalDaysInUK = 0,
            )

        val mergedRanges = buildMergedAbsentRanges(trips, arrivalDate, today)

        // 1. Current Rolling 12 Months (calendar 12 months ending on `today`, inclusive)
        val last12mStart = maxOf(arrivalDate, today.minusMonths(12).plusDays(1))
        val currentAbsences = if (!last12mStart.isAfter(today)) {
            countDaysInWindow(mergedRanges, last12mStart, today)
        } else {
            0L
        }

        // 2. Comprehensive Rolling 12-Month Peak across exact calendar boundary transition dates
        val candidateStarts = sortedSetOf<LocalDate>()
        candidateStarts.add(arrivalDate)
        candidateStarts.add(maxOf(arrivalDate, today.minusMonths(12).plusDays(1)))

        for (range in mergedRanges) {
            candidateStarts.add(maxOf(arrivalDate, range.start))
            candidateStarts.add(maxOf(arrivalDate, range.endInclusive.minusMonths(12).plusDays(1)))
            candidateStarts.add(maxOf(arrivalDate, range.endInclusive.plusDays(1).minusMonths(12)))
        }

        var peakAbsences = 0L
        var peakWindowStart: LocalDate? = null

        for (windowStart in candidateStarts) {
            val windowEndInclusive = windowStart.plusMonths(12).minusDays(1)
            val absencesInWindow = countDaysInWindow(mergedRanges, windowStart, windowEndInclusive)
            if (absencesInWindow > peakAbsences) {
                peakAbsences = absencesInWindow
                peakWindowStart = windowStart
            }
        }

        if (peakAbsences > 180) {
            AnalyticsManager.logEvent(
                AnalyticsManager.EVENT_COMPLIANCE_BREACH,
                mapOf("days" to peakAbsences),
            )
        }

        // 3. Clock Reset Logic (single trip > 180 whole days after arrival)
        val resetTripEnd = trips.asSequence()
            .mapNotNull { trip ->
                val effectiveEnd = if (trip.isReturnPending) maxOf(today, trip.startDate) else trip.endDate
                if (effectiveEnd.isBefore(arrivalDate)) return@mapNotNull null
                val absentStart = maxOf(trip.startDate.plusDays(1), arrivalDate)
                val absentEnd = effectiveEnd.minusDays(1)
                val wholeDays = if (!absentStart.isAfter(absentEnd)) {
                    ChronoUnit.DAYS.between(absentStart, absentEnd) + 1L
                } else {
                    0L
                }
                if (wholeDays > 180L) effectiveEnd else null
            }
            .maxOrNull()

        val effectiveArrivalDate = resetTripEnd ?: arrivalDate
        val yearsToILR = profile.visaType?.yearsToILR?.toLong() ?: 5L
        val targetDate = if (yearsToILR > 0L) effectiveArrivalDate.plusYears(yearsToILR) else null
        val daysToILR = if (targetDate != null) {
            ChronoUnit.DAYS.between(today, targetDate).coerceAtLeast(0L)
        } else {
            0L
        }

        // Count only actual absent days between effectiveArrivalDate and today (never subtract future trips)
        val totalAbsenceDaysPostArrival = if (!effectiveArrivalDate.isAfter(today)) {
            countDaysInWindow(mergedRanges, effectiveArrivalDate, today)
        } else {
            0L
        }
        val daysSinceArrival = ChronoUnit.DAYS.between(effectiveArrivalDate, today).coerceAtLeast(0L)
        val totalDaysInUK = (daysSinceArrival - totalAbsenceDaysPostArrival).coerceAtLeast(0L)

        val isStudentOrNoDirect = profile.visaType?.yearsToILR == 0

        return ComplianceStatus(
            totalAbsencesLast12Months = currentAbsences,
            peakAbsencesAny12Months = peakAbsences,
            peakWindowStart = peakWindowStart,
            isAtRisk = (peakAbsences > 150L) || (resetTripEnd != null),
            daysToFiveYears = daysToILR,
            statusMessage = when {
                isStudentOrNoDirect -> "No Direct ILR (${profile.visaType.displayName})"
                resetTripEnd != null -> "Clock Reset (Long Absence)"
                peakAbsences > 180L -> "Limit Breached ($peakAbsences days)"
                peakAbsences > 150L -> "Near Limit (Warning)"
                else -> "On Track"
            },
            totalDaysInUK = totalDaysInUK,
            clockResetDate = resetTripEnd,
            targetIlrDate = targetDate,
            earliestApplicationDate = targetDate?.minusDays(28),
        )
    }

    private fun buildMergedAbsentRanges(
        trips: List<Trip>,
        arrivalDate: LocalDate,
        today: LocalDate,
    ): List<AbsentRange> {
        val rawRanges = trips.mapNotNull { trip ->
            val effectiveEnd = if (trip.isReturnPending) maxOf(today, trip.startDate) else trip.endDate
            val absentStart = trip.startDate.plusDays(1)
            val absentEnd = effectiveEnd.minusDays(1)
            if (absentStart.isAfter(absentEnd) || absentEnd.isBefore(arrivalDate)) {
                null
            } else {
                AbsentRange(
                    start = maxOf(absentStart, arrivalDate),
                    endInclusive = absentEnd,
                )
            }
        }.sortedWith(compareBy<AbsentRange> { it.start }.thenBy { it.endInclusive })

        if (rawRanges.isEmpty()) return emptyList()

        val merged = mutableListOf<AbsentRange>()
        var current = rawRanges.first()
        for (i in 1 until rawRanges.size) {
            val next = rawRanges[i]
            if (!next.start.isAfter(current.endInclusive.plusDays(1))) {
                current = current.copy(endInclusive = maxOf(current.endInclusive, next.endInclusive))
            } else {
                merged.add(current)
                current = next
            }
        }
        merged.add(current)
        return merged
    }

    private fun countDaysInWindow(
        mergedRanges: List<AbsentRange>,
        windowStart: LocalDate,
        windowEndInclusive: LocalDate,
    ): Long {
        if (windowStart.isAfter(windowEndInclusive) || mergedRanges.isEmpty()) return 0L
        var total = 0L
        for (range in mergedRanges) {
            if (range.endInclusive.isBefore(windowStart)) continue
            if (range.start.isAfter(windowEndInclusive)) break
            val overlapStart = maxOf(range.start, windowStart)
            val overlapEnd = minOf(range.endInclusive, windowEndInclusive)
            if (!overlapStart.isAfter(overlapEnd)) {
                total += ChronoUnit.DAYS.between(overlapStart, overlapEnd) + 1L
            }
        }
        return total
    }
}

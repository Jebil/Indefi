package com.jebil.ukilrtracker.ui.models

import com.jebil.ukilrtracker.data.entity.Absence
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val ABSENCE_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy")

data class AbsenceUiModel(
    val id: Long,
    val tripName: String,
    val dateRange: String,
    val durationText: String,
    val isOngoing: Boolean,
    val isPartial: Boolean,
    val isFirstArrival: Boolean,
    val hasDeparture: Boolean,
    val startDate: LocalDate? = null,
    val endDate: LocalDate? = null,
    val evidenceIds: List<Long> = emptyList(),
    val gapDaysText: String? = null,
    val purpose: String? = null
)

fun formatCountdownHuman(days: Long): String {
    return when {
        days <= 0L -> "Target Reached"
        days >= 365L -> {
            val years = days / 365L
            val months = ((days % 365L) / 30L).coerceAtMost(11L)
            if (months > 0L) "${years}y ${months}m" else "${years}y"
        }
        days >= 60L -> {
            val months = days / 30L
            val remDays = days % 30L
            if (remDays > 0L) "${months}m ${remDays}d" else "${months}m"
        }
        else -> "${days}d"
    }
}

fun Absence.toUiModel(isFirstArrival: Boolean, nextAbsence: Absence? = null): AbsenceUiModel {
    val today = LocalDate.now()

    val sDate = departureDate ?: returnDate ?: today
    val eDate = if (isOngoing) today else (returnDate ?: today)
    val duration = maxOf(0L, ChronoUnit.DAYS.between(sDate, eDate) - 1L)

    val depPort = departurePort?.takeIf { it.isNotBlank() }
    val retPort = returnPort?.takeIf { it.isNotBlank() }
    val overDest = overseasDest?.takeIf { it.isNotBlank() }
    val overOrig = overseasOrigin?.takeIf { it.isNotBlank() }

    val name = when {
        depPort != null && retPort != null -> {
            val route = mutableListOf<String>()
            route.add(depPort)
            overDest?.let { route.add(it) }
            route.addAll(intermediateStops.filter { it.isNotBlank() })
            route.add(retPort)
            route.distinct().joinToString(" → ")
        }
        depPort != null && overDest != null -> "$depPort → $overDest"
        overOrig != null && retPort != null -> "$overOrig → $retPort"
        overDest != null || overOrig != null -> {
            val dest = overDest ?: overOrig
            "UK → $dest"
        }
        depPort != null -> "Departure from $depPort"
        retPort != null -> "Arrival at $retPort"
        departureDate == null && returnDate != null -> "Initial Arrival in UK"
        else -> "Manual Residency Gap"
    }

    val range = when {
        isOngoing -> "${sDate.format(ABSENCE_DATE_FORMATTER)} - Present"
        departureDate == null -> "Arrived ${returnDate?.format(ABSENCE_DATE_FORMATTER) ?: "Unknown"}"
        departureDate == returnDate -> departureDate.format(ABSENCE_DATE_FORMATTER)
        else -> "${departureDate.format(ABSENCE_DATE_FORMATTER)} - ${returnDate?.format(ABSENCE_DATE_FORMATTER) ?: "Present"}"
    }

    val gapText = if (nextAbsence != null && returnDate != null && nextAbsence.departureDate != null) {
        val gap = maxOf(0L, ChronoUnit.DAYS.between(returnDate, nextAbsence.departureDate) - 1L)
        if (gap > 0) "$gap whole days in UK" else null
    } else null

    return AbsenceUiModel(
        id = id,
        tripName = name,
        dateRange = range,
        durationText = "${duration}d",
        isOngoing = isOngoing,
        isPartial = isPartial,
        isFirstArrival = isFirstArrival,
        hasDeparture = departureDate != null,
        startDate = departureDate,
        endDate = returnDate,
        evidenceIds = evidenceIds,
        gapDaysText = gapText,
        purpose = purpose?.trim()?.ifBlank { null }
    )
}

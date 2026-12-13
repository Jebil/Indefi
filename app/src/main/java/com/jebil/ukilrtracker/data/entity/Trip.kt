package com.jebil.ukilrtracker.data.entity

import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class Trip(
    val id: Long = 0,
    val profileId: Long,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val origin: String? = null,
    val destination: String? = null,
    val returnPort: String? = null,
    val purpose: String? = null,
    val evidencePath: String? = null,
    val isReturnPending: Boolean = false
) {
    /**
     * UKVI Rule: The day of departure and day of arrival do NOT count as absences.
     * Only whole days spent entirely outside the UK are counted.
     * E.g., Leave Jan 1, Return Jan 3 -> 1 day absent (Jan 2).
     */
    val ukviAbsentDays: Long
        get() = maxOf(0L, ChronoUnit.DAYS.between(startDate, endDate) - 1L)
}

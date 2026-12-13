package com.jebil.ukilrtracker.ui.models

import com.jebil.ukilrtracker.data.entity.Absence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class AbsenceUiModelTest {

    @Test
    fun `toUiModel maps route, purpose, and UK gap days accurately`() {
        val first = Absence(
            id = 1L,
            profileId = 1L,
            departureDate = LocalDate.of(2024, 5, 1),
            departurePort = "London (LHR)",
            overseasDest = "Kochi (COK)",
            returnDate = LocalDate.of(2024, 5, 11),
            purpose = "  Holiday  "
        )
        val second = Absence(
            id = 2L,
            profileId = 1L,
            departureDate = LocalDate.of(2024, 5, 22),
            departurePort = "London (LHR)",
            overseasDest = "Paris (CDG)",
            returnDate = LocalDate.of(2024, 5, 25),
            purpose = "   "
        )

        val firstUi = first.toUiModel(isFirstArrival = false, nextAbsence = second)
        assertEquals("London (LHR) → Kochi (COK)", firstUi.tripName)
        assertEquals("9d", firstUi.durationText)
        assertEquals("Holiday", firstUi.purpose)
        assertEquals("10 whole days in UK", firstUi.gapDaysText)

        val secondUi = second.toUiModel(isFirstArrival = false, nextAbsence = null)
        assertEquals("London (LHR) → Paris (CDG)", secondUi.tripName)
        assertNull(secondUi.purpose)
        assertNull(secondUi.gapDaysText)
    }

    @Test
    fun `formatCountdownHuman formats days, months, years, and zero cleanly`() {
        assertEquals("Target Reached", formatCountdownHuman(0L))
        assertEquals("Target Reached", formatCountdownHuman(-5L))
        assertEquals("45d", formatCountdownHuman(45L))
        assertEquals("2m", formatCountdownHuman(60L))
        assertEquals("2m 15d", formatCountdownHuman(75L))
        assertEquals("1y", formatCountdownHuman(365L))
        assertEquals("1y 1m", formatCountdownHuman(400L))
        assertEquals("5y", formatCountdownHuman(1825L))
    }
}

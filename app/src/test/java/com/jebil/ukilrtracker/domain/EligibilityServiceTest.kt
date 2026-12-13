package com.jebil.ukilrtracker.domain

import com.jebil.ukilrtracker.data.entity.Profile
import com.jebil.ukilrtracker.data.entity.Trip
import com.jebil.ukilrtracker.data.entity.VisaType
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class EligibilityServiceTest {

    private lateinit var eligibilityService: EligibilityService

    @Before
    fun setUp() {
        eligibilityService = EligibilityService()
    }

    @Test
    fun `calculateCompliance with null arrival date returns pending status`() {
        val profile = Profile(id = 1, name = "John Doe", dateOfArrival = null)
        val status = eligibilityService.calculateCompliance(emptyList(), profile)

        assertEquals(0L, status.totalAbsencesLast12Months)
        assertEquals(0L, status.peakAbsencesAny12Months)
        assertTrue(status.isAtRisk)
        assertEquals("Pending first UK arrival scan", status.statusMessage)
    }

    @Test
    fun `calculateCompliance with short trip calculates UKVI absent days correctly`() {
        val today = LocalDate.now()
        val arrivalDate = today.minusYears(2)
        val profile = Profile(id = 1, name = "Jane Smith", dateOfArrival = arrivalDate, visaType = VisaType.SKILLED_WORKER)

        // Trip: Left Jan 1, Returned Jan 10 -> 8 whole absent days
        val trip = Trip(
            id = 1,
            profileId = 1,
            startDate = today.minusMonths(3),
            endDate = today.minusMonths(3).plusDays(9)
        )

        val status = eligibilityService.calculateCompliance(listOf(trip), profile)

        assertEquals(8L, status.totalAbsencesLast12Months)
        assertEquals(8L, status.peakAbsencesAny12Months)
        assertFalse(status.isAtRisk)
        assertEquals("On Track", status.statusMessage)
    }

    @Test
    fun `calculateCompliance with peak absences above 150 flags near limit warning`() {
        val today = LocalDate.now()
        val arrivalDate = today.minusYears(2)
        val profile = Profile(id = 1, name = "Near Limit User", dateOfArrival = arrivalDate, visaType = VisaType.SKILLED_WORKER)

        // Trip of 160 absent days (Left day 0, returned day 161)
        val trip = Trip(
            id = 1,
            profileId = 1,
            startDate = today.minusMonths(6),
            endDate = today.minusMonths(6).plusDays(161)
        )

        val status = eligibilityService.calculateCompliance(listOf(trip), profile)

        assertEquals(160L, status.peakAbsencesAny12Months)
        assertTrue(status.isAtRisk)
        assertEquals("Near Limit (Warning)", status.statusMessage)
    }

    @Test
    fun `calculateCompliance with trip exceeding 180 days triggers clock reset`() {
        val today = LocalDate.now()
        val arrivalDate = today.minusYears(4)
        val profile = Profile(id = 1, name = "Reset User", dateOfArrival = arrivalDate, visaType = VisaType.SKILLED_WORKER)

        // Trip of 190 absent days
        val trip = Trip(
            id = 1,
            profileId = 1,
            startDate = today.minusYears(2),
            endDate = today.minusYears(2).plusDays(191)
        )

        val status = eligibilityService.calculateCompliance(listOf(trip), profile)

        assertTrue(status.isAtRisk)
        assertEquals("Clock Reset (Long Absence)", status.statusMessage)
        assertNotNull(status.clockResetDate)
        assertEquals(trip.endDate, status.clockResetDate)
    }

    @Test
    fun `calculateCompliance for student visa returns no direct ILR message`() {
        val today = LocalDate.now()
        val profile = Profile(id = 1, name = "Student User", dateOfArrival = today.minusYears(1), visaType = VisaType.STUDENT)

        val status = eligibilityService.calculateCompliance(emptyList(), profile)

        assertTrue(status.statusMessage.contains("No Direct ILR"))
    }

    @Test
    fun `calculateCompliance counts exact straddling days across 12-month boundary`() {
        val fixedClock = Clock.fixed(Instant.parse("2025-01-04T12:00:00Z"), ZoneOffset.UTC)
        val service = EligibilityService(fixedClock)
        val profile = Profile(
            id = 1,
            name = "Boundary User",
            dateOfArrival = LocalDate.of(2022, 1, 1),
            visaType = VisaType.SKILLED_WORKER
        )

        // Trip: 2024-01-01 to 2024-01-11 -> absent days are 2024-01-02..2024-01-10 (9 days).
        // Today is 2025-01-04, so last 12m window is [2024-01-05, 2025-01-04] -> 6 days (Jan 5..Jan 10).
        // Peak rolling 12m window starts 2024-01-02 -> all 9 days.
        val trip = Trip(
            id = 1,
            profileId = 1,
            startDate = LocalDate.of(2024, 1, 1),
            endDate = LocalDate.of(2024, 1, 11)
        )

        val status = service.calculateCompliance(listOf(trip), profile)

        assertEquals(6L, status.totalAbsencesLast12Months)
        assertEquals(9L, status.peakAbsencesAny12Months)
    }

    @Test
    fun `calculateCompliance handles leap year calendar 12-month window accurately`() {
        val fixedClock = Clock.fixed(Instant.parse("2024-03-01T12:00:00Z"), ZoneOffset.UTC)
        val service = EligibilityService(fixedClock)
        val profile = Profile(
            id = 1,
            name = "Leap User",
            dateOfArrival = LocalDate.of(2022, 1, 1),
            visaType = VisaType.SKILLED_WORKER
        )

        // Trip: 2024-02-27 to 2024-03-02 -> absent days: Feb 28, Feb 29, Mar 1 (3 days)
        val trip = Trip(
            id = 1,
            profileId = 1,
            startDate = LocalDate.of(2024, 2, 27),
            endDate = LocalDate.of(2024, 3, 2)
        )

        val status = service.calculateCompliance(listOf(trip), profile)

        assertEquals(3L, status.totalAbsencesLast12Months)
        assertEquals(3L, status.peakAbsencesAny12Months)
    }

    @Test
    fun `calculateCompliance deduplicates overlapping trips`() {
        val fixedClock = Clock.fixed(Instant.parse("2025-06-01T12:00:00Z"), ZoneOffset.UTC)
        val service = EligibilityService(fixedClock)
        val profile = Profile(
            id = 1,
            name = "Overlap User",
            dateOfArrival = LocalDate.of(2023, 1, 1),
            visaType = VisaType.SKILLED_WORKER
        )

        // Overlapping trips: May 1..15 (absent May 2..14 = 13d) and May 10..20 (absent May 11..19 = 9d)
        // Union of absent days is May 2..19 = 18 days (not 13 + 9 = 22).
        val trip1 = Trip(id = 1, profileId = 1, startDate = LocalDate.of(2025, 5, 1), endDate = LocalDate.of(2025, 5, 15))
        val trip2 = Trip(id = 2, profileId = 1, startDate = LocalDate.of(2025, 5, 10), endDate = LocalDate.of(2025, 5, 20))

        val status = service.calculateCompliance(listOf(trip1, trip2), profile)

        assertEquals(18L, status.totalAbsencesLast12Months)
        assertEquals(18L, status.peakAbsencesAny12Months)
    }

    @Test
    fun `calculateCompliance detects multi-trip rolling 12-month breach above 180 days`() {
        val fixedClock = Clock.fixed(Instant.parse("2025-06-01T12:00:00Z"), ZoneOffset.UTC)
        val service = EligibilityService(fixedClock)
        val profile = Profile(
            id = 1,
            name = "Multi Breach User",
            dateOfArrival = LocalDate.of(2022, 1, 1),
            visaType = VisaType.SKILLED_WORKER
        )

        // Two separate trips within 12 months, each < 180d, sum = 190d
        val trip1 = Trip(id = 1, profileId = 1, startDate = LocalDate.of(2024, 7, 1), endDate = LocalDate.of(2024, 10, 10)) // 100d
        val trip2 = Trip(id = 2, profileId = 1, startDate = LocalDate.of(2024, 11, 1), endDate = LocalDate.of(2025, 1, 31)) // 90d

        val status = service.calculateCompliance(listOf(trip1, trip2), profile)

        assertEquals(190L, status.peakAbsencesAny12Months)
        assertTrue(status.isAtRisk)
        assertEquals("Limit Breached (190 days)", status.statusMessage)
    }

    @Test
    fun `calculateCompliance excludes pre-arrival trips and ignores future trips in totalDaysInUK`() {
        val fixedClock = Clock.fixed(Instant.parse("2025-01-11T12:00:00Z"), ZoneOffset.UTC)
        val service = EligibilityService(fixedClock)
        val profile = Profile(
            id = 1,
            name = "Arrival & Future User",
            dateOfArrival = LocalDate.of(2025, 1, 1),
            visaType = VisaType.SKILLED_WORKER
        )

        val preArrivalTrip = Trip(id = 1, profileId = 1, startDate = LocalDate.of(2024, 6, 1), endDate = LocalDate.of(2024, 9, 1))
        val futureTrip = Trip(id = 2, profileId = 1, startDate = LocalDate.of(2025, 2, 1), endDate = LocalDate.of(2025, 2, 11)) // 9d future

        val status = service.calculateCompliance(listOf(preArrivalTrip, futureTrip), profile)

        // Pre-arrival excluded from rolling peak; future trip included in peak simulation but not subtracted from totalDaysInUK
        assertEquals(9L, status.peakAbsencesAny12Months)
        assertEquals(0L, status.totalAbsencesLast12Months)
        assertEquals(10L, status.totalDaysInUK)
    }

    @Test
    fun `calculateCompliance resets clock on ongoing trip exceeding 180 days`() {
        val today = LocalDate.of(2025, 8, 1)
        val fixedClock = Clock.fixed(today.atStartOfDay().toInstant(ZoneOffset.UTC), ZoneOffset.UTC)
        val service = EligibilityService(fixedClock)
        val profile = Profile(
            id = 1,
            name = "Ongoing Reset User",
            dateOfArrival = LocalDate.of(2022, 1, 1),
            visaType = VisaType.SKILLED_WORKER
        )

        val ongoingTrip = Trip(
            id = 1,
            profileId = 1,
            startDate = LocalDate.of(2025, 1, 1),
            endDate = LocalDate.of(2025, 1, 1),
            isReturnPending = true
        )

        val status = service.calculateCompliance(listOf(ongoingTrip), profile)

        assertTrue(status.isAtRisk)
        assertEquals("Clock Reset (Long Absence)", status.statusMessage)
        assertEquals(today, status.clockResetDate)
    }

    @Test
    fun `calculateCompliance populates targetIlrDate and 28-day earliestApplicationDate accurately`() {
        val today = LocalDate.of(2025, 1, 1)
        val service = EligibilityService(Clock.fixed(today.atStartOfDay().toInstant(ZoneOffset.UTC), ZoneOffset.UTC))

        val skilledProfile = Profile(
            id = 1,
            name = "Skilled User",
            dateOfArrival = LocalDate.of(2022, 6, 15),
            visaType = VisaType.SKILLED_WORKER
        )
        val skilledStatus = service.calculateCompliance(emptyList(), skilledProfile)
        assertEquals(LocalDate.of(2027, 6, 15), skilledStatus.targetIlrDate)
        assertEquals(LocalDate.of(2027, 5, 18), skilledStatus.earliestApplicationDate)

        // Clock reset shifts target and 28-day application date to resetEnd + 5 years
        val longTrip = Trip(
            id = 1,
            profileId = 1,
            startDate = LocalDate.of(2023, 1, 1),
            endDate = LocalDate.of(2023, 8, 1)
        )
        val resetStatus = service.calculateCompliance(listOf(longTrip), skilledProfile)
        assertEquals(LocalDate.of(2028, 8, 1), resetStatus.targetIlrDate)
        assertEquals(LocalDate.of(2028, 7, 4), resetStatus.earliestApplicationDate)

        // Non-ILR visa has null targetIlrDate and null earliestApplicationDate
        val studentProfile = Profile(
            id = 2,
            name = "Student User",
            dateOfArrival = LocalDate.of(2023, 9, 1),
            visaType = VisaType.STUDENT
        )
        val studentStatus = service.calculateCompliance(emptyList(), studentProfile)
        assertNull(studentStatus.targetIlrDate)
        assertNull(studentStatus.earliestApplicationDate)
    }
}

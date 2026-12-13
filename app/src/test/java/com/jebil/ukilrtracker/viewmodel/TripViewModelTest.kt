package com.jebil.ukilrtracker.viewmodel

import com.jebil.ukilrtracker.data.dao.AbsenceDao
import com.jebil.ukilrtracker.data.dao.ProfileDao
import com.jebil.ukilrtracker.data.dao.TripEvidenceDao
import com.jebil.ukilrtracker.data.entity.Profile
import com.jebil.ukilrtracker.data.entity.Trip
import com.jebil.ukilrtracker.data.entity.VisaType
import com.jebil.ukilrtracker.data.repository.ProfileRepository
import com.jebil.ukilrtracker.data.repository.TripRepository
import com.jebil.ukilrtracker.domain.EligibilityService
import com.jebil.ukilrtracker.domain.ReconciliationService
import com.jebil.ukilrtracker.util.DetectedTrip
import com.jebil.ukilrtracker.util.ScanResult
import com.jebil.ukilrtracker.util.ScanType
import io.mockk.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class TripViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private val profileDao = mockk<ProfileDao>(relaxed = true)
    private val absenceDao = mockk<AbsenceDao>(relaxed = true)
    private val evidenceDao = mockk<TripEvidenceDao>(relaxed = true)
    private val reconService = mockk<ReconciliationService>(relaxed = true)

    private lateinit var profileRepo: ProfileRepository
    private lateinit var tripRepo: TripRepository
    private lateinit var eligibilityService: EligibilityService
    private lateinit var viewModel: TripViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        
        every { profileDao.getAllProfiles() } returns flowOf(emptyList())
        every { profileDao.getProfileById(any()) } returns flowOf(null)
        every { absenceDao.getAbsencesForProfile(any()) } returns flowOf(emptyList())
        every { evidenceDao.getEvidenceForProfile(any()) } returns flowOf(emptyList())

        profileRepo = ProfileRepository(profileDao)
        tripRepo = TripRepository(absenceDao, evidenceDao, profileDao, reconService)
        eligibilityService = EligibilityService()

        viewModel = TripViewModel(profileRepo, tripRepo, eligibilityService)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `setPendingScans and clearPendingScans updates state correctly`() {
        val result = ScanResult(
            trips = listOf(DetectedTrip(date = LocalDate.now(), location = "LHR", type = ScanType.ARRIVAL))
        )

        viewModel.setPendingScans(result)
        assertEquals(result, viewModel.pendingScans.value)

        viewModel.clearPendingScans()
        assertNull(viewModel.pendingScans.value)
    }

    @Test
    fun `simulateCompliance returns expected compliance result`() {
        val arrivalDate = LocalDate.now().minusYears(3)
        val profile = Profile(id = 1, name = "Test User", dateOfArrival = arrivalDate, visaType = VisaType.SKILLED_WORKER)

        val trip = Trip(
            id = 1,
            profileId = 1,
            startDate = LocalDate.now().minusMonths(2),
            endDate = LocalDate.now().minusMonths(2).plusDays(10)
        )

        val compliance = viewModel.simulateCompliance(listOf(trip), profile)

        assertEquals(9L, compliance.totalAbsencesLast12Months)
        assertFalse(compliance.isAtRisk)
        assertEquals("On Track", compliance.statusMessage)
    }

    @Test
    fun `appendPendingScans accumulates distinct trips and deduplicates repeats`() {
        val depDate = LocalDate.of(2024, 3, 1)
        val arrDate = LocalDate.of(2024, 3, 12)
        val trip1 = DetectedTrip(date = depDate, location = "London (LHR)", type = ScanType.DEPARTURE)
        val trip2 = DetectedTrip(date = arrDate, location = "Kochi (COK)", type = ScanType.ARRIVAL)

        viewModel.setPendingScans(ScanResult(trips = listOf(trip1), dates = listOf(depDate), type = ScanType.DEPARTURE))
        viewModel.appendPendingScans(
            ScanResult(trips = listOf(trip1, trip2), dates = listOf(depDate, arrDate), type = ScanType.ARRIVAL)
        )

        val pending = viewModel.pendingScans.value!!
        assertEquals(listOf(trip1, trip2), pending.trips)
        assertEquals(listOf(depDate, arrDate), pending.dates)
        assertEquals("London (LHR)", pending.origin)
    }

    @Test
    fun `updatePendingTrips replaces list and recalculates dates`() {
        val date1 = LocalDate.of(2024, 4, 2)
        val date2 = LocalDate.of(2024, 4, 20)
        val initial = DetectedTrip(date = date1, location = "London (LHR)", type = ScanType.DEPARTURE)
        val updated = DetectedTrip(date = date2, location = "Mumbai (BOM)", type = ScanType.ARRIVAL)

        viewModel.setPendingScans(ScanResult(trips = listOf(initial), dates = listOf(date1), type = ScanType.DEPARTURE))
        viewModel.updatePendingTrips(listOf(updated))

        val pending = viewModel.pendingScans.value!!
        assertEquals(listOf(updated), pending.trips)
        assertEquals(listOf(date2), pending.dates)
        assertEquals(ScanType.ARRIVAL, pending.type)
    }
}

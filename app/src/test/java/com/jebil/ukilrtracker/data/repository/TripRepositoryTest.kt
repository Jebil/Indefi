package com.jebil.ukilrtracker.data.repository

import com.jebil.ukilrtracker.data.dao.AbsenceDao
import com.jebil.ukilrtracker.data.dao.ProfileDao
import com.jebil.ukilrtracker.data.dao.TripEvidenceDao
import com.jebil.ukilrtracker.data.entity.Profile
import com.jebil.ukilrtracker.data.entity.TripEvidence
import com.jebil.ukilrtracker.domain.ReconciliationService
import com.jebil.ukilrtracker.util.AirportData
import com.jebil.ukilrtracker.util.DetectedTrip
import com.jebil.ukilrtracker.util.ScanResult
import com.jebil.ukilrtracker.util.ScanType
import io.mockk.*
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class TripRepositoryTest {

    private val absenceDao = mockk<AbsenceDao>(relaxed = true)
    private val evidenceDao = mockk<TripEvidenceDao>(relaxed = true)
    private val profileDao = mockk<ProfileDao>(relaxed = true)
    private val reconService = ReconciliationService()
    private lateinit var tripRepository: TripRepository

    private val jsonSource = """
        [
          {"iata_code": "DEL", "name": "Indira Gandhi International Airport", "municipality": "Delhi", "iso_country": "IN"},
          {"iata_code": "COK", "name": "Cochin International Airport", "municipality": "Kochi", "iso_country": "IN"},
          {"iata_code": "LHR", "name": "London Heathrow Airport", "municipality": "London", "iso_country": "GB"},
          {"iata_code": "GLA", "name": "Glasgow Airport", "municipality": "Glasgow", "iso_country": "GB"}
        ]
    """.trimIndent()

    @Before
    fun setup() {
        AirportData.loadAirportsFromJson(jsonSource)
        tripRepository = TripRepository(absenceDao, evidenceDao, profileDao, reconService)

        coEvery { profileDao.getProfileById(any()) } returns flowOf(Profile(1L, "Test", null))
        coEvery { evidenceDao.getEvidenceForProfile(any()) } returns flowOf(emptyList())
    }

    @After
    fun tearDown() {
        clearAllMocks()
    }

    @Test
    fun `addManualAbsence should strictly standardize locations, persist purpose, and produce completed absence`() = runBlocking {
        val profileId = 1L
        val startDate = LocalDate.of(2023, 5, 1)
        val endDate = LocalDate.of(2023, 5, 15)

        val storedEvidence = mutableListOf<TripEvidence>()
        var nextId = 1L
        coEvery { evidenceDao.insertEvidence(any()) } answers {
            val ev = firstArg<TripEvidence>().copy(id = nextId++)
            storedEvidence.add(ev)
            ev.id
        }
        every { evidenceDao.getEvidenceForProfile(profileId) } answers { flowOf(storedEvidence.toList()) }

        tripRepository.addManualAbsence(profileId, startDate, endDate, "LHR", "cochin intl airport", "Holiday")

        coVerify {
            absenceDao.replaceAbsences(profileId, match { absences ->
                absences.size == 1 &&
                    !absences.first().isOngoing &&
                    !absences.first().isPartial &&
                    absences.first().departureDate == startDate &&
                    absences.first().returnDate == endDate &&
                    absences.first().departurePort == "London (LHR)" &&
                    absences.first().overseasDest == "Kochi (COK)" &&
                    absences.first().purpose == "Holiday"
            })
        }
    }

    @Test
    fun `updateManualAbsence should preserve purpose and produce completed absence`() = runBlocking {
        val profileId = 1L
        val absenceId = 10L
        val storedEvidence = mutableListOf(
            TripEvidence(id = 1L, profileId = profileId, date = LocalDate.of(2023, 5, 1), location = "London (LHR)", type = ScanType.DEPARTURE, source = "MANUAL"),
            TripEvidence(id = 2L, profileId = profileId, date = LocalDate.of(2023, 5, 10), location = "Delhi (DEL)", type = ScanType.ARRIVAL, source = "MANUAL")
        )
        var nextId = 3L
        coEvery { absenceDao.getAbsenceById(absenceId) } returns flowOf(
            com.jebil.ukilrtracker.data.entity.Absence(
                id = absenceId,
                profileId = profileId,
                departureDate = LocalDate.of(2023, 5, 1),
                departurePort = "London (LHR)",
                overseasDest = "Delhi (DEL)",
                returnDate = LocalDate.of(2023, 5, 10),
                evidenceIds = listOf(1L, 2L)
            )
        )
        coEvery { evidenceDao.deleteEvidenceById(any()) } answers {
            val id = firstArg<Long>()
            storedEvidence.removeAll { it.id == id }
        }
        coEvery { evidenceDao.insertEvidence(any()) } answers {
            val ev = firstArg<TripEvidence>().copy(id = nextId++)
            storedEvidence.add(ev)
            ev.id
        }
        every { evidenceDao.getEvidenceForProfile(profileId) } answers { flowOf(storedEvidence.toList()) }

        tripRepository.updateManualAbsence(
            profileId = profileId,
            absenceId = absenceId,
            startDate = LocalDate.of(2023, 5, 1),
            endDate = LocalDate.of(2023, 5, 20),
            origin = "LHR",
            destination = "COK",
            purpose = "Family Visit"
        )

        coVerify {
            absenceDao.replaceAbsences(profileId, match { absences ->
                absences.size == 1 &&
                    !absences.first().isOngoing &&
                    absences.first().returnDate == LocalDate.of(2023, 5, 20) &&
                    absences.first().overseasDest == "Kochi (COK)" &&
                    absences.first().purpose == "Family Visit"
            })
        }
    }

    @Test
    fun `correlateAndSaveScan should replace absences by global reconciliation`() = runBlocking {
        val profileId = 1L
        val feb2021 = LocalDate.of(2021, 2, 1)

        val evidence1 = TripEvidence(id = 1, profileId = profileId, date = feb2021, location = "London (LHR)", type = ScanType.DEPARTURE)
        val evidence2 = TripEvidence(id = 2, profileId = profileId, date = feb2021.plusDays(10), location = "Glasgow (GLA)", type = ScanType.ARRIVAL)

        coEvery { evidenceDao.getEvidenceForProfile(profileId) } returns flowOf(listOf(evidence1, evidence2))

        tripRepository.correlateAndSaveScan(profileId, DetectedTrip(date = feb2021.plusDays(10), location = "GLA", type = ScanType.ARRIVAL))

        coVerify {
            absenceDao.replaceAbsences(profileId, match { list ->
                list.any { it.departurePort == "London (LHR)" && it.returnPort == "Glasgow (GLA)" }
            })
        }
    }

    @Test
    fun `correlateAndSaveScan should unify a complete absence cycle with correct duration`() = runBlocking {
        val profileId = 1L
        val departUk = LocalDate.of(2023, 6, 1)
        val arriveOverseas = departUk.plusDays(1)
        val departOverseas = arriveOverseas.plusDays(10)
        val returnUk = departOverseas.plusDays(1)

        val ev1 = TripEvidence(id = 1, profileId = profileId, date = departUk, location = "London (LHR)", type = ScanType.DEPARTURE)
        val ev2 = TripEvidence(id = 2, profileId = profileId, date = arriveOverseas, location = "Kochi (COK)", type = ScanType.ARRIVAL)
        val ev3 = TripEvidence(id = 3, profileId = profileId, date = departOverseas, location = "Kochi (COK)", type = ScanType.DEPARTURE)
        val ev4 = TripEvidence(id = 4, profileId = profileId, date = returnUk, location = "Glasgow (GLA)", type = ScanType.ARRIVAL)

        coEvery { evidenceDao.getEvidenceForProfile(profileId) } returns flowOf(listOf(ev1, ev2, ev3, ev4))

        tripRepository.correlateAndSaveScan(profileId, DetectedTrip(returnUk, "GLA", ScanType.ARRIVAL))

        coVerify {
            absenceDao.replaceAbsences(profileId, match { list ->
                list.any { it.departurePort == "London (LHR)" && it.returnPort == "Glasgow (GLA)" && !it.isOngoing }
            })
        }
    }

    @Test
    fun `saveScansBatch should insert all evidence and reconcile once`() = runBlocking {
        val profileId = 1L
        val date1 = LocalDate.of(2023, 1, 10)
        val date2 = LocalDate.of(2023, 1, 20)

        val scan1 = DetectedTrip(date = date1, location = "LHR", type = ScanType.DEPARTURE)
        val scan2 = DetectedTrip(date = date2, location = "GLA", type = ScanType.ARRIVAL)

        coEvery { evidenceDao.getEvidenceForProfile(profileId) } returns flowOf(emptyList())

        tripRepository.saveScansBatch(profileId, listOf(scan1, scan2))

        coVerify(exactly = 2) { evidenceDao.insertEvidence(any()) }
        coVerify(exactly = 1) { absenceDao.replaceAbsences(profileId, any()) }
    }

    @Test
    fun `correlateAndSaveScan should automatically sync earliest UK arrival to profile when null`() = runBlocking {
        val profileId = 1L
        val earlyArrival = LocalDate.of(2020, 1, 15)
        val laterArrival = LocalDate.of(2021, 5, 20)

        val ev1 = TripEvidence(profileId = profileId, date = laterArrival, location = "London (LHR)", type = ScanType.ARRIVAL)
        val ev2 = TripEvidence(profileId = profileId, date = earlyArrival, location = "Glasgow (GLA)", type = ScanType.ARRIVAL)

        coEvery { profileDao.getProfileById(profileId) } returns flowOf(Profile(profileId, "Test User", null))
        coEvery { evidenceDao.getEvidenceForProfile(profileId) } returns flowOf(listOf(ev1, ev2))

        tripRepository.correlateAndSaveScan(profileId, DetectedTrip(earlyArrival, "GLA", ScanType.ARRIVAL))

        coVerify {
            profileDao.updateArrivalDate(profileId, earlyArrival)
        }
    }

    @Test
    fun `correlateAndSaveScan should NOT overwrite existing profile arrival date`() = runBlocking {
        val profileId = 1L
        val manualArrival = LocalDate.of(2019, 10, 1)
        val scannedArrival = LocalDate.of(2020, 1, 15)

        val ev = TripEvidence(profileId = profileId, date = scannedArrival, location = "Glasgow (GLA)", type = ScanType.ARRIVAL)

        coEvery { profileDao.getProfileById(profileId) } returns flowOf(Profile(profileId, "Test User", manualArrival))
        coEvery { evidenceDao.getEvidenceForProfile(profileId) } returns flowOf(listOf(ev))

        tripRepository.correlateAndSaveScan(profileId, DetectedTrip(scannedArrival, "GLA", ScanType.ARRIVAL))

        coVerify(exactly = 0) {
            profileDao.updateArrivalDate(any(), any())
        }
    }

    @Test
    fun `correlateAndSaveScan should NOT update arrival date if scan is not UK arrival`() = runBlocking {
        val profileId = 1L
        val date = LocalDate.of(2023, 6, 1)
        val ev = TripEvidence(profileId = profileId, date = date, location = "Kochi (COK)", type = ScanType.ARRIVAL)

        coEvery { profileDao.getProfileById(profileId) } returns flowOf(Profile(profileId, "Test User", null))
        coEvery { evidenceDao.getEvidenceForProfile(profileId) } returns flowOf(listOf(ev))

        tripRepository.correlateAndSaveScan(profileId, DetectedTrip(date, "COK", ScanType.ARRIVAL))

        coVerify(exactly = 0) {
            profileDao.updateArrivalDate(any(), any())
        }
    }

    @Test
    fun `reprocessEvidence fixes misread date removes duplicate border rows and reconciles`() = runBlocking {
        val profileId = 1L
        val profileArrival = LocalDate.of(2022, 3, 10)
        val stampA = File.createTempFile("stamp_a_", ".jpg")
        val stampB = File.createTempFile("stamp_b_", ".jpg")
        val manualFile = File.createTempFile("stamp_manual_", ".jpg")

        try {
            val evBadYear = TripEvidence(
                id = 8L,
                profileId = profileId,
                date = LocalDate.of(2005, 6, 5),
                location = "Glasgow (GLA)",
                type = ScanType.ARRIVAL,
                source = "SCAN",
                imagePath = stampA.absolutePath
            )
            val evDup1 = TripEvidence(
                id = 5L,
                profileId = profileId,
                date = LocalDate.of(2022, 11, 20),
                location = "Glasgow (GLA)",
                type = ScanType.ARRIVAL,
                source = "SCAN",
                imagePath = stampB.absolutePath
            )
            val evDup2 = TripEvidence(
                id = 6L,
                profileId = profileId,
                date = LocalDate.of(2022, 11, 20),
                location = "Kochi (COK)",
                type = ScanType.ARRIVAL,
                source = "SCAN",
                imagePath = stampB.absolutePath
            )
            val evManual = TripEvidence(
                id = 12L,
                profileId = profileId,
                date = LocalDate.of(2024, 1, 10),
                location = "London (LHR)",
                type = ScanType.DEPARTURE,
                source = "MANUAL",
                imagePath = manualFile.absolutePath
            )

            val storedEvidence = mutableListOf(evDup1, evDup2, evBadYear, evManual)
            coEvery { profileDao.getProfileById(profileId) } returns flowOf(Profile(profileId, "Test", profileArrival))
            every { evidenceDao.getEvidenceForProfile(profileId) } answers { flowOf(storedEvidence.toList()) }
            coEvery { evidenceDao.updateEvidence(any()) } answers {
                val updated = firstArg<TripEvidence>()
                val idx = storedEvidence.indexOfFirst { it.id == updated.id }
                if (idx >= 0) storedEvidence[idx] = updated
            }
            coEvery { evidenceDao.deleteEvidenceById(any()) } answers {
                val id = firstArg<Long>()
                storedEvidence.removeAll { it.id == id }
            }

            val progressEvents = mutableListOf<Pair<Int, Int>>()
            val summary = tripRepository.reprocessEvidence(
                profileId = profileId,
                onProgress = { processed, total -> progressEvents.add(processed to total) },
                analyzeImageFile = { file, arrival ->
                    assertEquals(profileArrival, arrival)
                    when (file.absolutePath) {
                        stampA.absolutePath -> ScanResult(
                            trips = listOf(
                                DetectedTrip(
                                    date = LocalDate.of(2023, 6, 5),
                                    location = "GLA",
                                    type = ScanType.ARRIVAL
                                )
                            )
                        )
                        stampB.absolutePath -> ScanResult(
                            trips = listOf(
                                DetectedTrip(
                                    date = LocalDate.of(2022, 11, 20),
                                    location = "GLA",
                                    type = ScanType.ARRIVAL
                                )
                            )
                        )
                        else -> null
                    }
                }
            )

            assertEquals(RescanSummary(imagesScanned = 2, updatedCount = 1, removedDuplicatesCount = 1), summary)
            assertEquals(listOf(0 to 2, 1 to 2, 2 to 2), progressEvents)

            coVerify(exactly = 1) {
                evidenceDao.updateEvidence(
                    evBadYear.copy(
                        date = LocalDate.of(2023, 6, 5),
                        location = "Glasgow (GLA)",
                        type = ScanType.ARRIVAL
                    )
                )
            }
            coVerify(exactly = 1) { evidenceDao.deleteEvidenceById(evDup2.id) }
            coVerify(exactly = 0) { evidenceDao.deleteEvidenceById(evManual.id) }
            coVerify(exactly = 1) { absenceDao.replaceAbsences(profileId, any()) }
        } finally {
            stampA.delete()
            stampB.delete()
            manualFile.delete()
        }
    }

    @Test
    fun `reprocessEvidence heals suspicious UK arrival year using unmatched same-day overseas departure`() = runBlocking {
        val profileId = 1L
        val profileArrival = LocalDate.of(2022, 3, 10)
        val stampGla = File.createTempFile("stamp_gla_", ".jpg")

        try {
            val evArrIndia = TripEvidence(
                id = 2L,
                profileId = profileId,
                date = LocalDate.of(2023, 5, 12),
                location = "Kochi (COK)",
                type = ScanType.ARRIVAL,
                source = "SCAN"
            )
            val evDepIndia = TripEvidence(
                id = 9L,
                profileId = profileId,
                date = LocalDate.of(2023, 6, 5),
                location = "Kochi (COK)",
                type = ScanType.DEPARTURE,
                source = "SCAN"
            )
            val evBadGla = TripEvidence(
                id = 8L,
                profileId = profileId,
                date = LocalDate.of(2003, 6, 5),
                location = "Glasgow (GLA)",
                type = ScanType.ARRIVAL,
                source = "SCAN",
                imagePath = stampGla.absolutePath
            )

            val storedEvidence = mutableListOf(evArrIndia, evDepIndia, evBadGla)
            every { profileDao.getProfileById(profileId) } returns flowOf(Profile(profileId, "Test", profileArrival))
            every { evidenceDao.getEvidenceForProfile(profileId) } answers { flowOf(storedEvidence.toList()) }
            coEvery { evidenceDao.updateEvidence(any()) } answers {
                val updated = firstArg<TripEvidence>()
                val idx = storedEvidence.indexOfFirst { it.id == updated.id }
                if (idx >= 0) storedEvidence[idx] = updated
            }

            val summary = tripRepository.reprocessEvidence(
                profileId = profileId,
                analyzeImageFile = { _, _ ->
                    // Simulated blotted image where AI still returns 2003-06-05
                    ScanResult(
                        trips = listOf(
                            DetectedTrip(
                                date = LocalDate.of(2003, 6, 5),
                                location = "GLA",
                                type = ScanType.ARRIVAL,
                                confidence = 0.4f
                            )
                        )
                    )
                }
            )

            assertEquals(RescanSummary(imagesScanned = 1, updatedCount = 1, removedDuplicatesCount = 0, suspiciousCount = 0), summary)
            coVerify {
                absenceDao.replaceAbsences(profileId, match { absences ->
                    absences.size == 1 &&
                        !absences.first().isOngoing &&
                        !absences.first().isPartial &&
                        absences.first().departureDate == LocalDate.of(2023, 5, 12) &&
                        absences.first().returnDate == LocalDate.of(2023, 6, 5) &&
                        absences.first().returnPort == "Glasgow (GLA)"
                })
            }
        } finally {
            stampGla.delete()
        }
    }

    @Test
    fun `reprocessEvidence does not overwrite existing plausible date with suspicious date`() = runBlocking {
        val profileId = 1L
        val profileArrival = LocalDate.of(2022, 3, 10)
        val stampGla = File.createTempFile("stamp_keep_", ".jpg")

        try {
            val evPlausibleGla = TripEvidence(
                id = 8L,
                profileId = profileId,
                date = LocalDate.of(2023, 6, 5),
                location = "Glasgow (GLA)",
                type = ScanType.ARRIVAL,
                source = "SCAN",
                imagePath = stampGla.absolutePath
            )
            every { profileDao.getProfileById(profileId) } returns flowOf(Profile(profileId, "Test", profileArrival))
            every { evidenceDao.getEvidenceForProfile(profileId) } returns flowOf(listOf(evPlausibleGla))

            val summary = tripRepository.reprocessEvidence(
                profileId = profileId,
                analyzeImageFile = { _, _ ->
                    ScanResult(
                        trips = listOf(
                            DetectedTrip(
                                date = LocalDate.of(2003, 6, 5),
                                location = "GLA",
                                type = ScanType.ARRIVAL,
                                confidence = 0.4f
                            )
                        )
                    )
                }
            )

            assertEquals(RescanSummary(imagesScanned = 1, updatedCount = 0, removedDuplicatesCount = 0, suspiciousCount = 0), summary)
            coVerify(exactly = 0) { evidenceDao.updateEvidence(any()) }
        } finally {
            stampGla.delete()
        }
    }

    @Test
    fun `reprocessEvidence heals suspicious pre-arrival overseas arrival using orphaned overseas departure`() = runBlocking {
        val profileId = 1L
        val profileArrival = LocalDate.of(2022, 3, 10)
        val stampCokArr = File.createTempFile("stamp_cok_arr_", ".jpg")

        try {
            val evBadCokArr = TripEvidence(
                id = 33L,
                profileId = profileId,
                date = LocalDate.of(2022, 2, 14),
                location = "Kochi (COK)",
                type = ScanType.ARRIVAL,
                source = "SCAN",
                imagePath = stampCokArr.absolutePath
            )
            val evInitDep = TripEvidence(
                id = 29L,
                profileId = profileId,
                date = LocalDate.of(2022, 3, 10),
                location = "Kochi (COK)",
                type = ScanType.DEPARTURE,
                source = "SCAN"
            )
            val evInitUk = TripEvidence(
                id = 32L,
                profileId = profileId,
                date = LocalDate.of(2022, 3, 10),
                location = "London (LHR)",
                type = ScanType.ARRIVAL,
                source = "SCAN"
            )
            val evOrphanCokDep = TripEvidence(
                id = 26L,
                profileId = profileId,
                date = LocalDate.of(2025, 3, 2),
                location = "Kochi (COK)",
                type = ScanType.DEPARTURE,
                source = "SCAN"
            )

            val storedEvidence = mutableListOf(evBadCokArr, evInitDep, evInitUk, evOrphanCokDep)
            every { profileDao.getProfileById(profileId) } returns flowOf(Profile(profileId, "Test User", profileArrival))
            every { evidenceDao.getEvidenceForProfile(profileId) } answers { flowOf(storedEvidence.toList()) }
            coEvery { evidenceDao.updateEvidence(any()) } answers {
                val updated = firstArg<TripEvidence>()
                val idx = storedEvidence.indexOfFirst { it.id == updated.id }
                if (idx >= 0) storedEvidence[idx] = updated
            }

            val summary = tripRepository.reprocessEvidence(
                profileId = profileId,
                analyzeImageFile = { _, _ ->
                    ScanResult(
                        trips = listOf(
                            DetectedTrip(
                                date = LocalDate.of(2022, 2, 14),
                                location = "COK",
                                type = ScanType.ARRIVAL,
                                confidence = 0.4f
                            )
                        )
                    )
                }
            )

            assertEquals(RescanSummary(imagesScanned = 1, updatedCount = 1, removedDuplicatesCount = 0, suspiciousCount = 0), summary)
            coVerify {
                absenceDao.replaceAbsences(profileId, match { absences ->
                    absences.size == 1 &&
                        !absences.first().isOngoing &&
                        !absences.first().isPartial &&
                        absences.first().departureDate == LocalDate.of(2025, 2, 14) &&
                        absences.first().returnDate == LocalDate.of(2025, 3, 2)
                })
            }
        } finally {
            stampCokArr.delete()
        }
    }

    @Test
    fun `reprocessEvidence heals dropped day tens digit on UK arrival when matching orphaned overseas departure exists`() = runBlocking {
        val profileId = 1L
        val profileArrival = LocalDate.of(2022, 3, 10)
        val stampEdi = File.createTempFile("stamp_edi_", ".jpg")

        try {
            val evArrIndia = TripEvidence(
                id = 10L,
                profileId = profileId,
                date = LocalDate.of(2023, 10, 10),
                location = "Kochi (COK)",
                type = ScanType.ARRIVAL,
                source = "SCAN"
            )
            val evBadEdi = TripEvidence(
                id = 11L,
                profileId = profileId,
                date = LocalDate.of(2024, 3, 4),
                location = "Edinburgh (EDI)",
                type = ScanType.ARRIVAL,
                source = "SCAN",
                imagePath = stampEdi.absolutePath
            )
            val evDepIndia = TripEvidence(
                id = 12L,
                profileId = profileId,
                date = LocalDate.of(2024, 3, 24),
                location = "Kochi (COK)",
                type = ScanType.DEPARTURE,
                source = "SCAN"
            )

            val storedEvidence = mutableListOf(evArrIndia, evBadEdi, evDepIndia)
            every { profileDao.getProfileById(profileId) } returns flowOf(Profile(profileId, "Test User", profileArrival))
            every { evidenceDao.getEvidenceForProfile(profileId) } answers { flowOf(storedEvidence.toList()) }
            coEvery { evidenceDao.updateEvidence(any()) } answers {
                val updated = firstArg<TripEvidence>()
                val idx = storedEvidence.indexOfFirst { it.id == updated.id }
                if (idx >= 0) storedEvidence[idx] = updated
            }

            val summary = tripRepository.reprocessEvidence(
                profileId = profileId,
                analyzeImageFile = { _, _ ->
                    ScanResult(
                        trips = listOf(
                            DetectedTrip(
                                date = LocalDate.of(2024, 3, 4),
                                location = "Edinburgh (EDI)",
                                type = ScanType.ARRIVAL
                            )
                        )
                    )
                }
            )

            assertEquals(RescanSummary(imagesScanned = 1, updatedCount = 1, removedDuplicatesCount = 0, suspiciousCount = 0), summary)
            coVerify {
                absenceDao.replaceAbsences(profileId, match { absences ->
                    absences.size == 1 &&
                        !absences.first().isOngoing &&
                        !absences.first().isPartial &&
                        absences.first().departureDate == LocalDate.of(2023, 10, 10) &&
                        absences.first().returnDate == LocalDate.of(2024, 3, 24) &&
                        absences.first().returnPort == "Edinburgh (EDI)"
                })
            }
        } finally {
            stampEdi.delete()
        }
    }
}

package com.jebil.ukilrtracker.domain

import com.jebil.ukilrtracker.data.entity.TripEvidence
import com.jebil.ukilrtracker.util.ScanType
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

class ReconciliationServiceTest {

    private lateinit var reconService: ReconciliationService

    @Before
    fun setUp() {
        reconService = ReconciliationService()
    }

    @Test
    fun `reconcile with empty list returns empty absences`() {
        val absences = reconService.reconcile(profileId = 1, evidenceList = emptyList())
        assertTrue(absences.isEmpty())
    }

    @Test
    fun `reconcile pairs outbound UK departure and inbound UK arrival correctly`() {
        val departure = TripEvidence(
            id = 1,
            profileId = 1,
            date = LocalDate.of(2023, 5, 1),
            location = "London (LHR)",
            type = ScanType.DEPARTURE
        )
        val arrival = TripEvidence(
            id = 2,
            profileId = 1,
            date = LocalDate.of(2023, 5, 20),
            location = "London (LHR)",
            type = ScanType.ARRIVAL
        )

        val absences = reconService.reconcile(1, listOf(departure, arrival))

        assertEquals(1, absences.size)
        val absence = absences.first()
        assertEquals(LocalDate.of(2023, 5, 1), absence.departureDate)
        assertEquals(LocalDate.of(2023, 5, 20), absence.returnDate)
        assertFalse(absence.isOngoing)
        assertFalse(absence.isPartial)
    }

    @Test
    fun `reconcile treats arrival with null location after overseas stay as UK return`() {
        // Manual entry or scan without location string
        val overseasArrival = TripEvidence(
            id = 1,
            profileId = 1,
            date = LocalDate.of(2024, 6, 12),
            location = "Kochi (COK)",
            type = ScanType.ARRIVAL
        )
        val overseasDeparture = TripEvidence(
            id = 2,
            profileId = 1,
            date = LocalDate.of(2024, 7, 4),
            location = "Kochi (COK)",
            type = ScanType.DEPARTURE
        )
        val ukArrivalNullLocation = TripEvidence(
            id = 3,
            profileId = 1,
            date = LocalDate.of(2024, 7, 4),
            location = null,
            type = ScanType.ARRIVAL
        )

        val absences = reconService.reconcile(1, listOf(overseasArrival, overseasDeparture, ukArrivalNullLocation))

        assertEquals(1, absences.size)
        val absence = absences.first()
        assertEquals(LocalDate.of(2024, 6, 12), absence.departureDate)
        assertEquals(LocalDate.of(2024, 7, 4), absence.returnDate)
        assertFalse(absence.isOngoing)
        assertFalse(absence.isPartial)
    }

    @Test
    fun `reconcile completes long overseas trip with departure and arrival months later`() {
        val overseasArrival = TripEvidence(
            id = 1,
            profileId = 1,
            date = LocalDate.of(2022, 4, 5),
            location = "Kochi (COK)",
            type = ScanType.ARRIVAL
        )
        val overseasDeparture = TripEvidence(
            id = 2,
            profileId = 1,
            date = LocalDate.of(2022, 9, 15),
            location = "Kochi (COK)",
            type = ScanType.DEPARTURE
        )
        val ukArrival = TripEvidence(
            id = 3,
            profileId = 1,
            date = LocalDate.of(2022, 9, 15),
            location = "Glasgow (GLA)",
            type = ScanType.ARRIVAL
        )

        val absences = reconService.reconcile(1, listOf(overseasArrival, overseasDeparture, ukArrival))

        assertEquals(1, absences.size)
        val absence = absences.first()
        assertEquals(LocalDate.of(2022, 4, 5), absence.departureDate)
        assertEquals(LocalDate.of(2022, 9, 15), absence.returnDate)
        assertEquals("Glasgow (GLA)", absence.returnPort)
        assertFalse(absence.isOngoing)
        assertFalse(absence.isPartial)
    }

    @Test
    fun `reconcile separates multiple trips in different years without merging them`() {
        val trip1Arrival = TripEvidence(id = 1, profileId = 1, date = LocalDate.of(2021, 11, 1), location = "Kochi (COK)", type = ScanType.ARRIVAL)
        val trip1Departure = TripEvidence(id = 2, profileId = 1, date = LocalDate.of(2021, 11, 20), location = "Kochi (COK)", type = ScanType.DEPARTURE)

        val trip2Arrival = TripEvidence(id = 3, profileId = 1, date = LocalDate.of(2022, 11, 15), location = "Kochi (COK)", type = ScanType.ARRIVAL)
        val trip2Departure = TripEvidence(id = 4, profileId = 1, date = LocalDate.of(2022, 12, 3), location = "Kochi (COK)", type = ScanType.DEPARTURE)
        val trip2UkReturn = TripEvidence(id = 5, profileId = 1, date = LocalDate.of(2022, 12, 4), location = "London (LHR)", type = ScanType.ARRIVAL)

        val absences = reconService.reconcile(1, listOf(trip1Arrival, trip1Departure, trip2Arrival, trip2Departure, trip2UkReturn))

        assertEquals(2, absences.size)
        
        val firstAbsence = absences[0]
        assertEquals(LocalDate.of(2021, 11, 1), firstAbsence.departureDate)
        
        val secondAbsence = absences[1]
        assertEquals(LocalDate.of(2022, 11, 15), secondAbsence.departureDate)
        assertEquals(LocalDate.of(2022, 12, 4), secondAbsence.returnDate)
    }

    @Test
    fun `reconcile handles single UK departure as ongoing trip`() {
        val departure = TripEvidence(
            id = 1,
            profileId = 1,
            date = LocalDate.of(2023, 10, 1),
            location = "Manchester (MAN)",
            type = ScanType.DEPARTURE
        )

        val absences = reconService.reconcile(1, listOf(departure))

        assertEquals(1, absences.size)
        val absence = absences.first()
        assertEquals(LocalDate.of(2023, 10, 1), absence.departureDate)
        assertNull(absence.returnDate)
        assertTrue(absence.isOngoing)
    }

    @Test
    fun `isUk identifies UK locations accurately`() {
        assertTrue(reconService.isUk("London (LHR)"))
        assertTrue(reconService.isUk("Heathrow"))
        assertTrue(reconService.isUk("UNITED KINGDOM"))
        assertTrue(reconService.isUk("Glasgow (GLA)"))

        assertFalse(reconService.isUk("Dubai (DXB)"))
        assertFalse(reconService.isUk("Delhi (DEL)"))
        assertFalse(reconService.isUk("Kochi (COK)"))
        assertFalse(reconService.isUk("Paris (CDG)"))
    }

    @Test
    fun `isUk rejects substring false positives`() {
        val nonUkPlaces = listOf(
            "Phuket",
            "Fukuoka",
            "Ukraine",
            "Oman",
            "Manila",
            "Germany",
            "Romania",
            "Kathmandu",
            "Bangladesh",
            "Medina"
        )
        nonUkPlaces.forEach { place ->
            assertFalse("Expected '$place' not to be classified as UK", reconService.isUk(place))
        }
    }

    @Test
    fun `reconcile closes manual trip with overseas destination and preserves purpose`() {
        val departure = TripEvidence(
            id = 1,
            profileId = 1,
            date = LocalDate.of(2024, 5, 1),
            location = "London (LHR)",
            type = ScanType.DEPARTURE,
            source = "MANUAL",
            purpose = "Holiday"
        )
        val arrival = TripEvidence(
            id = 2,
            profileId = 1,
            date = LocalDate.of(2024, 5, 15),
            location = "Kochi (COK)",
            type = ScanType.ARRIVAL,
            source = "MANUAL",
            purpose = "Holiday"
        )

        val absences = reconService.reconcile(1, listOf(departure, arrival))

        assertEquals(1, absences.size)
        val absence = absences.first()
        assertFalse(absence.isOngoing)
        assertFalse(absence.isPartial)
        assertEquals(LocalDate.of(2024, 5, 1), absence.departureDate)
        assertEquals("London (LHR)", absence.departurePort)
        assertEquals("Kochi (COK)", absence.overseasDest)
        assertEquals(LocalDate.of(2024, 5, 15), absence.returnDate)
        assertNull(absence.returnPort)
        assertEquals("Holiday", absence.purpose)
    }

    @Test
    fun `reconcile closes manual trip with blank origin and overseas destination`() {
        val departure = TripEvidence(
            id = 1,
            profileId = 1,
            date = LocalDate.of(2024, 6, 1),
            location = null,
            type = ScanType.DEPARTURE,
            source = "MANUAL"
        )
        val arrival = TripEvidence(
            id = 2,
            profileId = 1,
            date = LocalDate.of(2024, 6, 10),
            location = "Kochi (COK)",
            type = ScanType.ARRIVAL,
            source = "MANUAL"
        )

        val absences = reconService.reconcile(1, listOf(departure, arrival))

        assertEquals(1, absences.size)
        val absence = absences.first()
        assertFalse(absence.isOngoing)
        assertFalse(absence.isPartial)
        assertEquals(LocalDate.of(2024, 6, 1), absence.departureDate)
        assertEquals(LocalDate.of(2024, 6, 10), absence.returnDate)
        assertEquals("Kochi (COK)", absence.overseasDest)
    }

    @Test
    fun `reconcile closes manual trip with UK destination as returnPort`() {
        val departure = TripEvidence(
            id = 1,
            profileId = 1,
            date = LocalDate.of(2024, 7, 1),
            location = "London (LHR)",
            type = ScanType.DEPARTURE,
            source = "MANUAL"
        )
        val arrival = TripEvidence(
            id = 2,
            profileId = 1,
            date = LocalDate.of(2024, 7, 12),
            location = "Glasgow (GLA)",
            type = ScanType.ARRIVAL,
            source = "MANUAL"
        )

        val absences = reconService.reconcile(1, listOf(departure, arrival))

        assertEquals(1, absences.size)
        val absence = absences.first()
        assertFalse(absence.isOngoing)
        assertEquals("Glasgow (GLA)", absence.returnPort)
    }

    @Test
    fun `reconcile handles back-to-back manual trips sharing boundary date`() {
        val trip1Dep = TripEvidence(id = 1, profileId = 1, date = LocalDate.of(2024, 5, 1), location = "London (LHR)", type = ScanType.DEPARTURE, source = "MANUAL")
        val trip1Arr = TripEvidence(id = 2, profileId = 1, date = LocalDate.of(2024, 5, 15), location = "Kochi (COK)", type = ScanType.ARRIVAL, source = "MANUAL")
        val trip2Dep = TripEvidence(id = 3, profileId = 1, date = LocalDate.of(2024, 5, 15), location = "London (LHR)", type = ScanType.DEPARTURE, source = "MANUAL")
        val trip2Arr = TripEvidence(id = 4, profileId = 1, date = LocalDate.of(2024, 5, 20), location = "Paris (CDG)", type = ScanType.ARRIVAL, source = "MANUAL")

        val absences = reconService.reconcile(1, listOf(trip1Dep, trip1Arr, trip2Dep, trip2Arr))

        assertEquals(2, absences.size)
        assertFalse(absences[0].isOngoing)
        assertEquals(LocalDate.of(2024, 5, 1), absences[0].departureDate)
        assertEquals(LocalDate.of(2024, 5, 15), absences[0].returnDate)
        assertFalse(absences[1].isOngoing)
        assertEquals(LocalDate.of(2024, 5, 15), absences[1].departureDate)
        assertEquals(LocalDate.of(2024, 5, 20), absences[1].returnDate)
    }

    @Test
    fun `reconcile preserves same-day overseas transit stops`() {
        val ukDep = TripEvidence(id = 1, profileId = 1, date = LocalDate.of(2024, 8, 1), location = "London (LHR)", type = ScanType.DEPARTURE)
        val transitArr = TripEvidence(id = 2, profileId = 1, date = LocalDate.of(2024, 8, 2), location = "Dubai (DXB)", type = ScanType.ARRIVAL)
        val finalArr = TripEvidence(id = 3, profileId = 1, date = LocalDate.of(2024, 8, 2), location = "Kochi (COK)", type = ScanType.ARRIVAL)
        val ukReturn = TripEvidence(id = 4, profileId = 1, date = LocalDate.of(2024, 8, 15), location = "London (LHR)", type = ScanType.ARRIVAL)

        val absences = reconService.reconcile(1, listOf(ukDep, transitArr, finalArr, ukReturn))

        assertEquals(1, absences.size)
        val absence = absences.first()
        assertFalse(absence.isOngoing)
        assertTrue(absence.intermediateStops.contains("Dubai (DXB)") || absence.overseasDest == "Dubai (DXB)")
        assertTrue(absence.overseasDest == "Kochi (COK)" || absence.intermediateStops.contains("Kochi (COK)"))
    }

    @Test
    fun `reconcile infers UK return date from overseas departure when UK entry stamp is missing`() {
        val overseasArr = TripEvidence(
            id = 1,
            profileId = 1,
            date = LocalDate.of(2024, 6, 12),
            location = "Kochi (COK)",
            type = ScanType.ARRIVAL
        )
        val overseasDep = TripEvidence(
            id = 2,
            profileId = 1,
            date = LocalDate.of(2024, 7, 4),
            location = "Kochi (COK)",
            type = ScanType.DEPARTURE
        )

        val absences = reconService.reconcile(1, listOf(overseasArr, overseasDep))

        assertEquals(1, absences.size)
        val absence = absences.first()
        assertEquals(LocalDate.of(2024, 6, 12), absence.departureDate)
        assertEquals(LocalDate.of(2024, 7, 4), absence.returnDate)
        assertFalse(absence.isOngoing)
        assertFalse(absence.isPartial)
    }

    @Test
    fun `reconcile separates consecutive eGate trips and does not merge distant UK arrival across years`() {
        val t1Arr = TripEvidence(id = 1, profileId = 1, date = LocalDate.of(2024, 6, 12), location = "Kochi (COK)", type = ScanType.ARRIVAL)
        val t1Dep = TripEvidence(id = 2, profileId = 1, date = LocalDate.of(2024, 7, 4), location = "Kochi (COK)", type = ScanType.DEPARTURE)
        val t2Arr = TripEvidence(id = 3, profileId = 1, date = LocalDate.of(2025, 2, 14), location = "Kochi (COK)", type = ScanType.ARRIVAL)
        val t2Dep = TripEvidence(id = 4, profileId = 1, date = LocalDate.of(2025, 3, 2), location = "Kochi (COK)", type = ScanType.DEPARTURE)
        val lateUkArr = TripEvidence(id = 5, profileId = 1, date = LocalDate.of(2025, 6, 5), location = "Glasgow (GLA)", type = ScanType.ARRIVAL)

        val absences = reconService.reconcile(1, listOf(t1Arr, t1Dep, t2Arr, t2Dep, lateUkArr))

        assertEquals(3, absences.size)
        assertEquals(LocalDate.of(2024, 6, 12), absences[0].departureDate)
        assertEquals(LocalDate.of(2024, 7, 4), absences[0].returnDate)
        assertFalse(absences[0].isOngoing)

        assertEquals(LocalDate.of(2025, 2, 14), absences[1].departureDate)
        assertEquals(LocalDate.of(2025, 3, 2), absences[1].returnDate)
        assertFalse(absences[1].isOngoing)

        assertNull(absences[2].departureDate)
        assertEquals(LocalDate.of(2025, 6, 5), absences[2].returnDate)
        assertTrue(absences[2].isPartial)
        assertFalse(absences[2].isOngoing)
    }

    @Test
    fun `reconcile keeps multi-stop overseas transit unified into one trip`() {
        val ukDep = TripEvidence(id = 1, profileId = 1, date = LocalDate.of(2024, 8, 1), location = "London (LHR)", type = ScanType.DEPARTURE)
        val dxbArr = TripEvidence(id = 2, profileId = 1, date = LocalDate.of(2024, 8, 2), location = "Dubai (DXB)", type = ScanType.ARRIVAL)
        val dxbDep = TripEvidence(id = 3, profileId = 1, date = LocalDate.of(2024, 8, 3), location = "Dubai (DXB)", type = ScanType.DEPARTURE)
        val cokArr = TripEvidence(id = 4, profileId = 1, date = LocalDate.of(2024, 8, 3), location = "Kochi (COK)", type = ScanType.ARRIVAL)
        val cokDep = TripEvidence(id = 5, profileId = 1, date = LocalDate.of(2024, 8, 20), location = "Kochi (COK)", type = ScanType.DEPARTURE)
        val ukRet = TripEvidence(id = 6, profileId = 1, date = LocalDate.of(2024, 8, 21), location = "London (LHR)", type = ScanType.ARRIVAL)

        val absences = reconService.reconcile(1, listOf(ukDep, dxbArr, dxbDep, cokArr, cokDep, ukRet))

        assertEquals(1, absences.size)
        val absence = absences.first()
        assertEquals(LocalDate.of(2024, 8, 1), absence.departureDate)
        assertEquals(LocalDate.of(2024, 8, 21), absence.returnDate)
        assertFalse(absence.isOngoing)
    }

    @Test
    fun `reconcile keeps overseas arrival alone without departure as ongoing`() {
        val overseasArr = TripEvidence(
            id = 1,
            profileId = 1,
            date = LocalDate.of(2026, 12, 10),
            location = "Kochi (COK)",
            type = ScanType.ARRIVAL
        )

        val absences = reconService.reconcile(1, listOf(overseasArr))

        assertEquals(1, absences.size)
        val absence = absences.first()
        assertEquals(LocalDate.of(2026, 12, 10), absence.departureDate)
        assertNull(absence.returnDate)
        assertTrue(absence.isOngoing)
    }

    @Test
    fun `reconcile ignores non-manual pre-arrival stamps before profile arrival date`() {
        val profileArrival = LocalDate.of(2022, 3, 10)
        val preArrivalStamp = TripEvidence(
            id = 1,
            profileId = 1,
            date = LocalDate.of(2022, 1, 15),
            location = "Kochi (COK)",
            type = ScanType.ARRIVAL
        )
        val initialDep = TripEvidence(
            id = 2,
            profileId = 1,
            date = LocalDate.of(2022, 3, 10),
            location = "Kochi (COK)",
            type = ScanType.DEPARTURE
        )
        val initialUkArr = TripEvidence(
            id = 3,
            profileId = 1,
            date = LocalDate.of(2022, 3, 10),
            location = "London (LHR)",
            type = ScanType.ARRIVAL
        )

        val absences = reconService.reconcile(
            profileId = 1,
            evidenceList = listOf(preArrivalStamp, initialDep, initialUkArr),
            profileArrivalDate = profileArrival
        )

        assertTrue(absences.isEmpty())
    }
}

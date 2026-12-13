package com.jebil.ukilrtracker.util

import com.jebil.ukilrtracker.data.entity.Absence
import com.jebil.ukilrtracker.data.entity.Profile
import com.jebil.ukilrtracker.data.entity.toTrip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class ExportUtilsTest {

    @Test
    fun `sanitizeFileName removes path traversal and unsafe characters`() {
        assertEquals("John_Doe", ExportUtils.sanitizeFileName("John Doe"))
        assertEquals("etc_passwd", ExportUtils.sanitizeFileName("../../../etc/passwd"))
        assertEquals("profile", ExportUtils.sanitizeFileName("..."))
        assertEquals("A_B_1-2", ExportUtils.sanitizeFileName("A/B:1-2"))
    }

    @Test
    fun `escapeCsvCell quotes commas quotes newlines and neutralizes formula injection`() {
        assertEquals("", ExportUtils.escapeCsvCell(null))
        assertEquals("Holiday", ExportUtils.escapeCsvCell("Holiday"))
        assertEquals("\"London, UK\"", ExportUtils.escapeCsvCell("London, UK"))
        assertEquals("\"Visit \"\"Family\"\"\"", ExportUtils.escapeCsvCell("Visit \"Family\""))
        assertEquals("\"Line 1\nLine 2\"", ExportUtils.escapeCsvCell("Line 1\nLine 2"))

        assertEquals("'=CMD()", ExportUtils.escapeCsvCell("=CMD()"))
        assertEquals("'+1+1", ExportUtils.escapeCsvCell("+1+1"))
        assertEquals("'-SUM(A1)", ExportUtils.escapeCsvCell("-SUM(A1)"))
        assertEquals("'@SUM(A1)", ExportUtils.escapeCsvCell("@SUM(A1)"))
    }

    @Test
    fun `escapeCsvCell quotes neutralized formula when it also contains comma`() {
        assertEquals("\"'=1,2\"", ExportUtils.escapeCsvCell("=1,2"))
    }

    @Test
    fun `toTrip maps UK exit without stamp to United Kingdom origin, overseas destination, and UK return port`() {
        val absence = Absence(
            id = 1L,
            profileId = 2L,
            departureDate = LocalDate.of(2023, 10, 10),
            departurePort = null,
            overseasDest = "Kochi (COK)",
            returnDate = LocalDate.of(2024, 2, 15),
            returnPort = "Edinburgh (EDI)",
            overseasOrigin = "Kochi (COK)"
        )

        val trip = absence.toTrip()
        assertEquals("United Kingdom", trip.origin)
        assertEquals("Kochi (COK)", trip.destination)
        assertEquals("Edinburgh (EDI)", trip.returnPort)
        assertEquals(127L, trip.ukviAbsentDays)
    }

    @Test
    fun `toTrip preserves distinct overseas entry and exit ports and manual UK departure port`() {
        val eGateAbsence = Absence(
            id = 2L,
            profileId = 2L,
            departureDate = LocalDate.of(2024, 6, 12),
            departurePort = null,
            overseasDest = "Delhi (DEL)",
            returnDate = LocalDate.of(2024, 7, 4),
            returnPort = null,
            overseasOrigin = "Kochi (COK)"
        )
        val eGateTrip = eGateAbsence.toTrip()
        assertEquals("United Kingdom", eGateTrip.origin)
        assertEquals("Delhi (DEL) / Kochi (COK)", eGateTrip.destination)
        assertNull(eGateTrip.returnPort)

        val manualAbsence = Absence(
            id = 3L,
            profileId = 2L,
            departureDate = LocalDate.of(2025, 1, 5),
            departurePort = "London (LHR)",
            overseasDest = "Mumbai (BOM)",
            returnDate = LocalDate.of(2025, 1, 20),
            returnPort = "Manchester (MAN)",
            purpose = "Family Visit"
        )
        val manualTrip = manualAbsence.toTrip()
        assertEquals("London (LHR)", manualTrip.origin)
        assertEquals("Mumbai (BOM)", manualTrip.destination)
        assertEquals("Manchester (MAN)", manualTrip.returnPort)
    }

    @Test
    fun `buildCsvContent exports distinct Origin, Destination, and Return Port columns`() {
        val profile = Profile(id = 1L, name = "Jane Doe", dateOfArrival = LocalDate.of(2022, 3, 10))
        val trip = Absence(
            id = 1L,
            profileId = 1L,
            departureDate = LocalDate.of(2023, 10, 10),
            overseasDest = "Kochi (COK)",
            returnDate = LocalDate.of(2024, 2, 15),
            returnPort = "Edinburgh (EDI)",
            overseasOrigin = "Kochi (COK)"
        ).toTrip()

        val csv = ExportUtils.buildCsvContent(profile, listOf(trip))
        assertTrue(csv.contains("Start Date,End Date,Origin,Destination,Return Port,Purpose,UKVI Whole Days Outside"))
        assertTrue(csv.contains("2023-10-10,2024-02-15,United Kingdom,Kochi (COK),Edinburgh (EDI),,127"))
    }
}

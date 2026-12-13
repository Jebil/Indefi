package com.jebil.ukilrtracker.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class AiScannerTest {

    @Before
    fun setUp() {
        AirportData.loadAirportsFromJson(
            """
            [
              {"iata_code": "LHR", "name": "London Heathrow Airport", "municipality": "London", "iso_country": "GB"},
              {"iata_code": "COK", "name": "Cochin International Airport", "municipality": "Kochi", "iso_country": "IN"}
            ]
            """.trimIndent()
        )
    }

    @Test
    fun `parseJsonResponse parses fenced JSON array and avoids DEPARTING-as-IN trap`() {
        val raw = """
            ```json
            [
              {"date": "2024-03-10", "location": "LHR", "type": "DEPARTING"},
              {"date": "2024-03-25", "location": "Kochi", "type": "ARRIVING"}
            ]
            ```
        """.trimIndent()

        val result = AiScanner.parseJsonResponse(raw)
        assertNotNull(result)
        assertEquals(2, result!!.trips.size)

        assertEquals(ScanType.DEPARTURE, result.trips[0].type)
        assertEquals("London (LHR)", result.trips[0].location)
        assertEquals(LocalDate.of(2024, 3, 10), result.trips[0].date)

        assertEquals(ScanType.ARRIVAL, result.trips[1].type)
        assertEquals("Kochi (COK)", result.trips[1].location)
        assertEquals(LocalDate.of(2024, 3, 25), result.trips[1].date)
    }

    @Test
    fun `parseJsonResponse parses single JSON object`() {
        val raw = """{"date": "2024-04-01", "location": "LHR", "type": "IN"}"""
        val result = AiScanner.parseJsonResponse(raw)

        assertNotNull(result)
        assertEquals(1, result!!.trips.size)
        assertEquals(ScanType.ARRIVAL, result.trips.first().type)
        assertEquals("London (LHR)", result.trips.first().location)
    }

    @Test
    fun `parseJsonResponse classifies OUT as DEPARTURE and returns null on invalid JSON`() {
        val outResult = AiScanner.parseJsonResponse("""[{"date": "2024-05-01", "location": "COK", "type": "OUT"}]""")
        assertNotNull(outResult)
        assertEquals(ScanType.DEPARTURE, outResult!!.trips.first().type)

        assertNull(AiScanner.parseJsonResponse("not valid json"))
        assertNull(AiScanner.parseJsonResponse("""[{"date": "null", "location": "LHR", "type": "ARRIVAL"}]"""))
    }
}

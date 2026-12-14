package com.jebil.ukilrtracker.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AirportDataTest {

    private val jsonSource = """
        [
          {"iata_code": "DEL", "name": "Indira Gandhi International Airport", "municipality": "Delhi", "iso_country": "IN"},
          {"iata_code": "BOM", "name": "Chhatrapati Shivaji Maharaj International Airport", "municipality": "Mumbai", "iso_country": "IN"},
          {"iata_code": "BLR", "name": "Kempegowda International Airport", "municipality": "Bengaluru", "iso_country": "IN"},
          {"iata_code": "COK", "name": "Cochin International Airport", "municipality": "Kochi", "iso_country": "IN"},
          {"iata_code": "LHR", "name": "London Heathrow Airport", "municipality": "London", "iso_country": "GB"},
          {"iata_code": "LGW", "name": "London Gatwick Airport", "municipality": "London", "iso_country": "GB"},
          {"iata_code": "MAN", "name": "Manchester Airport", "municipality": "Manchester", "iso_country": "GB"},
          {"iata_code": "GLA", "name": "Glasgow Airport", "municipality": "Glasgow", "iso_country": "GB"}
        ]
    """.trimIndent()

    @Before
    fun setup() {
        AirportData.loadAirportsFromJson(jsonSource)
    }

    // --- Positive Tests ---

    @Test
    fun `standardizeLocation should map lowercase cochin intl airport to Kochi (COK)`() {
        val input = "cochin intl airport"
        val expected = "Kochi (COK)"
        assertEquals(expected, AirportData.standardizeLocation(input))
    }

    @Test
    fun `standardizeLocation should map short code COK to Kochi (COK)`() {
        assertEquals("Kochi (COK)", AirportData.standardizeLocation("COK"))
    }

    @Test
    fun `standardizeLocation should map Manchester to Manchester (MAN)`() {
        assertEquals("Manchester (MAN)", AirportData.standardizeLocation("Manchester"))
    }

    @Test
    fun `standardizeLocation should handle LHR correctly`() {
        assertEquals("London (LHR)", AirportData.standardizeLocation("LHR"))
    }

    @Test
    fun `standardizeLocation should map GLA to Glasgow (GLA)`() {
        assertEquals("Glasgow (GLA)", AirportData.standardizeLocation("GLA"))
    }

    // --- Negative Tests & Edge Cases ---

    @Test
    fun `standardizeLocation should return original if no match found`() {
        val unknown = "Unknown Place"
        assertEquals(unknown, AirportData.standardizeLocation(unknown))
    }

    @Test
    fun `standardizeLocation should return null or blank if input is null or blank`() {
        assertEquals(null, AirportData.standardizeLocation(null))
        assertEquals("", AirportData.standardizeLocation(""))
        assertEquals("   ", AirportData.standardizeLocation("   "))
    }

    @Test
    fun `standardizeLocation should not match single or double character codes`() {
        // Our search requires 2+ chars and we usually expect 3 for IATA
        val input = "A"
        assertEquals(input, AirportData.standardizeLocation(input))
    }

    @Test
    fun `standardizeLocation should not map common noise words to airports`() {
        val noise = "INTERNATIONAL"
        val result = AirportData.standardizeLocation(noise)
        assertNotEquals("Kochi (COK)", result)
    }

    @Test
    fun `standardizeLocation should handle mixed noise and code gracefully`() {
        val input = "STAMPED AT LHR PORT"
        // Should fuzzy match LHR
        assertEquals("London (LHR)", AirportData.standardizeLocation(input))
    }

    @Test
    fun `standardizeLocation should handle junk characters`() {
        val input = "** COK !! 2023 **"
        assertEquals("Kochi (COK)", AirportData.standardizeLocation(input))
    }

    @Test
    fun `standardizeLocation should not map partial random words`() {
        val input = "The"
        assertEquals(input, AirportData.standardizeLocation(input))
    }

    @Test
    fun `standardizeLocation should prioritize Cochin over Delhi for Cochin Intl Airport`() {
        val input = "COCHIN INTL AIRPORT"
        // Even though Delhi is first in the JSON list, Cochin should win due to better name matching
        assertEquals("Kochi (COK)", AirportData.standardizeLocation(input))
    }

    @Test
    fun `standardizeLocation should handle mixed OCR text with date similar to airport code`() {
        // Simulating the scenario where DEC (December) is in the text
        val input = "02 DEC 2023 COCHIN AIRPORT"
        // Should ignore DEC (not in noiseWords but also not a specific airport match compared to COCHIN)
        assertEquals("Kochi (COK)", AirportData.standardizeLocation(input))
    }

    @Test
    fun `standardizeLocation should handle INT synonym for international`() {
        val input = "COCHIN INT AIRPORT"
        assertEquals("Kochi (COK)", AirportData.standardizeLocation(input))
    }

    @Test
    fun `standardizeLocation should ignore numeric years in search`() {
        val input = "2023 COK"
        assertEquals("Kochi (COK)", AirportData.standardizeLocation(input))
    }

    @Test
    fun `searchAirports returns all matching London airports while standardizeLocation stays deterministic`() {
        val matches = AirportData.searchAirports("London")
        assertTrue(matches.any { it.code == "LHR" })
        assertTrue(matches.any { it.code == "LGW" })
        assertEquals("London (LHR)", AirportData.standardizeLocation("London"))
    }

    @Test
    fun `standardizeLocation does not map country or noise-only text to unrelated airports`() {
        AirportData.loadAirportsFromJson(
            """
            [
              {"iata_code": "IDR", "name": "Devi Ahilyabai Holkar Airport", "municipality": "Indore", "iso_country": "IN"},
              {"iata_code": "COK", "name": "Cochin International Airport", "municipality": "Kochi", "iso_country": "IN"}
            ]
            """.trimIndent()
        )
        assertEquals("India", AirportData.standardizeLocation("India"))
        assertEquals("IMMIGRATION INDIA", AirportData.standardizeLocation("IMMIGRATION INDIA"))
        assertEquals("United Kingdom", AirportData.standardizeLocation("United Kingdom"))
        assertEquals("INTERNATIONAL", AirportData.standardizeLocation("INTERNATIONAL"))
        assertEquals("Kochi (COK)", AirportData.standardizeLocation("COCHN INTERNATIONAL AIRPORT"))
        assertTrue(AirportData.searchAirports("IND").isEmpty())
    }
}

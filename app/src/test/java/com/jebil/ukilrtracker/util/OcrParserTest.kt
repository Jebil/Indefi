package com.jebil.ukilrtracker.util

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class OcrParserTest {

    @Test
    fun `extractDates parses standard slash dates correctly`() {
        val text = "IMMIGRATION OFFICER HEATHROW (4) 15/08/2022 ARRIVED"
        val dates = OcrParser.extractDates(text)

        assertEquals(1, dates.size)
        assertEquals(LocalDate.of(2022, 8, 15), dates.first())
    }

    @Test
    fun `extractDates parses dot month abbreviations correctly`() {
        val text = "DEPARTED 12.JAN.2023 COCHIN AIRPORT"
        val dates = OcrParser.extractDates(text)

        assertEquals(1, dates.size)
        assertEquals(LocalDate.of(2023, 1, 12), dates.first())
    }

    @Test
    fun `scan classifies ARRIVAL type based on entry keywords`() {
        val text = "HEATHROW AIRPORT 20.FEB.2023 LEAVE TO ENTER FOR 6 MONTHS"
        val result = OcrParser.scan(text)

        assertEquals(ScanType.ARRIVAL, result.type)
        assertEquals(1, result.dates.size)
        assertEquals(LocalDate.of(2023, 2, 20), result.dates.first())
    }

    @Test
    fun `scan classifies DEPARTURE type based on exit keywords`() {
        val text = "DEPARTED 10 MAR 2023 GATWICK AIRPORT"
        val result = OcrParser.scan(text)

        assertEquals(ScanType.DEPARTURE, result.type)
        assertEquals(1, result.dates.size)
        assertEquals(LocalDate.of(2023, 3, 10), result.dates.first())
    }

    @Test
    fun `scan returns empty trips on blank or unrelated text`() {
        assertTrue(OcrParser.scan("").trips.isEmpty())
        assertTrue(OcrParser.scan("PASSPORT PAGE 14").trips.isEmpty())
    }

    @Test
    fun `scan classifies departure stamp containing IMMIGRATION as DEPARTURE`() {
        val text = "IMMIGRATION OFFICER DEPARTED 10 MAR 2023 GATWICK"
        val result = OcrParser.scan(text)

        assertEquals(ScanType.DEPARTURE, result.type)
        assertEquals(1, result.dates.size)
        assertEquals(LocalDate.of(2023, 3, 10), result.dates.first())
    }

    @Test
    fun `extractDates parses ambiguous numeric date once as dd-MM-yyyy`() {
        val dates = OcrParser.extractDates("ARRIVED 05/06/2023")

        assertEquals(1, dates.size)
        assertEquals(LocalDate.of(2023, 6, 5), dates.first())
    }

    @Test
    fun `scan ignores pure numeric tokens when matching airport locations`() {
        AirportData.loadAirportsFromJson(
            """[{"iata_code":"IOS","name":"St Mary's Airport","municipality":"Isles of Scilly","iso_country":"GB"}]"""
        )
        val result = OcrParser.scan("FLIGHT 105 ON 12.JAN.2023")

        assertEquals(1, result.dates.size)
        assertNull(result.trips.first().location)
    }

    @Test
    fun `scan extracts multiple stamps from a single passport page`() {
        val pageText = "DEPARTED HEATHROW 10 JAN 2024\n\nARRIVED COCHIN 11 JAN 2024"
        val result = OcrParser.scan(pageText)

        assertEquals(2, result.trips.size)
        assertEquals(LocalDate.of(2024, 1, 10), result.trips[0].date)
        assertEquals(ScanType.DEPARTURE, result.trips[0].type)
        assertTrue(result.trips[0].location?.contains("LHR") == true)

        assertEquals(LocalDate.of(2024, 1, 11), result.trips[1].date)
        assertEquals(ScanType.ARRIVAL, result.trips[1].type)
        assertTrue(result.trips[1].location?.contains("COK") == true)
    }

    @Test
    fun `scanBlocks parses 3 stamps and borrows context from neighbor block`() {
        val blocks = listOf(
            "DEPARTED HEATHROW",
            "10 JAN 2024",
            "11 JAN 2024 ARRIVED COCHIN",
            "15 FEB 2024 BOMBAY EXITED"
        )
        val result = OcrParser.scanBlocks(blocks)

        assertEquals(3, result.trips.size)
        assertEquals(LocalDate.of(2024, 1, 10), result.trips[0].date)
        assertEquals(ScanType.DEPARTURE, result.trips[0].type)
        assertTrue(result.trips[0].location?.contains("LHR") == true)

        assertEquals(LocalDate.of(2024, 1, 11), result.trips[1].date)
        assertEquals(ScanType.ARRIVAL, result.trips[1].type)
        assertTrue(result.trips[1].location?.contains("COK") == true)

        assertEquals(LocalDate.of(2024, 2, 15), result.trips[2].date)
        assertEquals(ScanType.DEPARTURE, result.trips[2].type)
        assertTrue(result.trips[2].location?.contains("BOM") == true)
    }

    @Test
    fun `scan resolves common stamp aliases and UK Border fallback`() {
        assertTrue(OcrParser.scan("DEPARTED HEATHROW 05 JAN 2024").trips.first().location?.contains("LHR") == true)
        assertTrue(OcrParser.scan("ARRIVED COCHIN 06 JAN 2024").trips.first().location?.contains("COK") == true)
        assertTrue(OcrParser.scan("ARRIVED BOMBAY 07 JAN 2024").trips.first().location?.contains("BOM") == true)
        assertEquals("United Kingdom", OcrParser.scan("UK BORDER FORCE ARRIVED 08 JAN 2024").trips.first().location)
    }

    @Test
    fun `extractDates handles slash month space numeric and short year formats`() {
        val dates = OcrParser.extractDates("ENTRY 15/JAN/2024 EXIT 15 08 2023 STAMP 12.03.24")

        assertEquals(
            listOf(
                LocalDate.of(2023, 8, 15),
                LocalDate.of(2024, 1, 15),
                LocalDate.of(2024, 3, 12)
            ),
            dates
        )
    }

    @Test
    fun `scan classifies UK Immigration Officer stamp without ARRIVED keyword as ARRIVAL`() {
        val text = "IMMIGRATION OFFICER\n* (1234) *\n- 5 JUN 2023\nGLASGOW"
        val result = OcrParser.scan(text)

        assertEquals(1, result.trips.size)
        assertEquals(LocalDate.of(2023, 6, 5), result.trips.first().date)
        assertTrue(result.trips.first().location?.contains("GLA") == true)
        assertEquals(ScanType.ARRIVAL, result.trips.first().type)
    }

    @Test
    fun `isSuspiciousStampDate flags old or pre-arrival dates and accepts valid recent dates`() {
        val today = LocalDate.of(2026, 10, 15)
        val profileArrival = LocalDate.of(2022, 3, 10)

        assertTrue(OcrParser.isSuspiciousStampDate(LocalDate.of(2005, 6, 5), profileArrival, today))
        assertTrue(OcrParser.isSuspiciousStampDate(LocalDate.of(2005, 6, 5), null, today))
        assertTrue(OcrParser.isSuspiciousStampDate(LocalDate.of(2020, 5, 1), profileArrival, today))
        assertFalse(OcrParser.isSuspiciousStampDate(LocalDate.of(2023, 6, 5), profileArrival, today))
    }

    @Test
    fun `reconcileScanResults replaces suspicious AI year using matching plausible OCR date`() {
        val ocrDate = LocalDate.of(2023, 6, 5)
        val ocrResult = ScanResult(
            trips = listOf(DetectedTrip(date = ocrDate, location = "Glasgow (GLA)", type = ScanType.ARRIVAL)),
            dates = listOf(ocrDate),
            type = ScanType.ARRIVAL
        )
        val aiResult = ScanResult(
            trips = listOf(DetectedTrip(date = LocalDate.of(2005, 6, 5), location = "Glasgow (GLA)", type = ScanType.ARRIVAL)),
            dates = listOf(LocalDate.of(2005, 6, 5)),
            type = ScanType.ARRIVAL
        )

        val reconciled = OcrParser.reconcileScanResults(
            ocrResult = ocrResult,
            aiResult = aiResult,
            singleStampMode = true,
            profileArrivalDate = LocalDate.of(2022, 3, 10),
            today = LocalDate.of(2026, 10, 15)
        )

        assertEquals(1, reconciled.trips.size)
        assertEquals(LocalDate.of(2023, 6, 5), reconciled.trips.first().date)
        assertEquals(1.0f, reconciled.trips.first().confidence, 0.001f)
    }

    @Test
    fun `reconcileScanResults lowers confidence when both OCR and AI report suspicious date`() {
        val badDate = LocalDate.of(2005, 6, 5)
        val ocrResult = ScanResult(
            trips = listOf(DetectedTrip(date = badDate, location = "Glasgow (GLA)", type = ScanType.ARRIVAL)),
            dates = listOf(badDate),
            type = ScanType.ARRIVAL
        )

        val reconciled = OcrParser.reconcileScanResults(
            ocrResult = ocrResult,
            aiResult = null,
            singleStampMode = true,
            profileArrivalDate = LocalDate.of(2022, 3, 10),
            today = LocalDate.of(2026, 10, 15)
        )

        assertEquals(1, reconciled.trips.size)
        assertEquals(badDate, reconciled.trips.first().date)
        assertTrue(reconciled.trips.first().confidence < 0.7f)
    }

    @Test
    fun `reconcileScanResults in singleStampMode drops phantom border duplicate stamp`() {
        val date = LocalDate.of(2022, 11, 20)
        val ocrResult = ScanResult(
            trips = listOf(DetectedTrip(date = date, location = "Glasgow (GLA)", type = ScanType.ARRIVAL)),
            dates = listOf(date),
            type = ScanType.ARRIVAL
        )
        val aiResult = ScanResult(
            trips = listOf(
                DetectedTrip(date = date, location = "Kochi (COK)", type = ScanType.ARRIVAL),
                DetectedTrip(date = date, location = "Glasgow (GLA)", type = ScanType.ARRIVAL)
            ),
            dates = listOf(date),
            type = ScanType.ARRIVAL
        )

        val reconciled = OcrParser.reconcileScanResults(
            ocrResult = ocrResult,
            aiResult = aiResult,
            singleStampMode = true,
            profileArrivalDate = LocalDate.of(2022, 3, 10),
            today = LocalDate.of(2026, 10, 15)
        )

        assertEquals(1, reconciled.trips.size)
        assertEquals("Glasgow (GLA)", reconciled.trips.first().location)
    }

    @Test
    fun `reconcileScanResults preserves plausible exact OCR year when AI drifts year on single stamp`() {
        val ocrDate = LocalDate.of(2025, 2, 14)
        val ocrResult = ScanResult(
            trips = listOf(DetectedTrip(date = ocrDate, location = "Kochi (COK)", type = ScanType.ARRIVAL)),
            dates = listOf(ocrDate),
            type = ScanType.ARRIVAL
        )
        val aiResult = ScanResult(
            trips = listOf(DetectedTrip(date = LocalDate.of(2023, 2, 14), location = "Kochi (COK)", type = ScanType.ARRIVAL)),
            dates = listOf(LocalDate.of(2023, 2, 14)),
            type = ScanType.ARRIVAL
        )

        val reconciled = OcrParser.reconcileScanResults(
            ocrResult = ocrResult,
            aiResult = aiResult,
            singleStampMode = true,
            profileArrivalDate = LocalDate.of(2022, 3, 10),
            today = LocalDate.of(2026, 10, 15)
        )

        assertEquals(1, reconciled.trips.size)
        assertEquals(LocalDate.of(2025, 2, 14), reconciled.trips.first().date)
        assertEquals(1.0f, reconciled.trips.first().confidence, 0.001f)
    }

    @Test
    fun `scan parses diacritic OCR year 20Z-caron-5 as 2025`() {
        val text = "IMMIGRATION INDIA\nA1-10\n14 FEB 20\u017D5\nARRIVED\nCOCHIN INT AIRPORT"
        val result = OcrParser.scan(text)

        assertEquals(listOf(LocalDate.of(2025, 2, 14)), result.dates)
        assertEquals(1, result.trips.size)
        assertEquals(LocalDate.of(2025, 2, 14), result.trips.first().date)
        assertTrue(result.trips.first().location?.contains("COK") == true)
        assertEquals(ScanType.ARRIVAL, result.trips.first().type)
    }

    @Test
    fun `normalizeOcrDateNoise repairs digit lookalikes near months without altering words`() {
        assertEquals("08 SEP 2024", OcrParser.normalizeOcrDateNoise("O8 SEP 2O24"))
        assertEquals("- 5 JUN 2023", OcrParser.normalizeOcrDateNoise("- 5 JUN 20\u017D3"))
        assertEquals("IN JAN IS", OcrParser.normalizeOcrDateNoise("IN JAN IS"))
    }

    @Test
    fun `scan parses split mechanical date-wheel day digits without dropping tens digit`() {
        val text = "IMMIGRATION OFFICER\n* (4321) *\n2 4 MAR 2024\nEDINBURGH"
        val result = OcrParser.scan(text)

        assertEquals(listOf(LocalDate.of(2024, 3, 24)), result.dates)
        assertEquals(1, result.trips.size)
        assertEquals(LocalDate.of(2024, 3, 24), result.trips.first().date)
        assertTrue(result.trips.first().location?.contains("EDI") == true)
        assertEquals(ScanType.ARRIVAL, result.trips.first().type)
    }

    @Test
    fun `normalizeOcrDateNoise merges same-line split day and year without merging across lines`() {
        assertEquals(" 24 MAR 2024", OcrParser.normalizeOcrDateNoise("2 4 MAR 2024"))
        assertEquals(" 09 AUG 2025", OcrParser.normalizeOcrDateNoise("0.9 AUG 2025"))
        assertEquals("24 MAR 2024 ", OcrParser.normalizeOcrDateNoise("24 MAR 20 24"))
        assertEquals("4321\n4 MAR 2024", OcrParser.normalizeOcrDateNoise("4321\n4 MAR 2024"))
    }

    @Test
    fun `isSuspiciousStampDate flags dates more than 7 days before profile arrival`() {
        val today = LocalDate.of(2026, 10, 15)
        val profileArrival = LocalDate.of(2022, 3, 10)

        assertTrue(OcrParser.isSuspiciousStampDate(LocalDate.of(2022, 1, 15), profileArrival, today))
        assertFalse(OcrParser.isSuspiciousStampDate(LocalDate.of(2022, 3, 9), profileArrival, today))
        assertFalse(OcrParser.isSuspiciousStampDate(LocalDate.of(2022, 3, 10), profileArrival, today))
    }

    @Test
    fun `scan resolves single-char OCR noise on airport alias like GOCHIN to Kochi`() {
        val text = "IMMIGRATION INDIA\nA2-20\n12 MAY 2023\nARRIVED\nGOCHIN INTL AIRPORT"
        val result = OcrParser.scan(text)

        assertEquals(1, result.trips.size)
        assertEquals(LocalDate.of(2023, 5, 12), result.trips.first().date)
        assertEquals("Kochi (COK)", result.trips.first().location)
        assertEquals(ScanType.ARRIVAL, result.trips.first().type)
    }

    @Test
    fun `reconcileScanResults preserves verified OCR airport over unsupported AI capital guess`() {
        val date = LocalDate.of(2023, 5, 12)
        val rawOcr = "IMMIGRATION INDIA\nA2-20\n12 MAY 2023\nARRIVED\nCOCHIN INTL AIRPORT"
        val ocrResult = ScanResult(
            trips = listOf(DetectedTrip(date = date, location = "Kochi (COK)", type = ScanType.ARRIVAL)),
            dates = listOf(date),
            type = ScanType.ARRIVAL
        )
        val aiResult = ScanResult(
            trips = listOf(DetectedTrip(date = date, location = "Delhi (DEL)", type = ScanType.ARRIVAL)),
            dates = listOf(date),
            type = ScanType.ARRIVAL
        )

        val reconciled = OcrParser.reconcileScanResults(
            ocrResult = ocrResult,
            aiResult = aiResult,
            singleStampMode = true,
            profileArrivalDate = LocalDate.of(2022, 3, 10),
            today = LocalDate.of(2026, 10, 15),
            rawOcrText = rawOcr
        )

        assertEquals(1, reconciled.trips.size)
        assertEquals("Kochi (COK)", reconciled.trips.first().location)
    }

    @Test
    fun `scan repairs blotted MAR ink like 2 4 HAR 2024 and reconcile preserves 2-digit OCR day over truncated AI day`() {
        val text = "IMMIGRATION OFFICER\n* (4321) *\n2 4 HAR 2024\nEDINBURGH"
        val ocrResult = OcrParser.scan(text)

        assertEquals(listOf(LocalDate.of(2024, 3, 24)), ocrResult.dates)
        assertEquals(LocalDate.of(2024, 3, 24), ocrResult.trips.first().date)

        val aiResult = ScanResult(
            trips = listOf(DetectedTrip(date = LocalDate.of(2024, 3, 4), location = "Edinburgh (EDI)", type = ScanType.ARRIVAL)),
            dates = listOf(LocalDate.of(2024, 3, 4)),
            type = ScanType.ARRIVAL
        )
        val reconciled = OcrParser.reconcileScanResults(
            ocrResult = ocrResult,
            aiResult = aiResult,
            singleStampMode = true,
            profileArrivalDate = LocalDate.of(2022, 3, 10),
            today = LocalDate.of(2026, 10, 15)
        )

        assertEquals(1, reconciled.trips.size)
        assertEquals(LocalDate.of(2024, 3, 24), reconciled.trips.first().date)
    }

    @Test
    fun `scan classifies UK visa vignette with Nationality IND as United Kingdom ARRIVAL and drops IND`() {
        val rawOcr = "Nationality IND\nRestricted Work No Sportsperson\nMON DROIT\n- 10 MAR 2022"
        val ocrResult = OcrParser.scan(rawOcr)

        assertEquals(1, ocrResult.trips.size)
        assertEquals(LocalDate.of(2022, 3, 10), ocrResult.trips.first().date)
        assertEquals("United Kingdom", ocrResult.trips.first().location)
        assertEquals(ScanType.ARRIVAL, ocrResult.trips.first().type)

        val aiResult = ScanResult(
            trips = listOf(DetectedTrip(date = LocalDate.of(2022, 3, 10), location = "IND", type = ScanType.ARRIVAL)),
            dates = listOf(LocalDate.of(2022, 3, 10)),
            type = ScanType.ARRIVAL
        )
        val reconciled = OcrParser.reconcileScanResults(
            ocrResult = ocrResult,
            aiResult = aiResult,
            singleStampMode = true,
            profileArrivalDate = LocalDate.of(2022, 3, 10),
            today = LocalDate.of(2026, 10, 15),
            rawOcrText = rawOcr
        )
        assertEquals("United Kingdom", reconciled.trips.first().location)
    }

    @Test
    fun `reconcileScanResults preserves India cue on obscured Indian stamp when AI wrongly outputs United Kingdom`() {
        val rawOcr = "IMMIGRATION INDIA\nA1-10\n16 JUL 2025\nARRIVED"
        val ocrResult = OcrParser.scan(rawOcr)
        assertEquals("India", ocrResult.trips.first().location)

        val aiResult = ScanResult(
            trips = listOf(DetectedTrip(date = LocalDate.of(2025, 7, 16), location = "United Kingdom", type = ScanType.ARRIVAL)),
            dates = listOf(LocalDate.of(2025, 7, 16)),
            type = ScanType.ARRIVAL
        )
        val reconciled = OcrParser.reconcileScanResults(
            ocrResult = ocrResult,
            aiResult = aiResult,
            singleStampMode = true,
            profileArrivalDate = LocalDate.of(2022, 3, 10),
            today = LocalDate.of(2026, 10, 15),
            rawOcrText = rawOcr
        )
        assertEquals("India", reconciled.trips.first().location)
    }

    @Test
    fun `reconcileScanResults rejects MRZ name text in favor of UK visa vignette cue`() {
        val rawOcr = "Restricted Work No Sportsperson\n- 10 MAR 2022\nJANE<<<<<<<<<<<<"
        val ocrResult = OcrParser.scan(rawOcr)
        val aiResult = ScanResult(
            trips = listOf(DetectedTrip(date = LocalDate.of(2022, 3, 10), location = "JANE", type = ScanType.ARRIVAL)),
            dates = listOf(LocalDate.of(2022, 3, 10)),
            type = ScanType.ARRIVAL
        )
        val reconciled = OcrParser.reconcileScanResults(
            ocrResult = ocrResult,
            aiResult = aiResult,
            singleStampMode = true,
            profileArrivalDate = LocalDate.of(2022, 3, 10),
            today = LocalDate.of(2026, 10, 15),
            rawOcrText = rawOcr
        )
        assertEquals("United Kingdom", reconciled.trips.first().location)
    }
}

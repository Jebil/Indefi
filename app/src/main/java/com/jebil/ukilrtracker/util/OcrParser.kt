package com.jebil.ukilrtracker.util

import android.util.Log
import java.text.Normalizer
import java.time.LocalDate
import java.time.format.DateTimeFormatterBuilder
import java.time.format.DateTimeParseException
import java.util.Locale
import java.util.regex.Pattern

enum class ScanType {
    ARRIVAL, DEPARTURE, UNKNOWN
}

data class DetectedTrip(
    val date: LocalDate? = null,
    val location: String? = null,
    val type: ScanType = ScanType.UNKNOWN,
    val confidence: Float = 1.0f,
    val imagePath: String? = null
)

data class ScanResult(
    val trips: List<DetectedTrip> = emptyList(),
    val dates: List<LocalDate> = emptyList(),
    val origin: String? = null,
    val destination: String? = null,
    val type: ScanType = ScanType.UNKNOWN
)

object OcrParser {
    private const val TAG = "OcrParser"

    private val datePatterns = listOf(
        // DD/MM/YYYY or DD.MM.YYYY or DD-MM-YYYY
        Pattern.compile("\\b(\\d{1,2})[./-](\\d{1,2})[./-](\\d{2,4})\\b"),
        // YYYY/MM/DD
        Pattern.compile("\\b(\\d{4})[./-](\\d{1,2})[./-](\\d{1,2})\\b"),
        // DD MMM YYYY or DD.MMM.YYYY or DD-MMM-YYYY or DD/MMM/YYYY or DDMMM2023
        Pattern.compile("\\b(\\d{1,2})[\\s./-]*(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*[\\s./-]*(\\d{2,4})\\b", Pattern.CASE_INSENSITIVE),
        // MMM DD YYYY (e.g., Jan 12 2023)
        Pattern.compile("\\b(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*[\\s./-]*(\\d{1,2})[\\s./-]*(\\d{2,4})\\b", Pattern.CASE_INSENSITIVE),
        // DD MMM YY (e.g., 12.JAN.23, 12-JAN-23, 12/JAN/23, 12JAN23)
        Pattern.compile("\\b(\\d{1,2})[\\s./-]*(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*[\\s./-]*(\\d{2})\\b", Pattern.CASE_INSENSITIVE),
        // DD MM YYYY / DD MM YY (space-separated numeric stamp dates)
        Pattern.compile("\\b(\\d{1,2})\\s+(\\d{1,2})\\s+(\\d{2,4})\\b")
    )

    private val dateFormats = listOf(
        "dd/MM/yyyy", "MM/dd/yyyy", "dd.MM.yyyy", "dd-MM-yyyy",
        "yyyy/MM/dd", "yyyy-MM-dd", "yyyy.MM.dd",
        "d MMM yyyy", "dd MMM yyyy", "MMM d yyyy", "MMM dd yyyy",
        "d.MMM.yyyy", "dd.MMM.yyyy", "d-MMM-yyyy", "dd-MMM-yyyy",
        "d/MMM/yyyy", "dd/MMM/yyyy",
        "dMMMyyyy", "ddMMMyyyy",
        "dd/MM/yy", "dd.MM.yy", "dd-MM-yy", "MM/dd/yy",
        "d MMM yy", "dd MMM yy", "d.MMM.yy", "dd.MMM.yy", "d-MMM-yy", "dd-MMM-yy",
        "d/MMM/yy", "dd/MMM/yy",
        "dMMMyy", "ddMMMyy",
        "dd MM yyyy", "d MM yyyy", "dd MM yy", "d MM yy"
    ).map { pattern ->
        DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern(pattern)
            .toFormatter(Locale.ENGLISH)
    }

    private val strongArrivalKeywords = listOf(
        "ARRIVED", "ARRIVAL", "ENTRY", "ENTERED", "ADMITTED", "LANDED",
        "LEAVE TO ENTER", "PERMITTED TO", "STAY FOR", "STAY UNTIL"
    )
    private val strongDepartureKeywords = listOf(
        "DEPARTED", "DEPARTURE", "EXIT", "EXITED", "LEFT", "EMBARKED"
    )
    private val weakArrivalPatterns = listOf(Pattern.compile("\\bIN\\b", Pattern.CASE_INSENSITIVE))
    private val weakDeparturePatterns = listOf(Pattern.compile("\\bOUT\\b", Pattern.CASE_INSENSITIVE))

    private val strongArrivalPatterns = strongArrivalKeywords.map {
        Pattern.compile("\\b$it\\b", Pattern.CASE_INSENSITIVE)
    }
    private val strongDeparturePatterns = strongDepartureKeywords.map {
        Pattern.compile("\\b$it\\b", Pattern.CASE_INSENSITIVE)
    }

    private val alphanumericTokenRegex = Regex("\\b[A-Z0-9]+\\b")
    private val multiSpaceRegex = Regex("\\s+")
    private val combiningMarksRegex = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val canonicalIataSuffixRegex = Regex(".*\\(([A-Z]{3})\\)$")
    private val blottedMarchBetweenDayAndYearRegex = Regex(
        "(?i)(?<![A-Za-z0-9])([0-3OILZ](?:[ \\t.]+[0-9OILZSB])?|[0-9OILZSB]{1,2})([ \\t./-]*)([HN]AR)([ \\t./-]*)(20[0-9OILZSB]{2})\\b"
    )
    private val splitDayBeforeMonthRegex = Regex(
        "(?i)(?<![A-Za-z0-9.])([0-3OILZ])([ \\t.]+)([0-9OILZSB])([ \\t./-]*)(JAN(?:UARY)?|FEB(?:RUARY)?|MAR(?:CH)?|APR(?:IL)?|MAY|JUNE?|JULY?|AUG(?:UST)?|SEP(?:T|TEMBER)?|OCT(?:OBER)?|NOV(?:EMBER)?|DEC(?:EMBER)?)(?![A-Za-z])"
    )
    private val splitYearAfterMonthRegex = Regex(
        "(?i)(JAN(?:UARY)?|FEB(?:RUARY)?|MAR(?:CH)?|APR(?:IL)?|MAY|JUNE?|JULY?|AUG(?:UST)?|SEP(?:T|TEMBER)?|OCT(?:OBER)?|NOV(?:EMBER)?|DEC(?:EMBER)?)([ \\t./-]*)([12][09OILZ])([ \\t]+)([0-9OILZSB]{2})(?![A-Za-z0-9])"
    )
    private val monthAdjacentDateRepairRegex = Regex(
        "(?i)\\b([0-9OILZSB]{1,2})([\\s./-]*)(JAN(?:UARY)?|FEB(?:RUARY)?|MAR(?:CH)?|APR(?:IL)?|MAY|JUNE?|JULY?|AUG(?:UST)?|SEP(?:T|TEMBER)?|OCT(?:OBER)?|NOV(?:EMBER)?|DEC(?:EMBER)?)([\\s./-]*)([0-9OILZSB]{2,4})\\b"
    )

    // Common stamp terms mapped to (IATA code, human-readable fallback display name)
    private val locationAliases: Map<String, Pair<String, String>> = linkedMapOf(
        "CHARLES DE GAULLE" to ("CDG" to "Paris (CDG)"),
        "LONDON CITY" to ("LCY" to "London (LCY)"),
        "ST PANCRAS" to ("LON" to "London (St Pancras)"),
        "NEW DELHI" to ("DEL" to "New Delhi (DEL)"),
        "ABU DHABI" to ("AUH" to "Abu Dhabi (AUH)"),
        "HEATHROW" to ("LHR" to "London (LHR)"),
        "GATWICK" to ("LGW" to "London (LGW)"),
        "STANSTED" to ("STN" to "London (STN)"),
        "MANCHESTER" to ("MAN" to "Manchester (MAN)"),
        "BIRMINGHAM" to ("BHX" to "Birmingham (BHX)"),
        "EDINBURGH" to ("EDI" to "Edinburgh (EDI)"),
        "TRIVANDRUM" to ("TRV" to "Thiruvananthapuram (TRV)"),
        "BENGALURU" to ("BLR" to "Bengaluru (BLR)"),
        "BANGALORE" to ("BLR" to "Bengaluru (BLR)"),
        "HYDERABAD" to ("HYD" to "Hyderabad (HYD)"),
        "FRANKFURT" to ("FRA" to "Frankfurt (FRA)"),
        "SCHIPHOL" to ("AMS" to "Amsterdam (AMS)"),
        "CALCUTTA" to ("CCU" to "Kolkata (CCU)"),
        "EUROSTAR" to ("LON" to "London (Eurostar)"),
        "GLASGOW" to ("GLA" to "Glasgow (GLA)"),
        "BRISTOL" to ("BRS" to "Bristol (BRS)"),
        "CHENNAI" to ("MAA" to "Chennai (MAA)"),
        "KOLKATA" to ("CCU" to "Kolkata (CCU)"),
        "CALICUT" to ("CCJ" to "Kozhikode (CCJ)"),
        "SHARJAH" to ("SHJ" to "Sharjah (SHJ)"),
        "COCHIN" to ("COK" to "Kochi (COK)"),
        "BOMBAY" to ("BOM" to "Mumbai (BOM)"),
        "MUMBAI" to ("BOM" to "Mumbai (BOM)"),
        "MADRAS" to ("MAA" to "Chennai (MAA)"),
        "LUTON" to ("LTN" to "London (LTN)"),
        "KOCHI" to ("COK" to "Kochi (COK)"),
        "DELHI" to ("DEL" to "New Delhi (DEL)"),
        "DUBAI" to ("DXB" to "Dubai (DXB)"),
        "DOHA" to ("DOH" to "Doha (DOH)")
    )

    private val ukLocationMarkers = listOf(
        "(LHR)", "(LGW)", "(STN)", "(LTN)", "(LCY)",
        "(MAN)", "(BHX)", "(EDI)", "(GLA)", "(BRS)",
        "ST PANCRAS", "EUROSTAR", "UNITED KINGDOM"
    )

    fun scan(text: String): ScanResult {
        if (text.isBlank()) {
            return ScanResult(trips = emptyList(), dates = emptyList(), type = ScanType.UNKNOWN)
        }

        val dateMatches = extractDateMatches(text)
        if (dateMatches.size <= 1) {
            val location = extractLocation(text)
            var type = detectType(text)
            if (type == ScanType.UNKNOWN && isUkImmigrationEntryStamp(text, location)) {
                type = ScanType.ARRIVAL
            }

            Log.d(TAG, "Scan detected type: $type (dates=${dateMatches.size}, hasLocation=${location != null})")

            if (dateMatches.isEmpty() && location == null) {
                return ScanResult(
                    trips = emptyList(),
                    dates = emptyList(),
                    type = type
                )
            }

            val trip = DetectedTrip(
                date = dateMatches.firstOrNull()?.first,
                location = location,
                type = type
            )
            val dates = dateMatches.map { it.first }
            return ScanResult(
                trips = listOf(trip),
                dates = dates,
                origin = if (type == ScanType.DEPARTURE) location else null,
                destination = if (type == ScanType.ARRIVAL) location else null,
                type = type
            )
        }

        val segments = splitMultiStampSegments(text, dateMatches)
        val trips = mutableListOf<DetectedTrip>()
        val seenKeys = mutableSetOf<String>()

        segments.forEachIndexed { idx, segment ->
            val segDates = extractDates(segment)
            val tripDate = segDates.firstOrNull() ?: dateMatches.getOrNull(idx)?.first ?: return@forEachIndexed
            val segLoc = extractLocation(segment)
            var segType = detectType(segment)
            if (segType == ScanType.UNKNOWN && isUkImmigrationEntryStamp(segment, segLoc)) {
                segType = ScanType.ARRIVAL
            }
            val key = "${tripDate}_${segLoc}_${segType}"
            if (seenKeys.add(key)) {
                trips.add(DetectedTrip(date = tripDate, location = segLoc, type = segType))
            }
        }

        val allDates = trips.mapNotNull { it.date }.ifEmpty { dateMatches.map { it.first } }
            .distinct()
            .sorted()
        val firstTrip = trips.firstOrNull() ?: DetectedTrip(date = allDates.firstOrNull())

        Log.d(TAG, "Multi-stamp scan extracted ${trips.size} trip(s) from ${dateMatches.size} date(s)")
        return ScanResult(
            trips = trips,
            dates = allDates,
            origin = if (firstTrip.type == ScanType.DEPARTURE) firstTrip.location else null,
            destination = if (firstTrip.type == ScanType.ARRIVAL) firstTrip.location else null,
            type = firstTrip.type
        )
    }

    /**
     * Parses spatially separated OCR text blocks (such as ML Kit Text.textBlocks from a full
     * passport page), falling back to [scan] when blocks do not isolate individual stamps.
     */
    fun scanBlocks(blockTexts: List<String>, fullText: String = blockTexts.joinToString("\n")): ScanResult {
        val blocks = blockTexts.map { it.trim() }.filter { it.isNotEmpty() }
        if (blocks.isEmpty()) return scan(fullText)

        val blockDates = blocks.map { extractDates(it) }
        val trips = mutableListOf<DetectedTrip>()
        val seenKeys = mutableSetOf<String>()

        for (i in blocks.indices) {
            val datesInBlock = blockDates[i]
            if (datesInBlock.isEmpty()) continue

            if (datesInBlock.size > 1) {
                scan(blocks[i]).trips.forEach { trip ->
                    val key = "${trip.date}_${trip.location}_${trip.type}"
                    if (seenKeys.add(key)) {
                        trips.add(trip)
                    }
                }
            } else {
                val date = datesInBlock.first()
                var location = extractLocation(blocks[i])
                var type = detectType(blocks[i])
                val neighborTexts = listOfNotNull(
                    blocks.getOrNull(i - 1)?.takeIf { blockDates[i - 1].isEmpty() },
                    blocks.getOrNull(i + 1)?.takeIf { blockDates[i + 1].isEmpty() }
                )

                // Borrow context from immediate neighbor blocks that do not carry a competing date
                if (location == null || type == ScanType.UNKNOWN) {
                    for (neighbor in neighborTexts) {
                        if (location == null) {
                            location = extractLocation(neighbor)
                        }
                        if (type == ScanType.UNKNOWN) {
                            type = detectType(neighbor)
                        }
                    }
                }

                if (type == ScanType.UNKNOWN) {
                    val combinedText = (listOf(blocks[i]) + neighborTexts).joinToString("\n")
                    if (isUkImmigrationEntryStamp(combinedText, location)) {
                        type = ScanType.ARRIVAL
                    }
                }

                val key = "${date}_${location}_${type}"
                if (seenKeys.add(key)) {
                    trips.add(DetectedTrip(date = date, location = location, type = type))
                }
            }
        }

        if (trips.isEmpty()) {
            return scan(fullText)
        }

        val allDates = trips.mapNotNull { it.date }.distinct().sorted()
        val firstTrip = trips.first()
        return ScanResult(
            trips = trips,
            dates = allDates,
            origin = if (firstTrip.type == ScanType.DEPARTURE) firstTrip.location else null,
            destination = if (firstTrip.type == ScanType.ARRIVAL) firstTrip.location else null,
            type = firstTrip.type
        )
    }

    fun isSuspiciousStampDate(
        date: LocalDate,
        profileArrivalDate: LocalDate? = null,
        today: LocalDate = LocalDate.now()
    ): Boolean {
        if (date.isAfter(today.plusDays(1))) return true
        if (date.isBefore(today.minusYears(10))) return true
        if (profileArrivalDate != null && date.isBefore(profileArrivalDate.minusDays(7))) return true
        return false
    }

    fun reconcileScanResults(
        ocrResult: ScanResult,
        aiResult: ScanResult?,
        singleStampMode: Boolean,
        profileArrivalDate: LocalDate? = null,
        today: LocalDate = LocalDate.now(),
        rawOcrText: String? = null
    ): ScanResult {
        val ocrPrimaryLocation = ocrResult.trips.firstOrNull { !it.location.isNullOrBlank() }?.location
        val baseTrips = if (aiResult != null && aiResult.trips.isNotEmpty()) {
            aiResult.trips
        } else {
            ocrResult.trips
        }

        if (baseTrips.isEmpty()) {
            return aiResult ?: ocrResult
        }

        val selectedTrips = if (singleStampMode && baseTrips.size > 1) {
            val primary = baseTrips.firstOrNull { trip ->
                trip.date != null &&
                    ocrPrimaryLocation != null &&
                    trip.location.equals(ocrPrimaryLocation, ignoreCase = true)
            } ?: baseTrips.firstOrNull { trip ->
                trip.date != null && !trip.location.isNullOrBlank()
            } ?: baseTrips.first()
            listOf(primary)
        } else {
            baseTrips
        }

        val singlePlausibleOcrDate = if (singleStampMode && ocrResult.dates.size == 1) {
            ocrResult.dates.first().takeUnless { isSuspiciousStampDate(it, profileArrivalDate, today) }
        } else {
            null
        }

        val resolvedTrips = selectedTrips.map { trip ->
            val tripDate = trip.date
            val dateResolvedTrip = when {
                tripDate != null && isSuspiciousStampDate(tripDate, profileArrivalDate, today) -> {
                    val plausibleOcrMatch = ocrResult.dates.firstOrNull { ocrDate ->
                        ocrDate.monthValue == tripDate.monthValue &&
                            ocrDate.dayOfMonth == tripDate.dayOfMonth &&
                            !isSuspiciousStampDate(ocrDate, profileArrivalDate, today)
                    }
                    if (plausibleOcrMatch != null) {
                        Log.w(TAG, "Replaced suspicious date $tripDate with plausible OCR date $plausibleOcrMatch")
                        trip.copy(date = plausibleOcrMatch, confidence = 1.0f)
                    } else {
                        Log.w(TAG, "Flagged suspicious stamp date $tripDate for verification")
                        trip.copy(confidence = minOf(trip.confidence, 0.4f))
                    }
                }
                singlePlausibleOcrDate != null &&
                    tripDate != null &&
                    tripDate.monthValue == singlePlausibleOcrDate.monthValue &&
                    tripDate.dayOfMonth == singlePlausibleOcrDate.dayOfMonth &&
                    tripDate.year != singlePlausibleOcrDate.year -> {
                    Log.w(TAG, "Preserved exact OCR date $singlePlausibleOcrDate over drifted AI year $tripDate")
                    trip.copy(date = singlePlausibleOcrDate, confidence = 1.0f)
                }
                singlePlausibleOcrDate != null &&
                    tripDate != null &&
                    tripDate.year == singlePlausibleOcrDate.year &&
                    tripDate.monthValue == singlePlausibleOcrDate.monthValue &&
                    tripDate.dayOfMonth in 1..9 &&
                    singlePlausibleOcrDate.dayOfMonth >= 10 &&
                    singlePlausibleOcrDate.dayOfMonth % 10 == tripDate.dayOfMonth -> {
                    Log.w(TAG, "Preserved 2-digit OCR day $singlePlausibleOcrDate over truncated AI day $tripDate")
                    trip.copy(date = singlePlausibleOcrDate, confidence = 1.0f)
                }
                else -> trip
            }

            // Guard against AI guessing a country capital, swapping countries, or reading a visa "Nationality" code
            if (singleStampMode && rawOcrText != null && aiResult != null) {
                val aiLocation = dateResolvedTrip.location
                val matchingOcrLocation = ocrResult.trips.firstOrNull { ocrTrip ->
                    !ocrTrip.location.isNullOrBlank() &&
                        (canonicalIataSuffixRegex.matches(ocrTrip.location) ||
                            ocrTrip.location == "United Kingdom" ||
                            ocrTrip.location == "India") &&
                        (ocrTrip.date == dateResolvedTrip.date || ocrResult.trips.size == 1)
                }?.location

                val aiIsNationalityFieldNoise = !aiLocation.isNullOrBlank() &&
                    Regex("\\bNATIONALITY\\s+${Regex.escape(aiLocation.trim())}\\b", RegexOption.IGNORE_CASE)
                        .containsMatchIn(rawOcrText)
                val aiIsMrzNoise = !aiLocation.isNullOrBlank() &&
                    Regex("<<${Regex.escape(aiLocation.trim())}|${Regex.escape(aiLocation.trim())}<<", RegexOption.IGNORE_CASE)
                        .containsMatchIn(rawOcrText)

                if (matchingOcrLocation != null &&
                    !matchingOcrLocation.equals(aiLocation, ignoreCase = true) &&
                    (aiLocation.isNullOrBlank() || aiIsNationalityFieldNoise || aiIsMrzNoise || !isLocationSupportedByText(aiLocation, rawOcrText))
                ) {
                    Log.w(TAG, "Preserved OCR location '$matchingOcrLocation' over unsupported AI location '$aiLocation'")
                    dateResolvedTrip.copy(location = matchingOcrLocation)
                } else {
                    dateResolvedTrip
                }
            } else {
                dateResolvedTrip
            }
        }.distinctBy { "${it.date}_${it.location}_${it.type}_${it.imagePath}" }

        val allDates = resolvedTrips.mapNotNull { it.date }.distinct().sorted()
        val firstTrip = resolvedTrips.firstOrNull()
        return ScanResult(
            trips = resolvedTrips,
            dates = allDates,
            origin = firstTrip?.takeIf { it.type == ScanType.DEPARTURE }?.location
                ?: aiResult?.origin
                ?: ocrResult.origin,
            destination = firstTrip?.takeIf { it.type == ScanType.ARRIVAL }?.location
                ?: aiResult?.destination
                ?: ocrResult.destination,
            type = firstTrip?.type ?: aiResult?.type ?: ocrResult.type
        )
    }

    private fun isLocationSupportedByText(location: String, text: String): Boolean {
        val upperText = text.uppercase(Locale.ENGLISH)
        val upperLoc = location.uppercase(Locale.ENGLISH).trim()
        val iataCode = canonicalIataSuffixRegex.matchEntire(upperLoc)?.groupValues?.get(1)
        val cityPart = upperLoc.substringBefore("(").trim()

        if (cityPart.length >= 3 && upperText.contains(cityPart)) return true
        if (iataCode != null) {
            if (Pattern.compile("\\b${Pattern.quote(iataCode)}\\b").matcher(upperText).find()) return true
            for ((alias, codeAndFallback) in locationAliases) {
                if (codeAndFallback.first == iataCode && upperText.contains(alias)) return true
            }
        }
        return false
    }

    private fun isUkImmigrationEntryStamp(text: String, location: String?): Boolean {
        if (location.isNullOrBlank()) return false
        val upperLoc = location.uppercase(Locale.ENGLISH)
        val isUkPort = ukLocationMarkers.any { upperLoc.contains(it) }
        if (!isUkPort) return false
        val upperText = text.uppercase(Locale.ENGLISH)
        return upperText.contains("IMMIGRATION OFFICER") ||
            hasUkBorderOrVisaCue(upperText)
    }

    private fun hasUkBorderOrVisaCue(upperText: String): Boolean {
        return upperText.contains("UK BORDER") ||
            upperText.contains("BORDER FORCE") ||
            upperText.contains("HOME OFFICE") ||
            upperText.contains("MON DROIT") ||
            upperText.contains("RESTRICTED WORK") ||
            upperText.contains("NO SPORTSPERSON") ||
            upperText.contains("NO PUBLIC FUNDS") ||
            upperText.contains("ENTRY CLEARANCE")
    }

    private fun splitMultiStampSegments(text: String, dateMatches: List<Pair<LocalDate, Int>>): List<String> {
        val paragraphs = text.split(Regex("\\r?\\n\\s*\\r?\\n")).filter { it.isNotBlank() }
        if (paragraphs.size >= 2 &&
            paragraphs.count { extractDates(it).isNotEmpty() } >= 2 &&
            paragraphs.all { extractDates(it).size <= 1 }
        ) {
            return paragraphs.filter { extractDates(it).isNotEmpty() }
        }

        val splitPoints = IntArray(dateMatches.size + 1)
        splitPoints[0] = 0
        splitPoints[dateMatches.size] = text.length

        for (i in 1 until dateMatches.size) {
            val prevOffset = dateMatches[i - 1].second
            val nextOffset = dateMatches[i].second
            val newlineIdx = findMiddleNewline(text, prevOffset, nextOffset)
            splitPoints[i] = newlineIdx ?: snapToWhitespace(text, (prevOffset + nextOffset) / 2, prevOffset, nextOffset)
        }

        return (dateMatches.indices).map { i ->
            text.substring(splitPoints[i], splitPoints[i + 1])
        }
    }

    private fun findMiddleNewline(text: String, start: Int, end: Int): Int? {
        if (start >= end) return null
        val newlines = mutableListOf<Int>()
        for (idx in start until end) {
            if (text[idx] == '\n') newlines.add(idx)
        }
        return if (newlines.isNotEmpty()) newlines[newlines.size / 2] else null
    }

    private fun snapToWhitespace(text: String, midpoint: Int, minBound: Int, maxBound: Int): Int {
        var left = midpoint
        var right = midpoint
        while (left > minBound || right < maxBound) {
            if (left > minBound && text[left].isWhitespace()) return left
            if (right < maxBound && text[right].isWhitespace()) return right
            if (left > minBound) left--
            if (right < maxBound) right++
        }
        return midpoint.coerceIn(minBound, maxBound)
    }

    private fun detectType(text: String): ScanType {
        val upperText = text.uppercase(Locale.ENGLISH)

        val hasStrongArrival = strongArrivalPatterns.any { it.matcher(upperText).find() }
        val hasStrongDeparture = strongDeparturePatterns.any { it.matcher(upperText).find() }

        return when {
            hasStrongArrival && !hasStrongDeparture -> ScanType.ARRIVAL
            hasStrongDeparture && !hasStrongArrival -> ScanType.DEPARTURE
            hasStrongArrival && hasStrongDeparture -> ScanType.UNKNOWN
            else -> {
                val hasWeakArrival = weakArrivalPatterns.any { it.matcher(upperText).find() }
                val hasWeakDeparture = weakDeparturePatterns.any { it.matcher(upperText).find() }
                when {
                    hasWeakArrival && !hasWeakDeparture -> ScanType.ARRIVAL
                    hasWeakDeparture && !hasWeakArrival -> ScanType.DEPARTURE
                    else -> ScanType.UNKNOWN
                }
            }
        }
    }

    fun normalizeOcrDateNoise(text: String): String {
        val asciiText = stripDiacriticsPreservingLength(text)
        // Repair blotted MAR ink like "2 1 HAR 2024" -> "2 1 MAR 2024" (only when sandwiched between day & 20xx)
        val repairedMarch = blottedMarchBetweenDayAndYearRegex.replace(asciiText) { match ->
            "${match.groupValues[1]}${match.groupValues[2]}MAR${match.groupValues[4]}${match.groupValues[5]}"
        }
        // Rejoin same-line date-wheel kerning gaps like "2 1 MAR 2024" -> " 21 MAR 2024" (length-preserving)
        val mergedSplitDay = splitDayBeforeMonthRegex.replace(repairedMarch) { match ->
            val d1Raw = match.groupValues[1]
            val gap = match.groupValues[2]
            val d2Raw = match.groupValues[3]
            val sep = match.groupValues[4]
            val month = match.groupValues[5]
            val combinedRaw = d1Raw + d2Raw
            if (combinedRaw.none { it in '0'..'9' }) {
                match.value
            } else {
                val repairedDay = repairNumericOcrToken(combinedRaw)
                val dayNum = repairedDay.toIntOrNull()
                if (dayNum != null && dayNum in 1..31) {
                    " ".repeat(gap.length) + repairedDay + sep + month
                } else {
                    match.value
                }
            }
        }
        // Rejoin same-line split 4-digit years like "21 MAR 20 24" -> "21 MAR 2024 " (length-preserving)
        val mergedSplitYear = splitYearAfterMonthRegex.replace(mergedSplitDay) { match ->
            val month = match.groupValues[1]
            val sep = match.groupValues[2]
            val y1 = repairNumericOcrToken(match.groupValues[3])
            val gap = match.groupValues[4]
            val y2 = repairNumericOcrToken(match.groupValues[5])
            val combinedYear = (y1 + y2).toIntOrNull()
            if (combinedYear != null && combinedYear in 2000..2099) {
                month + sep + y1 + y2 + " ".repeat(gap.length)
            } else {
                match.value
            }
        }
        return monthAdjacentDateRepairRegex.replace(mergedSplitYear) { match ->
            val day = repairNumericOcrToken(match.groupValues[1])
            val sep1 = match.groupValues[2]
            val month = match.groupValues[3]
            val sep2 = match.groupValues[4]
            val year = repairNumericOcrToken(match.groupValues[5])
            "$day$sep1$month$sep2$year"
        }
    }

    private fun stripDiacriticsPreservingLength(text: String): String {
        return buildString(text.length) {
            for (ch in text) {
                if (ch.code < 128) {
                    append(ch)
                } else {
                    val stripped = Normalizer.normalize(ch.toString(), Normalizer.Form.NFD)
                        .replace(combiningMarksRegex, "")
                    if (stripped.length == 1) append(stripped[0]) else append(ch)
                }
            }
        }
    }

    private fun repairNumericOcrToken(token: String): String {
        if (token.none { it in '0'..'9' }) return token
        return buildString(token.length) {
            for (ch in token) {
                append(
                    when (ch) {
                        'O', 'o' -> '0'
                        'I', 'i', 'l', 'L' -> '1'
                        'Z', 'z' -> '2'
                        'S', 's' -> '5'
                        'B' -> '8'
                        else -> ch
                    }
                )
            }
        }
    }

    fun extractDates(text: String): List<LocalDate> {
        return extractDateMatches(text)
            .map { it.first }
            .distinct()
            .sorted()
    }

    private fun extractDateMatches(text: String): List<Pair<LocalDate, Int>> {
        val repairedText = normalizeOcrDateNoise(text)
        // Preserve exact character indices (1:1 replacement) so offsets align with original text
        val normalized = buildString(repairedText.length) {
            for (ch in repairedText) {
                append(
                    when (ch) {
                        '\r', '\n', ',' -> ' '
                        '!', '|' -> '1'
                        else -> ch
                    }
                )
            }
        }

        val matches = mutableListOf<Pair<LocalDate, Int>>()
        val usedRanges = mutableListOf<IntRange>()
        val seenDates = mutableSetOf<LocalDate>()
        val maxFutureDate = LocalDate.now().plusMonths(3)
        val minPastDate = LocalDate.of(2000, 1, 1)

        for (pattern in datePatterns) {
            val matcher = pattern.matcher(normalized)
            while (matcher.find()) {
                val start = matcher.start()
                val end = matcher.end()
                if (usedRanges.any { start < it.last && end > it.first }) continue

                val dateStr = matcher.group().replace(multiSpaceRegex, " ").trim()
                for (formatter in dateFormats) {
                    try {
                        val date = LocalDate.parse(dateStr, formatter)
                        if (date.isAfter(minPastDate) && date.isBefore(maxFutureDate)) {
                            usedRanges.add(start until end)
                            if (seenDates.add(date)) {
                                matches.add(date to start)
                            }
                            break
                        }
                    } catch (_: DateTimeParseException) {
                        // Try next format
                    }
                }
            }
        }

        return matches.sortedBy { it.second }
    }

    private fun extractLocation(text: String): String? {
        // Normalize OCR digit/letter confusions only within tokens that already contain letters
        val baseUpper = text.uppercase(Locale.ENGLISH)
            .replace(Regex("\\bNATIONALITY\\s+[A-Z]{3}\\b"), "NATIONALITY")
            .replace(Regex("\\bINTL\\b"), "INTERNATIONAL")
            .replace(Regex("\\bAPT\\b"), "AIRPORT")

        val upperText = alphanumericTokenRegex.replace(baseUpper) { match ->
            val token = match.value
            if (token.any { it in 'A'..'Z' }) {
                token.replace('0', 'O').replace('1', 'I').replace('5', 'S')
            } else {
                token
            }
        }

        val allAirports = AirportData.getAllAirports()
        val airportsByCode = allAirports.associateBy { it.code }
        val candidates = mutableListOf<Pair<String, Int>>()
        val months = setOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")

        // 1. Gather airport database matches and their positions
        for (airport in allAirports) {
            // IATA Code match - ignore if it matches a month abbreviation
            if (!months.contains(airport.code)) {
                val codeMatcher = Pattern.compile("\\b${airport.code}\\b").matcher(upperText)
                if (codeMatcher.find()) {
                    candidates.add(AirportData.getDisplayName(airport.code) to codeMatcher.start())
                }
            }

            // City Name match
            val upperCity = airport.city.uppercase(Locale.ENGLISH)
            if (upperCity.length >= 3) {
                val cityMatcher = Pattern.compile("\\b${Pattern.quote(upperCity)}\\b").matcher(upperText)
                if (cityMatcher.find()) {
                    candidates.add(AirportData.getDisplayName(airport.code) to cityMatcher.start())
                }
            }

            // Full Airport Name match
            val upperName = airport.name.uppercase(Locale.ENGLISH)
            if (upperName.length > 10 && upperText.contains(upperName)) {
                candidates.add(AirportData.getDisplayName(airport.code) to upperText.indexOf(upperName))
            }
        }

        // 2. Gather common passport stamp port/city alias matches
        for ((alias, codeAndFallback) in locationAliases) {
            val aliasMatcher = Pattern.compile("\\b${Pattern.quote(alias)}\\b").matcher(upperText)
            if (aliasMatcher.find()) {
                val (iataCode, fallbackDisplay) = codeAndFallback
                val resolvedDisplay = if (iataCode != "LON" && airportsByCode.containsKey(iataCode)) {
                    AirportData.getDisplayName(iataCode)
                } else {
                    fallbackDisplay
                }
                candidates.add(resolvedDisplay to aliasMatcher.start())
            }
        }

        // 2b. Single-character OCR noise fallback on long single-word aliases (e.g., GOCHIN or COCHN -> COCHIN)
        if (candidates.isEmpty()) {
            val wordMatcher = Pattern.compile("\\b[A-Z]{5,}\\b").matcher(upperText)
            while (wordMatcher.find()) {
                val token = wordMatcher.group()
                if (isNoise(token)) continue
                for ((alias, codeAndFallback) in locationAliases) {
                    if (alias.contains(' ') || alias.length < 6) continue
                    if (isWithinEditDistanceOne(token, alias)) {
                        val (iataCode, fallbackDisplay) = codeAndFallback
                        val resolvedDisplay = if (iataCode != "LON" && airportsByCode.containsKey(iataCode)) {
                            AirportData.getDisplayName(iataCode)
                        } else {
                            fallbackDisplay
                        }
                        candidates.add(resolvedDisplay to wordMatcher.start())
                        break
                    }
                }
            }
        }

        if (candidates.isEmpty()) {
            // Try fallback marker logic, then explicit country / UK Border / UK Visa vignette cue
            return extractLocationFromMarkers(text)
                ?: when {
                    hasUkBorderOrVisaCue(upperText) -> "United Kingdom"
                    upperText.contains("IMMIGRATION INDIA") || upperText.contains("BUREAU OF IMMIGRATION") -> "India"
                    else -> null
                }
        }

        // 3. Score candidates based on proximity to markers and keywords
        val markerKeywords = listOf("AIRPORT", "INTERNATIONAL", "TERMINAL", "ARRIVED", "DEPARTED", "ENTRY", "EXIT")
        val keywordPositions = markerKeywords.flatMap { keyword ->
            val matcher = Pattern.compile("\\b$keyword\\b").matcher(upperText)
            val positions = mutableListOf<Int>()
            while (matcher.find()) positions.add(matcher.start())
            positions
        }

        if (keywordPositions.isEmpty()) {
            return candidates.first().first
        }

        // Pick the candidate closest to ANY keyword
        val bestMatch = candidates.minByOrNull { (_, pos) ->
            keywordPositions.minOf { kPos -> kotlin.math.abs(pos - kPos) }
        }

        return bestMatch?.first
    }

    private fun extractLocationFromMarkers(text: String): String? {
        val airportMarkers = listOf("AIRPORT", "INTL", "TERMINAL", "BORDER", "PORT", "STATION")
        val lines = text.split("\n")

        for (line in lines) {
            val upperLine = line.uppercase(Locale.ENGLISH)
            val words = upperLine.split(Regex("\\s+"))
            val cleanedWords = words.map { it.replace(Regex("[^A-Z]"), "") }
            if (airportMarkers.any { marker -> cleanedWords.contains(marker) }) {
                airportMarkers.forEach { marker ->
                    val index = cleanedWords.indexOfFirst { it == marker }
                    if (index > 0) {
                        for (i in (index - 1) downTo 0) {
                            val rawWord = words[i].uppercase(Locale.ENGLISH)
                            if (rawWord.none { it in 'A'..'Z' }) continue

                            val candidate = rawWord
                                .replace("0", "O")
                                .replace("1", "I")
                                .replace("5", "S")
                                .replace(Regex("[^A-Z]"), "")

                            if ((candidate.length >= 3) && (!isNoise(candidate))) {
                                val searchResult = AirportData.searchAirports(candidate)
                                if (searchResult.isNotEmpty()) {
                                    val match = searchResult.first()
                                    return AirportData.getDisplayName(match.code)
                                }
                                return formatDestination(candidate)
                            }
                        }
                    }
                }
            }
        }
        return null
    }

    private fun formatDestination(dest: String): String {
        return dest.lowercase(Locale.ENGLISH).replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(Locale.ENGLISH) else it.toString()
        }
    }

    private fun isNoise(word: String): Boolean {
        val noise = (strongArrivalKeywords + strongDepartureKeywords + listOf(
            "IN", "OUT", "IMMIGRATION",
            "JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC",
            "UNTIL", "STAMP", "OFFICER", "VISIT", "LEAVE", "PAGE", "DATE", "PASSPORT", "NUMBER",
            "ADMITTED", "EMPLOYMENT", "PROHIBITED", "REMAIN", "SIX", "MONTHS", "BRITISH", "UNITED",
            "AIRPORT", "INTL", "INTERNATIONAL", "TERMINAL", "STATION", "BORDER", "JNTL"
        )).distinct()
        return noise.contains(word)
    }

    internal fun resolveLocationAlias(text: String): String? {
        val upperText = text.uppercase(Locale.ENGLISH)
        val airportsByCode = AirportData.getAllAirports().associateBy { it.code }
        for ((alias, codeAndFallback) in locationAliases) {
            if (Pattern.compile("\\b${Pattern.quote(alias)}\\b").matcher(upperText).find()) {
                val (iataCode, fallbackDisplay) = codeAndFallback
                return if (iataCode != "LON" && airportsByCode.containsKey(iataCode)) {
                    AirportData.getDisplayName(iataCode)
                } else {
                    fallbackDisplay
                }
            }
        }
        val wordMatcher = Pattern.compile("\\b[A-Z]{5,}\\b").matcher(upperText)
        while (wordMatcher.find()) {
            val token = wordMatcher.group()
            if (isNoise(token)) continue
            for ((alias, codeAndFallback) in locationAliases) {
                if (alias.contains(' ') || alias.length < 6) continue
                if (isWithinEditDistanceOne(token, alias)) {
                    val (iataCode, fallbackDisplay) = codeAndFallback
                    return if (iataCode != "LON" && airportsByCode.containsKey(iataCode)) {
                        AirportData.getDisplayName(iataCode)
                    } else {
                        fallbackDisplay
                    }
                }
            }
        }
        return null
    }

    private fun hammingDistance(a: String, b: String): Int {
        var diff = 0
        for (i in a.indices) {
            if (a[i] != b[i]) diff++
        }
        return diff
    }

    private fun isWithinEditDistanceOne(a: String, b: String): Boolean {
        val lenDiff = kotlin.math.abs(a.length - b.length)
        if (lenDiff > 1) return false
        if (lenDiff == 0) return hammingDistance(a, b) == 1
        val shorter = if (a.length < b.length) a else b
        val longer = if (a.length < b.length) b else a
        var i = 0
        var j = 0
        var edits = 0
        while (i < shorter.length && j < longer.length) {
            if (shorter[i] == longer[j]) {
                i++
                j++
            } else {
                edits++
                if (edits > 1) return false
                j++
            }
        }
        return true
    }
}

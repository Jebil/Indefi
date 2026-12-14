package com.jebil.ukilrtracker.util

import android.graphics.Bitmap
import android.util.Log
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.ImagePart
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import com.jebil.ukilrtracker.util.analytics.AnalyticsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

object AiScanner {
    private const val TAG = "AiScanner"
    private var model: GenerativeModel? = null
    private val wordInRegex = Regex("\\bIN\\b", RegexOption.IGNORE_CASE)
    private val wordOutRegex = Regex("\\bOUT\\b", RegexOption.IGNORE_CASE)

    @Synchronized
    private fun getModel(): GenerativeModel {
        return model ?: Generation.getClient().also { model = it }
    }

    suspend fun checkStatus(): Int {
        return try {
            getModel().checkStatus()
        } catch (e: Exception) {
            Log.e(TAG, "Error checking AI status", e)
            FeatureStatus.UNAVAILABLE
        }
    }

    fun downloadModel(): Flow<DownloadStatus> {
        return getModel().download()
    }

    suspend fun refineScanResults(
        rawText: String,
        bitmap: Bitmap? = null,
        singleStampMode: Boolean = false,
        debugLogging: Boolean = false
    ): ScanResult? = withContext(Dispatchers.Default) {
        val startTime = System.currentTimeMillis()
        val modeInstruction = if (singleStampMode) {
            """
            Extract ONLY the SINGLE primary centered travel stamp visible in this image. Return a JSON array with AT MOST 1 object.
            Ignore cut-off, upside-down, or partial stamps at the edges of the frame, and ignore handwritten codes/numbers above or below the stamp (such as BRP/vignette numbers).
            """.trimIndent()
        } else {
            """
            Extract EVERY complete travel entry and exit stamp visible in this passport page image and OCR text.
            Only emit a stamp if it has its own clearly readable date — NEVER copy one stamp's date onto another partial stamp whose date is cut off or unreadable.
            Ignore handwritten passport/vignette numbers, issue/expiry dates, birthdates, and visa validity dates ("VALID UNTIL").
            """.trimIndent()
        }

        val promptText = """
            $modeInstruction
            Stamps may be faint, smudged, overlapping, or rotated (90/180/270 degrees).
            Return ONLY a JSON array (no markdown): [{"date": "YYYY-MM-DD", "location": "City (IATA)" or "City/Port", "type": "ARRIVAL" or "DEPARTURE"}]
            Critical Rules:
            - Read EVERY digit of the date strictly from the visible image pixels and OCR text; never guess or substitute a different year.
            - Two separated digits before a month name on a mechanical date wheel form a single two-digit day; never drop the leading day digit.
            - ARRIVAL: entry, arrived, admitted, leave to enter, UK "IMMIGRATION OFFICER" stamps with UK airports (Heathrow, Gatwick, Glasgow, Stansted, Luton, Manchester, Edinburgh), Schengen inward arrow, in.
            - DEPARTURE: exit, departed, exited, left, embarked, Schengen outward arrow, out.
            - Read the exact port or airport printed on the stamp and standardize it when identifiable (e.g., "London (LHR)", "Glasgow (GLA)", "London (LGW)", "Kochi (COK)"); never guess a city from only a country header. Never use the passport holder's "Nationality" field or MRZ line as the airport; if the airport name is obscured, output only the country printed on that stamp.
            - Fix OCR confusions (e.g., 0/O, 1/I, 5/S) and decipher stylized stamp dates (DD MMM YY, DD.MM.YY, DD/MM/YYYY).
            OCR: "$rawText"
        """.trimIndent()

        Log.i(TAG, "AI_SCANNER: >>> START Refinement Request (singleStampMode=$singleStampMode)")

        try {
            val request = if (bitmap != null) {
                generateContentRequest(ImagePart(bitmap), TextPart(promptText)) {
                    temperature = 0.1f
                    topK = 1
                }
            } else {
                generateContentRequest(TextPart(promptText)) {
                    temperature = 0.1f
                    topK = 1
                }
            }

            val response = getModel().generateContent(request)
            val duration = System.currentTimeMillis() - startTime
            Log.i(TAG, "AI_SCANNER: Response received in ${duration}ms")

            val jsonStr = response.candidates.firstOrNull()?.text ?: run {
                AnalyticsManager.logEvent(AnalyticsManager.EVENT_AI_SCAN_FAILED, mapOf("reason" to "no_candidates"))
                return@withContext null
            }

            if (debugLogging) {
                Log.d(TAG, "AI_SCANNER raw response: ${jsonStr.take(400)}")
            }

            val result = parseJsonResponse(jsonStr)
            if (result != null && result.trips.isNotEmpty()) {
                Log.i(TAG, "AI_SCANNER: Parsed ${result.trips.size} trip(s) in ${duration}ms")
                if (debugLogging) {
                    Log.d(TAG, "AI_SCANNER parsed trips: ${result.trips}")
                }
                AnalyticsManager.logEvent(AnalyticsManager.EVENT_AI_SCAN_SUCCESS)
            } else {
                AnalyticsManager.logEvent(AnalyticsManager.EVENT_AI_SCAN_FAILED, mapOf("reason" to "empty_or_invalid_json"))
            }
            result
        } catch (e: Exception) {
            Log.e(TAG, "Error refining results with AI", e)
            AnalyticsManager.logEvent(AnalyticsManager.EVENT_AI_SCAN_FAILED, mapOf("reason" to (e::class.simpleName ?: "exception")))
            null
        }
    }

    internal fun parseJsonResponse(jsonStr: String): ScanResult? {
        return try {
            val cleanedJson = jsonStr.replace("```json", "").replace("```", "").trim()

            val jsonStart = cleanedJson.indexOf("[")
            val jsonEnd = cleanedJson.lastIndexOf("]") + 1
            if (jsonStart == -1 || jsonEnd <= jsonStart) {
                val objStart = cleanedJson.indexOf("{")
                val objEnd = cleanedJson.lastIndexOf("}") + 1
                if (objStart != -1 && objEnd > objStart) {
                    val obj = JSONObject(cleanedJson.substring(objStart, objEnd))
                    return processJsonObject(obj)
                }
                return null
            }

            val jsonArray = JSONArray(cleanedJson.substring(jsonStart, jsonEnd))
            val trips = mutableListOf<DetectedTrip>()

            for (i in 0 until jsonArray.length()) {
                val json = jsonArray.getJSONObject(i)
                trips.add(parseTrip(json))
            }

            val validTrips = trips.asSequence().filter { it.date != null }.distinct().toList()
            if (validTrips.isEmpty()) return null
            val firstTrip = validTrips.first()

            ScanResult(
                trips = validTrips,
                dates = validTrips.mapNotNull { it.date },
                origin = if (firstTrip.type == ScanType.DEPARTURE) firstTrip.location else null,
                destination = if (firstTrip.type == ScanType.ARRIVAL) firstTrip.location else null,
                type = firstTrip.type,
            )
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing AI JSON response", e)
            null
        }
    }

    private fun parseTrip(json: JSONObject): DetectedTrip {
        val dateStr = if (!json.isNull("date")) json.optString("date") else null
        val location = if (!json.isNull("location")) json.optString("location") else null
        val typeStr = if (!json.isNull("type")) json.optString("type") else "UNKNOWN"

        val date = try {
            if (dateStr != null && dateStr != "null" && dateStr.isNotBlank()) {
                LocalDate.parse(dateStr.trim())
            } else null
        } catch (_: Exception) { null }

        val type = when {
            typeStr.contains("DEPART", ignoreCase = true) ||
                typeStr.contains("EXIT", ignoreCase = true) ||
                typeStr.contains("LEFT", ignoreCase = true) -> ScanType.DEPARTURE

            typeStr.contains("ARRIV", ignoreCase = true) ||
                typeStr.contains("ENTRY", ignoreCase = true) ||
                typeStr.contains("ADMIT", ignoreCase = true) -> ScanType.ARRIVAL

            wordOutRegex.containsMatchIn(typeStr) -> ScanType.DEPARTURE
            wordInRegex.containsMatchIn(typeStr) -> ScanType.ARRIVAL

            else -> ScanType.UNKNOWN
        }

        // Standardize location using our database if possible
        val standardizedLocation = location?.trim()?.takeIf { it.isNotBlank() }?.let { loc ->
            val search = AirportData.searchAirports(loc)
            if (search.isNotEmpty()) {
                AirportData.getDisplayName(search.first().code)
            } else loc
        }

        return DetectedTrip(date, standardizedLocation, type)
    }

    private fun processJsonObject(json: JSONObject): ScanResult? {
        val trip = parseTrip(json)
        if (trip.date == null) return null
        return ScanResult(
            trips = listOf(trip),
            dates = listOf(trip.date),
            origin = if (trip.type == ScanType.DEPARTURE) trip.location else null,
            destination = if (trip.type == ScanType.ARRIVAL) trip.location else null,
            type = trip.type,
        )
    }
}

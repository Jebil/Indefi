package com.jebil.ukilrtracker.util

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

data class Airport(val code: String, val name: String, val city: String, val country: String)

object AirportData {
    private const val TAG = "AirportData"

    @Volatile
    private var airportsList: List<Airport> = emptyList()

    suspend fun loadAirports(context: Context) = withContext(Dispatchers.IO) {
        if (airportsList.isNotEmpty()) return@withContext

        try {
            val json = context.assets.open("airports.json")
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            loadAirportsFromJson(json)
            Log.d(TAG, "Loaded ${airportsList.size} airports from assets")
        } catch (e: Exception) {
            Log.e(TAG, "Error loading airports from assets", e)
        }
    }

    fun loadAirportsFromJson(json: String) {
        try {
            val jsonArray = JSONArray(json)
            val mutableList = mutableListOf<Airport>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val iata = obj.optString("iata_code")
                if ((iata.isNotEmpty()) && (iata != "null")) {
                    mutableList.add(
                        Airport(
                            code = iata,
                            name = obj.optString("name"),
                            city = obj.optString("municipality"),
                            country = obj.optString("iso_country"),
                        )
                    )
                }
            }
            airportsList = mutableList
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing airports JSON", e)
        }
    }

    fun searchAirports(query: String): List<Airport> {
        if (query.length < 2) return emptyList()
        val upperQuery = query.uppercase().trim()

        // 1. Exact IATA code match returns immediately
        airportsList.find { it.code == upperQuery }?.let { return listOf(it) }

        // 2. Exact city or airport name match returns all matching airports (up to 10)
        val directMatches = airportsList.filter {
            it.city.uppercase() == upperQuery || it.name.uppercase() == upperQuery
        }
        if (directMatches.isNotEmpty()) return directMatches.take(10)

        // 3. Split query into words and filter out common airport/country "noise" for scoring
        val noiseWords = setOf(
            "AIRPORT", "INTERNATIONAL", "INTL", "INT", "TERMINAL", "STATION", "PORT",
            "INDIA", "IND", "KINGDOM", "UNITED", "IMMIGRATION", "BUREAU", "OFFICER",
            "BORDER", "FORCE", "ARRIVED", "DEPARTED", "ARRIVAL", "DEPARTURE"
        )
        val words = upperQuery.split(Regex("[\\s,!*.*()/-]+"))
            .filter { it.length >= 3 }
            .distinct()

        val significantWords = words.filter { !noiseWords.contains(it) }
        if (significantWords.isEmpty()) return emptyList()

        return airportsList.asSequence().map { airport ->
            val airportName = airport.name.uppercase()
            val airportCity = airport.city.uppercase()
            val airportCode = airport.code

            // Calculate score: how many significant words match?
            var score = 0
            if (airportCode == upperQuery || significantWords.contains(airportCode)) score += 1000

            significantWords.forEach { word ->
                if (airportCity == word || (word.length >= 4 && airportCity.contains(word))) score += 50
                if (word.length >= 4 && airportName.contains(word)) score += 40
            }

            // Bonus for city prefix match (only for 4+ char queries to avoid 3-letter false positives)
            if (upperQuery.length >= 4 && airportCity.startsWith(upperQuery)) {
                score += 20
            } else if (significantWords.isNotEmpty() && significantWords.first().length >= 4 &&
                airportCity.startsWith(significantWords.first())
            ) {
                score += 20
            }

            airport to score
        }.filter { it.second > 0 }
        .sortedByDescending { it.second }
        .map { it.first }
        .take(10)
        .toList()
    }

    fun getDisplayName(code: String): String {
        return airportsList.find { it.code == code.uppercase() }?.let { "${it.city} (${it.code})" } ?: code
    }

    fun standardizeLocation(input: String?): String? {
        if (input.isNullOrBlank()) return input
        
        val normalizedInput = input.uppercase()
            .replace(Regex("\\bINTL\\b"), "INTERNATIONAL")
            .replace(Regex("\\bINT\\b"), "INTERNATIONAL")
            .replace(Regex("\\bAPT\\b"), "AIRPORT")
            .trim()

        // 1. Try exact code match
        airportsList.find { it.code.equals(normalizedInput, ignoreCase = true) }?.let { return getDisplayName(it.code) }

        // 2. Try to see if it's already a standardized name "City (CODE)"
        val regex = Regex(".*\\(([A-Z]{3})\\)$")
        val matchResult = regex.find(normalizedInput)
        if (matchResult != null) {
            val code = matchResult.groupValues[1]
            if (airportsList.any { it.code == code }) return input
        }

        // 3. Try fuzzy search
        val search = searchAirports(normalizedInput)
        if (search.isNotEmpty()) {
            return getDisplayName(search.first().code)
        }

        // 4. Fallback to OcrParser fuzzy airport alias matching for 1-char OCR typos (e.g., "COCHN INTERNATIONAL AIRPORT")
        OcrParser.resolveLocationAlias(normalizedInput)?.let { return it }

        return input
    }

    fun getAllAirports(): List<Airport> = airportsList
}

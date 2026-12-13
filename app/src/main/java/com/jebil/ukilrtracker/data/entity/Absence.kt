package com.jebil.ukilrtracker.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate

@Entity(
    tableName = "absences",
    foreignKeys = [
        ForeignKey(
            entity = Profile::class,
            parentColumns = ["id"],
            childColumns = ["profileId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["profileId"])]
)
data class Absence(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val profileId: Long,
    
    // Outbound info
    val departureDate: LocalDate? = null,
    val departurePort: String? = null, // UK Port left from
    val overseasDest: String? = null,   // Destination reached abroad
    
    // Inbound info
    val returnDate: LocalDate? = null,
    val returnPort: String? = null,    // UK Port returned to
    val overseasOrigin: String? = null, // Overseas port left from
    
    val intermediateStops: List<String> = emptyList(), // e.g. ["Kochi", "Dubai"]
    val evidenceIds: List<Long> = emptyList(), // All stamps that form this absence
    
    val isOngoing: Boolean = false,
    val isPartial: Boolean = false, // True if we only have half a leg (e.g. Left Kochi but no Arrived London)
    val purpose: String? = null
)

// Extension to bridge types
fun Absence.toTrip(): Trip {
    val cleanDepPort = departurePort?.trim()?.takeIf { it.isNotBlank() }
    val cleanReturnPort = returnPort?.trim()?.takeIf { it.isNotBlank() }
    val cleanOverseasDest = overseasDest?.trim()?.takeIf { it.isNotBlank() }
    val cleanOverseasOrig = overseasOrigin?.trim()?.takeIf { it.isNotBlank() }
    val cleanStops = intermediateStops.mapNotNull { it.trim().takeIf { stop -> stop.isNotBlank() } }

    val overseasPorts = buildList {
        cleanOverseasDest?.let { add(it) }
        addAll(cleanStops)
        cleanOverseasOrig?.let { add(it) }
    }.distinctBy { it.uppercase() }

    val destination = overseasPorts.takeIf { it.isNotEmpty() }?.joinToString(" / ")
    val origin = cleanDepPort
        ?: if (destination != null || cleanReturnPort != null) "United Kingdom" else null

    return Trip(
        id = id,
        profileId = profileId,
        startDate = departureDate ?: returnDate ?: LocalDate.now(),
        endDate = returnDate ?: LocalDate.now(),
        origin = origin,
        destination = destination,
        returnPort = cleanReturnPort,
        purpose = purpose,
        isReturnPending = isOngoing
    )
}

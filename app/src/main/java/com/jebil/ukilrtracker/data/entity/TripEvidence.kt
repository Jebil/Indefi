package com.jebil.ukilrtracker.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.jebil.ukilrtracker.util.ScanType
import java.time.LocalDate

@Entity(
    tableName = "trip_evidence",
    foreignKeys = [
        ForeignKey(
            entity = Profile::class,
            parentColumns = ["id"],
            childColumns = ["profileId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["profileId"]),
        Index(value = ["profileId", "date", "location", "type"], unique = true)
    ]
)
data class TripEvidence(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val profileId: Long,
    val date: LocalDate,
    val location: String?,
    val type: ScanType,
    val source: String = "SCAN", // "SCAN" or "MANUAL"
    val imagePath: String? = null,
    val purpose: String? = null
)

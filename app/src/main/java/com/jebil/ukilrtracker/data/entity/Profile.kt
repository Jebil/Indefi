package com.jebil.ukilrtracker.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.LocalDate

@Entity(tableName = "profiles")
data class Profile(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val dateOfArrival: LocalDate?,
    val passportNumber: String? = null,
    val nationality: String? = null,
    val dateOfBirth: LocalDate? = null,
    val visaType: VisaType? = null
)

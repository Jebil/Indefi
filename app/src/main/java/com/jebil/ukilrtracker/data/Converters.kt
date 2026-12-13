package com.jebil.ukilrtracker.data

import androidx.room.TypeConverter
import com.jebil.ukilrtracker.data.entity.VisaType
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class Converters {
    private val formatter = DateTimeFormatter.ISO_LOCAL_DATE

    @TypeConverter
    fun fromString(value: String?): LocalDate? {
        return value?.let { LocalDate.parse(it, formatter) }
    }

    @TypeConverter
    fun dateToString(date: LocalDate?): String? {
        return date?.format(formatter)
    }

    @TypeConverter
    fun fromVisaType(value: VisaType?): String? {
        return value?.name
    }

    @TypeConverter
    fun toVisaType(value: String?): VisaType? {
        return value?.let { runCatching { enumValueOf<VisaType>(it) }.getOrNull() }
    }

    @TypeConverter
    fun fromLongList(value: List<Long>): String {
        return value.joinToString(",")
    }

    @TypeConverter
    fun toLongList(value: String): List<Long> {
        return if (value.isBlank()) emptyList() else value.split(",").mapNotNull { it.toLongOrNull() }
    }

    @TypeConverter
    fun fromStringList(value: List<String>): String {
        return value.joinToString("|") // Using | as pipe because city names might contain commas
    }

    @TypeConverter
    fun toStringList(value: String): List<String> {
        return if (value.isBlank()) emptyList() else value.split("|")
    }
}

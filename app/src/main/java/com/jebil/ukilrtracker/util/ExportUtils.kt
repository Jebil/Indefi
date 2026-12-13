package com.jebil.ukilrtracker.util

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.widget.Toast
import androidx.core.content.FileProvider
import com.jebil.ukilrtracker.data.entity.Profile
import com.jebil.ukilrtracker.data.entity.Trip
import com.jebil.ukilrtracker.util.analytics.AnalyticsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

object ExportUtils {

    private val CSV_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val PDF_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy")
    private val PDF_RANGE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yy")
    private val PDF_TIMESTAMP_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm")

    internal fun sanitizeFileName(name: String): String {
        val cleaned = name.trim()
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .replace(Regex("\\.{2,}"), "_")
            .trimStart('.', '_')
        return cleaned.ifBlank { "profile" }
    }

    internal fun escapeCsvCell(value: String?): String {
        if (value.isNullOrEmpty()) return ""
        val firstChar = value.first()
        val trimmedFirst = value.trimStart().firstOrNull()
        val formulaChars = charArrayOf('=', '+', '-', '@', '\t', '\r')
        val neutralized = if (firstChar in formulaChars || (trimmedFirst != null && trimmedFirst in formulaChars)) {
            "'$value"
        } else {
            value
        }
        val needsQuotes = neutralized.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuotes) {
            "\"${neutralized.replace("\"", "\"\"")}\""
        } else {
            neutralized
        }
    }

    private fun cleanupOldExports(cacheDir: File) {
        val cutoff = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(1)
        cacheDir.listFiles { _, name ->
            name.endsWith("_trips.csv", ignoreCase = true) || name.endsWith("_trips.pdf", ignoreCase = true)
        }?.forEach { file ->
            if (file.lastModified() < cutoff) {
                file.delete()
            }
        }
    }

    internal fun buildCsvContent(profile: Profile, trips: List<Trip>): String = buildString {
        append("Profile Information\n")
        append("Name,${escapeCsvCell(profile.name)}\n")
        append("Arrival Date,${escapeCsvCell(profile.dateOfArrival?.format(CSV_DATE_FORMATTER) ?: "Pending")}\n")
        append("Passport,${escapeCsvCell(profile.passportNumber)}\n")
        append("Nationality,${escapeCsvCell(profile.nationality)}\n")
        append("DOB,${escapeCsvCell(profile.dateOfBirth?.format(CSV_DATE_FORMATTER))}\n")
        append("Visa Type,${escapeCsvCell(profile.visaType?.displayName)}\n")
        append("\n")
        append("Absence History\n")
        append("Start Date,End Date,Origin,Destination,Return Port,Purpose,UKVI Whole Days Outside\n")
        trips.sortedBy { it.startDate }.forEach { trip ->
            val row = listOf(
                escapeCsvCell(trip.startDate.format(CSV_DATE_FORMATTER)),
                escapeCsvCell(trip.endDate.format(CSV_DATE_FORMATTER)),
                escapeCsvCell(trip.origin),
                escapeCsvCell(trip.destination),
                escapeCsvCell(trip.returnPort),
                escapeCsvCell(trip.purpose),
                trip.ukviAbsentDays.toString(),
            ).joinToString(",")
            append("$row\n")
        }
    }

    suspend fun exportTripsToCsv(context: Context, profile: Profile, trips: List<Trip>): Result<File> = withContext(Dispatchers.IO) {
        try {
            cleanupOldExports(context.cacheDir)
            val safeName = sanitizeFileName(profile.name)
            val file = File(context.cacheDir, "${safeName}_trips.csv")

            file.writeText(buildCsvContent(profile, trips))

            AnalyticsManager.logEvent(AnalyticsManager.EVENT_EXPORT_CSV, mapOf("trip_count" to trips.size))
            withContext(Dispatchers.Main) {
                shareFile(context, file, "text/csv", "ILR Trip History (CSV) - ${profile.name}")
            }
            Result.success(file)
        } catch (e: Exception) {
            withContext(Dispatchers.Main) {
                Toast.makeText(context, "Failed to export CSV: ${e.message}", Toast.LENGTH_LONG).show()
            }
            Result.failure(e)
        }
    }

    suspend fun exportTripsToPdf(context: Context, profile: Profile, trips: List<Trip>): Result<File> = withContext(Dispatchers.IO) {
        val pdfDocument = PdfDocument()
        try {
            cleanupOldExports(context.cacheDir)
            val safeName = sanitizeFileName(profile.name)
            val file = File(context.cacheDir, "${safeName}_trips.pdf")

            val titlePaint = Paint().apply {
                textSize = 24f
                isFakeBoldText = true
                color = android.graphics.Color.BLACK
            }
            val subTitlePaint = Paint().apply {
                textSize = 14f
                isFakeBoldText = true
                color = android.graphics.Color.DKGRAY
            }
            val headerPaint = Paint().apply {
                textSize = 11f
                isFakeBoldText = true
                color = android.graphics.Color.BLACK
            }
            val textPaint = Paint().apply {
                textSize = 10f
                color = android.graphics.Color.BLACK
            }
            val labelPaint = Paint().apply {
                textSize = 10f
                isFakeBoldText = true
                color = android.graphics.Color.GRAY
            }
            val linePaint = Paint().apply {
                strokeWidth = 1f
                color = android.graphics.Color.LTGRAY
            }
            val blackLinePaint = Paint().apply {
                strokeWidth = 2f
                color = android.graphics.Color.BLACK
            }

            var pageNumber = 1
            var pageInfo = PdfDocument.PageInfo.Builder(595, 842, pageNumber).create() // A4 size
            val pageWidth = pageInfo.pageWidth.toFloat()

            val footerPaint = Paint().apply {
                textSize = 8f
                color = android.graphics.Color.GRAY
                textAlign = Paint.Align.CENTER
            }

            fun drawFooter(c: Canvas, pNum: Int) {
                c.drawText(
                    "Report generated on ${LocalDateTime.now().format(PDF_TIMESTAMP_FORMATTER)} • Page $pNum",
                    pageWidth / 2,
                    820f,
                    footerPaint,
                )
            }

            var page = pdfDocument.startPage(pageInfo)
            var canvas = page.canvas
            var y = 60f
            val margin = 40f

            // Header Section
            canvas.drawText("ILR Absence Report", margin, y, titlePaint)
            y += 10f
            canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
            y += 30f

            fun drawInfoRow(label: String, value: String, x: Float, yPos: Float) {
                canvas.drawText(label, x, yPos, labelPaint)
                canvas.drawText(value, x + 80f, yPos, textPaint)
            }

            drawInfoRow("Name:", profile.name, margin, y)
            drawInfoRow("Nationality:", profile.nationality ?: "N/A", pageWidth / 2, y)
            y += 20f
            drawInfoRow("Arrival Date:", profile.dateOfArrival?.format(PDF_DATE_FORMATTER) ?: "Pending Scan", margin, y)
            drawInfoRow("Passport:", profile.passportNumber ?: "N/A", pageWidth / 2, y)
            y += 20f
            drawInfoRow("Visa Type:", profile.visaType?.displayName ?: "N/A", margin, y)
            drawInfoRow("Date of Birth:", profile.dateOfBirth?.format(PDF_DATE_FORMATTER) ?: "N/A", pageWidth / 2, y)

            y += 45f
            canvas.drawText("Absence Summary (UKVI Rules)", margin, y, subTitlePaint)
            y += 25f

            val totalDays = trips.sumOf { it.ukviAbsentDays }
            drawInfoRow("Total Absences:", trips.size.toString(), margin, y)
            drawInfoRow("UKVI Whole Days:", "$totalDays days", pageWidth / 2, y)

            y += 40f
            canvas.drawText("Detailed History", margin, y, subTitlePaint)
            y += 20f

            val tableHeaderPaint = Paint(headerPaint).apply { textSize = 10f }
            val tableTextPaint = Paint(textPaint).apply { textSize = 9.5f }
            val columns = listOf("Dates", "Origin", "Destination", "Return Port", "Purpose", "Days")
            val xPositions = listOf(margin, 142f, 234f, 333f, 427f, 515f)
            val colMaxWidths = listOf(98f, 88f, 95f, 90f, 82f, 40f)

            columns.forEachIndexed { index, title ->
                canvas.drawText(title, xPositions[index], y, tableHeaderPaint)
            }
            y += 10f
            canvas.drawLine(margin, y, pageWidth - margin, y, blackLinePaint)
            y += 20f

            trips.sortedByDescending { it.startDate }.forEach { trip ->
                if (y > 780) {
                    drawFooter(canvas, pageNumber)
                    pdfDocument.finishPage(page)

                    pageNumber++
                    pageInfo = PdfDocument.PageInfo.Builder(595, 842, pageNumber).create()
                    page = pdfDocument.startPage(pageInfo)
                    canvas = page.canvas
                    y = 60f

                    columns.forEachIndexed { index, title ->
                        canvas.drawText(title, xPositions[index], y, tableHeaderPaint)
                    }
                    y += 10f
                    canvas.drawLine(margin, y, pageWidth - margin, y, blackLinePaint)
                    y += 20f
                }

                val days = trip.ukviAbsentDays
                val dateRange = "${trip.startDate.format(PDF_RANGE_FORMATTER)} - ${trip.endDate.format(PDF_RANGE_FORMATTER)}"

                canvas.drawText(ellipsizeToWidth(dateRange, tableTextPaint, colMaxWidths[0]), xPositions[0], y, tableTextPaint)
                canvas.drawText(ellipsizeToWidth(trip.origin ?: "-", tableTextPaint, colMaxWidths[1]), xPositions[1], y, tableTextPaint)
                canvas.drawText(ellipsizeToWidth(trip.destination ?: "-", tableTextPaint, colMaxWidths[2]), xPositions[2], y, tableTextPaint)
                canvas.drawText(ellipsizeToWidth(trip.returnPort ?: "-", tableTextPaint, colMaxWidths[3]), xPositions[3], y, tableTextPaint)
                canvas.drawText(ellipsizeToWidth(trip.purpose ?: "-", tableTextPaint, colMaxWidths[4]), xPositions[4], y, tableTextPaint)
                canvas.drawText(days.toString(), xPositions[5], y, tableTextPaint)

                y += 15f
                canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
                y += 20f
            }

            drawFooter(canvas, pageNumber)
            pdfDocument.finishPage(page)

            FileOutputStream(file).use { pdfDocument.writeTo(it) }

            AnalyticsManager.logEvent(AnalyticsManager.EVENT_EXPORT_PDF, mapOf("trip_count" to trips.size))
            withContext(Dispatchers.Main) {
                shareFile(context, file, "application/pdf", "ILR Absence Report - ${profile.name}")
            }
            Result.success(file)
        } catch (e: Exception) {
            withContext(Dispatchers.Main) {
                Toast.makeText(context, "Failed to export PDF: ${e.message}", Toast.LENGTH_LONG).show()
            }
            Result.failure(e)
        } finally {
            pdfDocument.close()
        }
    }

    private fun ellipsizeToWidth(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + ellipsis) > maxWidth) {
            end--
        }
        return text.substring(0, end).trimEnd() + ellipsis
    }

    private fun shareFile(context: Context, file: File, mimeType: String, subject: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Export Trip History"))
    }
}

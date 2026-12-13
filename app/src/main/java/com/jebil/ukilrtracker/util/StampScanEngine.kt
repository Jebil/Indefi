package com.jebil.ukilrtracker.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.util.Log
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.Duration.Companion.seconds

object StampScanEngine {
    private const val TAG = "StampScanEngine"

    suspend fun analyzeBitmap(
        sourceBitmap: Bitmap,
        textRecognizer: TextRecognizer,
        isAiEnabled: Boolean,
        singleStampMode: Boolean,
        profileArrivalDate: LocalDate? = null,
        debugLogging: Boolean = false,
        onStageUpdate: suspend (String) -> Unit = {}
    ): ScanResult {
        var enhancedBmp: Bitmap? = null
        var aiBmp: Bitmap? = null
        return try {
            // Pass 1: Clean natural RGB OCR at 0 deg first so contrast filtering cannot corrupt digits
            onStageUpdate("Reading stamp text…")
            val rawVision0 = textRecognizer.process(InputImage.fromBitmap(sourceBitmap, 0)).awaitTask()
            var (bestText, bestOcrResult) = parseVisionForStamps(
                visionText = rawVision0,
                effectiveWidth = sourceBitmap.width,
                effectiveHeight = sourceBitmap.height,
                singleStampMode = singleStampMode
            )

            if (debugLogging) {
                Log.d(TAG, "Pass1 raw OCR='${rawVision0.text.replace("\n", " | ")}' dates=${bestOcrResult.dates}")
            }

            // Pass 2: Gentle contrast boost fallback only if Pass 1 missed dates or only saw suspicious dates
            if (bestOcrResult.dates.isEmpty() || !hasPlausibleDate(bestOcrResult, profileArrivalDate)) {
                onStageUpdate("Enhancing faint ink contrast…")
                enhancedBmp = withContext(Dispatchers.Default) { enhanceForOcr(sourceBitmap) }
                val enhancedVision0 = textRecognizer.process(InputImage.fromBitmap(enhancedBmp, 0)).awaitTask()
                val (enhText, enhOcrResult) = parseVisionForStamps(
                    visionText = enhancedVision0,
                    effectiveWidth = enhancedBmp.width,
                    effectiveHeight = enhancedBmp.height,
                    singleStampMode = singleStampMode
                )
                if (debugLogging) {
                    Log.d(TAG, "Pass2 contrast OCR='${enhancedVision0.text.replace("\n", " | ")}' dates=${enhOcrResult.dates}")
                }

                val bestPlausible = hasPlausibleDate(bestOcrResult, profileArrivalDate)
                val enhPlausible = hasPlausibleDate(enhOcrResult, profileArrivalDate)
                if ((!bestPlausible && enhPlausible) ||
                    (bestOcrResult.dates.isEmpty() && enhOcrResult.dates.isNotEmpty()) ||
                    (bestOcrResult.trips.isEmpty() && enhOcrResult.trips.isNotEmpty())
                ) {
                    bestOcrResult = enhOcrResult
                    bestText = enhText
                }
            }

            // Pass 3: Multi-rotation fallback for sideways or upside-down stamps
            if (bestOcrResult.dates.isEmpty()) {
                onStageUpdate("Checking rotated stamps…")
                for (rotationDeg in listOf(90, 270, 180)) {
                    val effW = if (rotationDeg % 180 != 0) sourceBitmap.height else sourceBitmap.width
                    val effH = if (rotationDeg % 180 != 0) sourceBitmap.width else sourceBitmap.height

                    val rawRotVision = textRecognizer.process(InputImage.fromBitmap(sourceBitmap, rotationDeg)).awaitTask()
                    val (rotText, rotParsed) = parseVisionForStamps(rawRotVision, effW, effH, singleStampMode)
                    if (rotParsed.dates.size > bestOcrResult.dates.size ||
                        (bestOcrResult.trips.isEmpty() && rotParsed.trips.isNotEmpty())
                    ) {
                        bestOcrResult = rotParsed
                        bestText = rotText
                    }

                    if (bestOcrResult.dates.isEmpty() && enhancedBmp != null) {
                        val enhRotVision = textRecognizer.process(InputImage.fromBitmap(enhancedBmp, rotationDeg)).awaitTask()
                        val (enhRotText, enhRotParsed) = parseVisionForStamps(enhRotVision, effW, effH, singleStampMode)
                        if (enhRotParsed.dates.size > bestOcrResult.dates.size ||
                            (bestOcrResult.trips.isEmpty() && enhRotParsed.trips.isNotEmpty())
                        ) {
                            bestOcrResult = enhRotParsed
                            bestText = enhRotText
                        }
                    }

                    if (hasPlausibleDate(bestOcrResult, profileArrivalDate) || bestOcrResult.dates.isNotEmpty()) {
                        if (debugLogging) {
                            Log.d(TAG, "Pass3 rotation=$rotationDeg deg matched dates=${bestOcrResult.dates}")
                        }
                        break
                    }
                }
            }

            // Pass 4: Gemini AI visual + OCR refinement at higher resolution
            val aiInputText = OcrParser.normalizeOcrDateNoise(bestText)
            val aiResult = if (isAiEnabled) {
                onStageUpdate("Refining with Gemini AI…")
                aiBmp = withContext(Dispatchers.Default) {
                    scaleBitmap(sourceBitmap, maxDim = 1024)
                }
                try {
                    withTimeoutOrNull(15.seconds) {
                        AiScanner.refineScanResults(
                            rawText = aiInputText,
                            bitmap = aiBmp,
                            singleStampMode = singleStampMode,
                            debugLogging = debugLogging
                        )
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "AI Timeout or error", e)
                    null
                }
            } else {
                null
            }

            // Pass 5: Cross-check OCR vs AI and guard against year misreads / single-stamp border noise
            val reconciled = withContext(Dispatchers.Default) {
                OcrParser.reconcileScanResults(
                    ocrResult = bestOcrResult,
                    aiResult = aiResult,
                    singleStampMode = singleStampMode,
                    profileArrivalDate = profileArrivalDate,
                    rawOcrText = aiInputText
                )
            }

            if (debugLogging) {
                Log.d(TAG, "Pass5 reconciled (${reconciled.trips.size}): ${reconciled.trips}")
            }

            reconciled
        } finally {
            if (aiBmp != null && aiBmp != sourceBitmap) {
                aiBmp.recycle()
            }
            if (enhancedBmp != null && enhancedBmp != sourceBitmap) {
                enhancedBmp.recycle()
            }
        }
    }

    fun scaleBitmap(source: Bitmap, maxDim: Int): Bitmap {
        if (source.width <= maxDim && source.height <= maxDim) return source
        val scale = maxDim.toFloat() / maxOf(source.width, source.height)
        return source.scale(
            width = (source.width * scale).toInt().coerceAtLeast(1),
            height = (source.height * scale).toInt().coerceAtLeast(1),
            filter = true
        )
    }

    private fun extractRelevantBlocks(
        visionText: Text,
        bitmapWidth: Int,
        bitmapHeight: Int,
        singleStampMode: Boolean
    ): Pair<List<String>, String> {
        val allBlocks = visionText.textBlocks
        if (!singleStampMode || allBlocks.isEmpty()) {
            return allBlocks.map { it.text } to visionText.text
        }

        val minX = (bitmapWidth * 0.08f).toInt()
        val maxX = (bitmapWidth * 0.92f).toInt()
        val minY = (bitmapHeight * 0.14f).toInt()
        val maxY = (bitmapHeight * 0.86f).toInt()
        val centralBlocks = allBlocks.filter { block ->
            val box = block.boundingBox ?: return@filter true
            box.bottom > minY && box.top < maxY && box.right > minX && box.left < maxX
        }

        val centralTexts = centralBlocks.map { it.text }
        val centralFull = centralTexts.joinToString("\n")
        return if (centralTexts.isNotEmpty() && OcrParser.extractDates(centralFull).isNotEmpty()) {
            centralTexts to centralFull
        } else {
            allBlocks.map { it.text } to visionText.text
        }
    }

    private fun hasPlausibleDate(result: ScanResult, profileArrivalDate: LocalDate?): Boolean =
        result.dates.any { !OcrParser.isSuspiciousStampDate(it, profileArrivalDate) }

    private suspend fun parseVisionForStamps(
        visionText: Text,
        effectiveWidth: Int,
        effectiveHeight: Int,
        singleStampMode: Boolean
    ): Pair<String, ScanResult> = withContext(Dispatchers.Default) {
        val (relevantBlocks, relevantFull) = extractRelevantBlocks(
            visionText = visionText,
            bitmapWidth = effectiveWidth,
            bitmapHeight = effectiveHeight,
            singleStampMode = singleStampMode
        )
        relevantFull to OcrParser.scanBlocks(relevantBlocks, relevantFull)
    }

    private fun enhanceForOcr(source: Bitmap): Bitmap {
        val enhanced = createBitmap(source.width, source.height)
        val canvas = Canvas(enhanced)
        val paint = Paint()
        val saturationMatrix = ColorMatrix().apply { setSaturation(0f) }
        val contrast = 1.32f
        val translate = (-0.5f * contrast + 0.5f) * 255f
        val contrastMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        saturationMatrix.postConcat(contrastMatrix)
        paint.colorFilter = ColorMatrixColorFilter(saturationMatrix)
        canvas.drawBitmap(source, 0f, 0f, paint)
        return enhanced
    }

    private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { continuation ->
        addOnSuccessListener { result ->
            if (continuation.isActive) continuation.resume(result)
        }.addOnFailureListener { exception ->
            if (continuation.isActive) continuation.resumeWithException(exception)
        }.addOnCanceledListener {
            continuation.cancel()
        }
    }
}

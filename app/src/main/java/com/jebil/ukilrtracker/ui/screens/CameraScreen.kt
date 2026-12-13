package com.jebil.ukilrtracker.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.util.Log
import android.util.Size as AndroidSize
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraControl
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.jebil.ukilrtracker.R
import com.jebil.ukilrtracker.util.AiScanner
import com.jebil.ukilrtracker.util.ScanResult
import com.jebil.ukilrtracker.util.StampScanEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds

private enum class ScanMode {
    SINGLE_STAMP,
    FULL_PAGE
}

private fun ScanResult.hasUsefulData(): Boolean =
    trips.isNotEmpty() || dates.isNotEmpty() || destination != null || origin != null

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraScreen(
    existingQueuedCount: Int = 0,
    profileArrivalDate: LocalDate? = null,
    onResultDetected: (ScanResult) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val isDebuggable = remember(context) {
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val textRecognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    var aiStatus by remember { mutableIntStateOf(FeatureStatus.UNAVAILABLE) }
    var isAiEnabled by remember { mutableStateOf(false) }
    var noCameraFound by remember { mutableStateOf(false) }
    var isFlashEnabled by remember { mutableStateOf(false) }
    var scanMode by remember { mutableStateOf(ScanMode.SINGLE_STAMP) }
    var cameraControl by remember { mutableStateOf<CameraControl?>(null) }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var minZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(1f) }
    var cameraRebindTrigger by remember { mutableIntStateOf(0) }
    var downloadProgress by remember { mutableStateOf<Float?>(null) }

    var isProcessing by remember { mutableStateOf(false) }
    var processingStage by remember { mutableStateOf("Reading stamp text…") }
    var capturedPreview by remember { mutableStateOf<ImageBitmap?>(null) }
    var showNoStampOverlay by remember { mutableStateOf(false) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }

    LaunchedEffect(focusPoint) {
        if (focusPoint != null) {
            delay(1200.milliseconds)
            focusPoint = null
        }
    }

    LaunchedEffect(Unit) {
        val status = withContext(Dispatchers.IO) {
            AiScanner.checkStatus()
        }
        aiStatus = status
        if (status == FeatureStatus.AVAILABLE) {
            isAiEnabled = true
        }
    }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasCameraPermission = isGranted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val previewView = remember { PreviewView(context) }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            AndroidSize(1920, 1080),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()
            )
            .build()
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null || isProcessing) return@rememberLauncherForActivityResult
        showNoStampOverlay = false
        isProcessing = true
        processingStage = "Loading photo…"
        scope.launch {
            var decodedBmp: Bitmap? = null
            try {
                decodedBmp = withContext(Dispatchers.IO) { decodeGalleryBitmap(context, uri) }
                if (decodedBmp == null) {
                    isProcessing = false
                    capturedPreview = null
                    showNoStampOverlay = true
                    return@launch
                }
                capturedPreview = createPreviewThumbnail(decodedBmp)?.asImageBitmap()
                val result = processBitmapForStamps(
                    context = context,
                    sourceBitmap = decodedBmp,
                    textRecognizer = textRecognizer,
                    isAiEnabled = isAiEnabled,
                    singleStampMode = (scanMode == ScanMode.SINGLE_STAMP),
                    profileArrivalDate = profileArrivalDate,
                    debugLogging = isDebuggable,
                    onStageUpdate = { stage -> processingStage = stage }
                )
                capturedPreview = null
                isProcessing = false
                if (result.hasUsefulData()) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onResultDetected(result)
                } else {
                    showNoStampOverlay = true
                }
            } catch (e: Exception) {
                Log.e("CameraScreen", "Gallery scan failed", e)
                capturedPreview = null
                isProcessing = false
                showNoStampOverlay = true
            } finally {
                decodedBmp?.recycle()
            }
        }
    }

    LaunchedEffect(hasCameraPermission, cameraRebindTrigger) {
        if (hasCameraPermission) {
            val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
            cameraProviderFuture.addListener({
                try {
                    val cameraProvider = cameraProviderFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }

                    val cameraSelector = when {
                        cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                        cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                        else -> {
                            noCameraFound = true
                            null
                        }
                    }

                    if (cameraSelector != null) {
                        cameraProvider.unbindAll()
                        val camera = cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            cameraSelector,
                            preview,
                            imageCapture
                        )
                        cameraControl = camera.cameraControl
                        camera.cameraInfo.zoomState.value?.let { zState ->
                            minZoom = zState.minZoomRatio
                            maxZoom = zState.maxZoomRatio
                            zoomRatio = zState.zoomRatio
                        }
                        if (isFlashEnabled) {
                            camera.cameraControl.enableTorch(true)
                        }
                    }
                } catch (e: Exception) {
                    Log.e("CameraScreen", "Use case binding failed", e)
                    noCameraFound = true
                }
            }, ContextCompat.getMainExecutor(context))
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "scanner_line")
    val scanLineProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "scan_line_y"
    )

    val currentZoom by rememberUpdatedState(zoomRatio)
    val currentMinZoom by rememberUpdatedState(minZoom)
    val currentMaxZoom by rememberUpdatedState(maxZoom)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.scan_passport_stamp)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (cameraControl != null && hasCameraPermission && !noCameraFound) {
                        IconButton(onClick = {
                            isFlashEnabled = !isFlashEnabled
                            cameraControl?.enableTorch(isFlashEnabled)
                        }) {
                            Icon(
                                if (isFlashEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                                contentDescription = "Toggle Flash",
                                tint = if (isFlashEnabled) MaterialTheme.colorScheme.tertiary else Color.White
                            )
                        }
                    }

                    if (aiStatus != FeatureStatus.UNAVAILABLE) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.ai_scan),
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                            Switch(
                                checked = isAiEnabled,
                                onCheckedChange = { requested ->
                                    if (requested && aiStatus == FeatureStatus.DOWNLOADABLE) {
                                        scope.launch {
                                            var totalBytes = 0L
                                            aiStatus = FeatureStatus.DOWNLOADING
                                            downloadProgress = null
                                            AiScanner.downloadModel().collect { status ->
                                                when (status) {
                                                    is DownloadStatus.DownloadStarted -> {
                                                        totalBytes = status.bytesToDownload
                                                        aiStatus = FeatureStatus.DOWNLOADING
                                                        downloadProgress = 0f
                                                    }
                                                    is DownloadStatus.DownloadProgress -> {
                                                        aiStatus = FeatureStatus.DOWNLOADING
                                                        if (totalBytes > 0L) {
                                                            downloadProgress = (status.totalBytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                                        }
                                                    }
                                                    is DownloadStatus.DownloadCompleted -> {
                                                        downloadProgress = null
                                                        aiStatus = FeatureStatus.AVAILABLE
                                                        isAiEnabled = true
                                                    }
                                                    is DownloadStatus.DownloadFailed -> {
                                                        downloadProgress = null
                                                        aiStatus = FeatureStatus.DOWNLOADABLE
                                                        isAiEnabled = false
                                                        Toast.makeText(
                                                            context,
                                                            "AI model download failed: ${status.e.message ?: "Unknown error"}",
                                                            Toast.LENGTH_LONG
                                                        ).show()
                                                    }
                                                }
                                            }
                                            val updatedStatus = withContext(Dispatchers.IO) { AiScanner.checkStatus() }
                                            aiStatus = updatedStatus
                                            if (updatedStatus == FeatureStatus.AVAILABLE) {
                                                isAiEnabled = true
                                            }
                                        }
                                    } else if (aiStatus == FeatureStatus.AVAILABLE) {
                                        isAiEnabled = requested
                                    }
                                },
                                modifier = Modifier.scale(0.7f),
                                enabled = aiStatus != FeatureStatus.DOWNLOADING
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Black.copy(alpha = 0.55f),
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                )
            )
        }
    ) { innerPadding ->
        if (hasCameraPermission) {
            if (noCameraFound) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text(stringResource(R.string.no_camera_found), textAlign = TextAlign.Center)
                        Button(onClick = { galleryLauncher.launch("image/*") }) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.import_from_gallery))
                        }
                        OutlinedButton(onClick = onBack) {
                            Text(stringResource(R.string.go_back))
                        }
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxSize().background(Color.Black).padding(innerPadding)) {
                    AndroidView(
                        factory = { previewView },
                        modifier = Modifier.fillMaxSize()
                    )

                    // Transparent touch surface for tap-to-focus & pinch-to-zoom above PreviewView
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(cameraControl) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    var wasMultiTouch = false
                                    var movedTooFar = false
                                    val slop = viewConfiguration.touchSlop

                                    do {
                                        val event = awaitPointerEvent()
                                        val pressedCount = event.changes.count { it.pressed }
                                        if (pressedCount >= 2) {
                                            wasMultiTouch = true
                                            val zoomChange = event.calculateZoom()
                                            if (abs(zoomChange - 1f) > 0.01f) {
                                                val targetZoom = (currentZoom * zoomChange)
                                                    .coerceIn(currentMinZoom, currentMaxZoom)
                                                zoomRatio = targetZoom
                                                cameraControl?.setZoomRatio(targetZoom)
                                                event.changes.forEach { it.consume() }
                                            }
                                        } else if (!wasMultiTouch && !isProcessing && !showNoStampOverlay) {
                                            val change = event.changes.firstOrNull()
                                            if (change != null && (change.position - down.position).getDistance() > slop) {
                                                movedTooFar = true
                                            }
                                        }
                                    } while (event.changes.any { it.pressed })

                                    if (!wasMultiTouch && !movedTooFar && !isProcessing && !showNoStampOverlay) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        focusPoint = down.position
                                        val meteringPoint = previewView.meteringPointFactory.createPoint(
                                            down.position.x,
                                            down.position.y
                                        )
                                        val focusAction = FocusMeteringAction.Builder(
                                            meteringPoint,
                                            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                                        )
                                            .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                            .build()
                                        cameraControl?.startFocusAndMetering(focusAction)
                                    }
                                }
                            }
                    )

                    // Frozen captured frame thumbnail behind processing HUD
                    val previewBitmap = capturedPreview
                    if (previewBitmap != null && isProcessing) {
                        Image(
                            bitmap = previewBitmap,
                            contentDescription = "Captured stamp frame",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit
                        )
                    }

                    // Viewfinder scrim + dynamic corner brackets + scan line + tap focus ring
                    val accentBracketColor = if (isAiEnabled) MaterialTheme.colorScheme.tertiary else Color.White
                    val focusRingColor = MaterialTheme.colorScheme.tertiary
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val isSingleStamp = scanMode == ScanMode.SINGLE_STAMP
                        val boxWidth = if (isSingleStamp) {
                            290.dp.toPx().coerceAtMost(size.width * 0.86f)
                        } else {
                            size.width * 0.88f
                        }
                        val boxHeight = if (isSingleStamp) {
                            (boxWidth * (190f / 290f)).coerceAtMost(size.height * 0.48f)
                        } else {
                            (boxWidth * 1.25f).coerceAtMost(size.height * 0.56f)
                        }
                        val left = (size.width - boxWidth) / 2f
                        val top = (size.height - boxHeight) / 2f
                        val right = left + boxWidth
                        val bottom = top + boxHeight

                        val scrim = Color.Black.copy(alpha = if (isProcessing) 0.72f else 0.52f)
                        drawRect(color = scrim, topLeft = Offset.Zero, size = Size(size.width, top))
                        drawRect(color = scrim, topLeft = Offset(0f, bottom), size = Size(size.width, size.height - bottom))
                        drawRect(color = scrim, topLeft = Offset(0f, top), size = Size(left, boxHeight))
                        drawRect(color = scrim, topLeft = Offset(right, top), size = Size(size.width - right, boxHeight))

                        if (!isProcessing && !showNoStampOverlay) {
                            val lineY = top + boxHeight * scanLineProgress
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        accentBracketColor.copy(alpha = 0.75f),
                                        Color.Transparent
                                    ),
                                    startX = left,
                                    endX = right
                                ),
                                topLeft = Offset(left + 8.dp.toPx(), lineY),
                                size = Size((boxWidth - 16.dp.toPx()).coerceAtLeast(1f), 2.dp.toPx())
                            )
                        }

                        val stroke = 3.dp.toPx()
                        val len = 26.dp.toPx()

                        drawLine(accentBracketColor, Offset(left, top), Offset(left + len, top), stroke)
                        drawLine(accentBracketColor, Offset(left, top), Offset(left, top + len), stroke)

                        drawLine(accentBracketColor, Offset(right - len, top), Offset(right, top), stroke)
                        drawLine(accentBracketColor, Offset(right, top), Offset(right, top + len), stroke)

                        drawLine(accentBracketColor, Offset(left, bottom - len), Offset(left, bottom), stroke)
                        drawLine(accentBracketColor, Offset(left, bottom), Offset(left + len, bottom), stroke)

                        drawLine(accentBracketColor, Offset(right - len, bottom), Offset(right, bottom), stroke)
                        drawLine(accentBracketColor, Offset(right, bottom - len), Offset(right, bottom), stroke)

                        focusPoint?.let { tap ->
                            val radius = 26.dp.toPx()
                            drawCircle(
                                color = focusRingColor,
                                radius = radius,
                                center = tap,
                                style = Stroke(width = 2.dp.toPx())
                            )
                            val tick = 6.dp.toPx()
                            drawLine(focusRingColor, Offset(tap.x - radius - tick, tap.y), Offset(tap.x - radius + tick, tap.y), 2.dp.toPx())
                            drawLine(focusRingColor, Offset(tap.x + radius - tick, tap.y), Offset(tap.x + radius + tick, tap.y), 2.dp.toPx())
                            drawLine(focusRingColor, Offset(tap.x, tap.y - radius - tick), Offset(tap.x, tap.y - radius + tick), 2.dp.toPx())
                            drawLine(focusRingColor, Offset(tap.x, tap.y + radius - tick), Offset(tap.x, tap.y + radius + tick), 2.dp.toPx())
                        }
                    }

                    // Top guidance pill + status chips
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 14.dp, start = 16.dp, end = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.65f),
                            shape = MaterialTheme.shapes.extraLarge
                        ) {
                            Text(
                                text = if (scanMode == ScanMode.SINGLE_STAMP) {
                                    "Center stamp • Tap frame to focus"
                                } else {
                                    "Frame entire passport page • Pinch to zoom"
                                },
                                color = Color.White,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                color = if (isAiEnabled) {
                                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.9f)
                                } else {
                                    Color.White.copy(alpha = 0.22f)
                                },
                                shape = MaterialTheme.shapes.small
                            ) {
                                Text(
                                    text = if (isAiEnabled) "AI Enhanced" else "Standard OCR",
                                    color = if (isAiEnabled) MaterialTheme.colorScheme.onTertiary else Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                )
                            }

                            if (existingQueuedCount > 0) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                                    shape = MaterialTheme.shapes.small
                                ) {
                                    Text(
                                        text = pluralStringResource(R.plurals.queued_stamps_badge, existingQueuedCount, existingQueuedCount),
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Actionable No-Stamp Detected Overlay
                    AnimatedVisibility(
                        visible = showNoStampOverlay && !isProcessing,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier.align(Alignment.Center)
                    ) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
                            ),
                            shape = MaterialTheme.shapes.extraLarge,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .padding(horizontal = 24.dp)
                                .fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(32.dp)
                                )
                                Text(
                                    text = stringResource(R.string.no_stamp_detected_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = stringResource(R.string.no_stamp_detected_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (scanMode == ScanMode.SINGLE_STAMP) {
                                        FilledTonalButton(
                                            onClick = {
                                                scanMode = ScanMode.FULL_PAGE
                                                showNoStampOverlay = false
                                                cameraRebindTrigger++
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(stringResource(R.string.try_full_page), maxLines = 1)
                                        }
                                    } else {
                                        OutlinedButton(
                                            onClick = {
                                                showNoStampOverlay = false
                                                galleryLauncher.launch("image/*")
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(stringResource(R.string.import_from_gallery), maxLines = 1)
                                        }
                                    }
                                    Button(
                                        onClick = {
                                            showNoStampOverlay = false
                                            cameraRebindTrigger++
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.try_again), maxLines = 1)
                                    }
                                }
                                if (scanMode == ScanMode.SINGLE_STAMP) {
                                    OutlinedButton(
                                        onClick = {
                                            showNoStampOverlay = false
                                            galleryLauncher.launch("image/*")
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(stringResource(R.string.import_from_gallery))
                                    }
                                }
                            }
                        }
                    }

                    // Bottom controls + Processing HUD
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(bottom = 24.dp, start = 20.dp, end = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (aiStatus == FeatureStatus.DOWNLOADING) {
                            val progress = downloadProgress
                            if (progress != null) {
                                LinearProgressIndicator(progress = { progress }, modifier = Modifier.width(200.dp))
                            } else {
                                LinearProgressIndicator(modifier = Modifier.width(200.dp))
                            }
                            Text(
                                stringResource(R.string.downloading_ai_model),
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }

                        if (isProcessing) {
                            Surface(
                                color = Color.Black.copy(alpha = 0.82f),
                                shape = MaterialTheme.shapes.large,
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    CircularProgressIndicator(
                                        color = MaterialTheme.colorScheme.tertiary,
                                        modifier = Modifier.size(26.dp),
                                        strokeWidth = 3.dp
                                    )
                                    Text(
                                        text = processingStage,
                                        color = Color.White,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        } else {
                            // Zoom + Scan Mode row
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (maxZoom >= 1.8f) {
                                    Surface(
                                        onClick = {
                                            val nextZoom = if (zoomRatio < 1.5f) 2f.coerceAtMost(maxZoom) else 1f.coerceAtLeast(minZoom)
                                            zoomRatio = nextZoom
                                            cameraControl?.setZoomRatio(nextZoom)
                                        },
                                        color = Color.Black.copy(alpha = 0.65f),
                                        shape = CircleShape,
                                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.28f))
                                    ) {
                                        Text(
                                            text = String.format(Locale.US, "%.1fx", zoomRatio),
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                        )
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = scanMode == ScanMode.SINGLE_STAMP,
                                        onClick = { scanMode = ScanMode.SINGLE_STAMP },
                                        label = { Text(stringResource(R.string.scan_mode_single)) },
                                        leadingIcon = {
                                            Icon(Icons.Default.CropFree, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            containerColor = Color.Black.copy(alpha = 0.6f),
                                            labelColor = Color.White,
                                            iconColor = Color.White
                                        )
                                    )
                                    FilterChip(
                                        selected = scanMode == ScanMode.FULL_PAGE,
                                        onClick = { scanMode = ScanMode.FULL_PAGE },
                                        label = { Text(stringResource(R.string.scan_mode_full_page)) },
                                        leadingIcon = {
                                            Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            containerColor = Color.Black.copy(alpha = 0.6f),
                                            labelColor = Color.White,
                                            iconColor = Color.White
                                        )
                                    )
                                }
                            }

                            // Shutter bar: Gallery Picker | Centered Capture FAB | Balance Spacer / Flash Quick Pill
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilledTonalIconButton(
                                    onClick = { galleryLauncher.launch("image/*") },
                                    modifier = Modifier.size(52.dp),
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = Color.White.copy(alpha = 0.22f),
                                        contentColor = Color.White
                                    )
                                ) {
                                    Icon(
                                        Icons.Default.PhotoLibrary,
                                        contentDescription = stringResource(R.string.import_from_gallery),
                                        modifier = Modifier.size(24.dp)
                                    )
                                }

                                FloatingActionButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        showNoStampOverlay = false
                                        isProcessing = true
                                        processingStage = "Capturing image…"
                                        val activeMode = scanMode
                                        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                                        cameraProviderFuture.addListener({
                                            val cameraProvider = cameraProviderFuture.get()
                                            captureAndProcess(
                                                context = context,
                                                cameraProvider = cameraProvider,
                                                imageCapture = imageCapture,
                                                textRecognizer = textRecognizer,
                                                executor = cameraExecutor,
                                                coroutineScope = scope,
                                                scanMode = activeMode,
                                                isAiEnabled = isAiEnabled,
                                                profileArrivalDate = profileArrivalDate,
                                                debugLogging = isDebuggable,
                                                onPreviewCaptured = { previewImg ->
                                                    capturedPreview = previewImg
                                                },
                                                onStageUpdate = { stage ->
                                                    processingStage = stage
                                                }
                                            ) { result ->
                                                capturedPreview = null
                                                isProcessing = false
                                                if (result.hasUsefulData()) {
                                                    onResultDetected(result)
                                                } else {
                                                    showNoStampOverlay = true
                                                    cameraRebindTrigger++
                                                }
                                            }
                                        }, ContextCompat.getMainExecutor(context))
                                    },
                                    containerColor = if (isAiEnabled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                                    contentColor = if (isAiEnabled) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.onPrimary,
                                    shape = CircleShape,
                                    modifier = Modifier.size(72.dp)
                                ) {
                                    Icon(Icons.Default.Camera, contentDescription = "Capture", modifier = Modifier.size(32.dp))
                                }

                                FilledTonalIconButton(
                                    onClick = {
                                        isFlashEnabled = !isFlashEnabled
                                        cameraControl?.enableTorch(isFlashEnabled)
                                    },
                                    modifier = Modifier.size(52.dp),
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = if (isFlashEnabled) {
                                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.9f)
                                        } else {
                                            Color.White.copy(alpha = 0.22f)
                                        },
                                        contentColor = if (isFlashEnabled) {
                                            MaterialTheme.colorScheme.onTertiary
                                        } else {
                                            Color.White
                                        }
                                    )
                                ) {
                                    Icon(
                                        if (isFlashEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                                        contentDescription = "Toggle Flash",
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Text(
                        stringResource(R.string.camera_permission_required),
                        textAlign = TextAlign.Center
                    )
                    Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                        Text(stringResource(R.string.grant_permission))
                    }
                    OutlinedButton(onClick = { galleryLauncher.launch("image/*") }) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.import_from_gallery))
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            textRecognizer.close()
            cameraExecutor.shutdown()
        }
    }
}

private fun captureAndProcess(
    context: Context,
    cameraProvider: ProcessCameraProvider,
    imageCapture: ImageCapture,
    textRecognizer: TextRecognizer,
    executor: java.util.concurrent.Executor,
    coroutineScope: kotlinx.coroutines.CoroutineScope,
    scanMode: ScanMode,
    isAiEnabled: Boolean,
    profileArrivalDate: LocalDate?,
    debugLogging: Boolean,
    onPreviewCaptured: (ImageBitmap?) -> Unit,
    onStageUpdate: (String) -> Unit,
    onResult: (ScanResult) -> Unit
) {
    imageCapture.takePicture(
        executor,
        object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                ContextCompat.getMainExecutor(context).execute {
                    cameraProvider.unbindAll()
                }
                coroutineScope.launch(Dispatchers.Default) {
                    var croppedBmp: Bitmap? = null
                    try {
                        val rotationDegrees = image.imageInfo.rotationDegrees
                        val rawBmp = try {
                            image.toBitmap()
                        } finally {
                            image.close()
                        }

                        val rotatedBmp = if (rotationDegrees != 0) {
                            val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                            val rotated = Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, matrix, true)
                            if (rotated != rawBmp) rawBmp.recycle()
                            rotated
                        } else {
                            rawBmp
                        }

                        croppedBmp = try {
                            val cropWidth: Int
                            val cropHeight: Int
                            if (scanMode == ScanMode.SINGLE_STAMP) {
                                cropWidth = (rotatedBmp.width * 0.86f).toInt().coerceIn(1, rotatedBmp.width)
                                cropHeight = (cropWidth * (190f / 290f)).toInt().coerceIn(1, rotatedBmp.height)
                            } else {
                                cropWidth = (rotatedBmp.width * 0.92f).toInt().coerceIn(1, rotatedBmp.width)
                                cropHeight = (rotatedBmp.height * 0.82f).toInt().coerceIn(1, rotatedBmp.height)
                            }
                            val left = ((rotatedBmp.width - cropWidth) / 2).coerceAtLeast(0)
                            val top = ((rotatedBmp.height - cropHeight) / 2).coerceAtLeast(0)
                            val cropped = Bitmap.createBitmap(rotatedBmp, left, top, cropWidth, cropHeight)
                            if (cropped != rotatedBmp) rotatedBmp.recycle()
                            cropped
                        } catch (e: Exception) {
                            Log.e("CameraScreen", "Cropping failed", e)
                            rotatedBmp
                        }

                        val previewCopy = createPreviewThumbnail(croppedBmp)?.asImageBitmap()
                        withContext(Dispatchers.Main) {
                            onPreviewCaptured(previewCopy)
                        }

                        val result = processBitmapForStamps(
                            context = context,
                            sourceBitmap = croppedBmp,
                            textRecognizer = textRecognizer,
                            isAiEnabled = isAiEnabled,
                            singleStampMode = (scanMode == ScanMode.SINGLE_STAMP),
                            profileArrivalDate = profileArrivalDate,
                            debugLogging = debugLogging,
                            onStageUpdate = { stage ->
                                coroutineScope.launch(Dispatchers.Main) {
                                    onStageUpdate(stage)
                                }
                            }
                        )

                        withContext(Dispatchers.Main) {
                            onResult(result)
                        }
                    } catch (e: Exception) {
                        Log.e("CameraScreen", "Error during processing", e)
                        withContext(Dispatchers.Main) {
                            onResult(ScanResult(emptyList()))
                        }
                    } finally {
                        croppedBmp?.recycle()
                    }
                }
            }

            override fun onError(exception: ImageCaptureException) {
                Log.e("CameraScreen", "Capture Failed: ${exception.message}", exception)
                ContextCompat.getMainExecutor(context).execute {
                    cameraProvider.unbindAll()
                    onResult(ScanResult(emptyList()))
                }
            }
        }
    )
}

private suspend fun processBitmapForStamps(
    context: Context,
    sourceBitmap: Bitmap,
    textRecognizer: TextRecognizer,
    isAiEnabled: Boolean,
    singleStampMode: Boolean,
    profileArrivalDate: LocalDate?,
    debugLogging: Boolean,
    onStageUpdate: (String) -> Unit
): ScanResult {
    val reconciledResult = StampScanEngine.analyzeBitmap(
        sourceBitmap = sourceBitmap,
        textRecognizer = textRecognizer,
        isAiEnabled = isAiEnabled,
        singleStampMode = singleStampMode,
        profileArrivalDate = profileArrivalDate,
        debugLogging = debugLogging,
        onStageUpdate = { stage ->
            withContext(Dispatchers.Main) {
                onStageUpdate(stage)
            }
        }
    )

    val savedImagePath = if (reconciledResult.trips.isNotEmpty()) {
        withContext(Dispatchers.IO) {
            saveStampImageToDisk(context, sourceBitmap)
        }
    } else {
        null
    }

    return reconciledResult.copy(
        trips = reconciledResult.trips.map { it.copy(imagePath = savedImagePath) }
    )
}

private fun createPreviewThumbnail(source: Bitmap): Bitmap? {
    return try {
        StampScanEngine.scaleBitmap(source, maxDim = 960).let { scaled ->
            if (scaled == source) {
                val config = source.config ?: Bitmap.Config.ARGB_8888
                source.copy(config, false)
            } else {
                scaled
            }
        }
    } catch (e: Exception) {
        Log.e("CameraScreen", "Failed to create preview thumbnail", e)
        null
    }
}

private fun decodeGalleryBitmap(context: Context, uri: Uri): Bitmap? {
    return try {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = true
            val maxEdge = maxOf(info.size.width, info.size.height)
            if (maxEdge > 2048) {
                val scale = 2048f / maxEdge.toFloat()
                decoder.setTargetSize(
                    (info.size.width * scale).toInt().coerceAtLeast(1),
                    (info.size.height * scale).toInt().coerceAtLeast(1)
                )
            }
        }
    } catch (e: Exception) {
        Log.e("CameraScreen", "Failed to decode gallery URI", e)
        null
    }
}

private fun saveStampImageToDisk(context: Context, bitmap: Bitmap): String? {
    return try {
        val stampsDir = File(context.filesDir, "stamps").apply { if (!exists()) mkdirs() }
        val imageFile = File(stampsDir, "stamp_${System.currentTimeMillis()}.jpg")
        FileOutputStream(imageFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        imageFile.absolutePath
    } catch (e: Exception) {
        Log.e("CameraScreen", "Failed to save stamp image to disk", e)
        null
    }
}

package com.jebil.ukilrtracker.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FlightLand
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.jebil.ukilrtracker.R
import com.jebil.ukilrtracker.ui.components.DatePickerField
import com.jebil.ukilrtracker.ui.components.ZoomableImageDialog
import com.jebil.ukilrtracker.ui.theme.statusColors
import com.jebil.ukilrtracker.util.DetectedTrip
import com.jebil.ukilrtracker.util.OcrParser
import com.jebil.ukilrtracker.util.ScanType
import com.jebil.ukilrtracker.viewmodel.TripViewModel
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val STAMP_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy")

private fun DetectedTrip.isDateSuspicious(profileArrivalDate: LocalDate?): Boolean =
    confidence < 0.7f || (date != null && OcrParser.isSuspiciousStampDate(date, profileArrivalDate))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScansScreen(
    viewModel: TripViewModel,
    profileId: Long,
    initialTrips: List<DetectedTrip>,
    onBack: () -> Unit,
    onScanAnother: () -> Unit = {},
    onSaveAll: () -> Unit
) {
    val profileArrivalDate = viewModel.currentProfile.collectAsState().value?.dateOfArrival
    var tripsList by remember(initialTrips) {
        mutableStateOf(
            initialTrips.distinctBy {
                "${it.date}_${it.location}_${it.type}_${it.imagePath}"
            }
        )
    }
    var editingIndex by remember { mutableIntStateOf(-1) }
    var showAddDialog by remember { mutableStateOf(false) }
    var zoomImageFile by remember { mutableStateOf<File?>(null) }

    val hasIncompleteStamps = tripsList.any { it.date == null || it.location.isNullOrBlank() }
    val hasSuspiciousDates = tripsList.any { it.isDateSuspicious(profileArrivalDate) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.review_scanned_stamps), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showAddDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Add Stamp Manually")
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                tonalElevation = 4.dp,
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            viewModel.updatePendingTrips(tripsList)
                            onScanAnother()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Scan Another", maxLines = 1)
                    }

                    Button(
                        onClick = {
                            viewModel.correlateAndSaveScansBatch(profileId, tripsList)
                            onSaveAll()
                        },
                        enabled = tripsList.isNotEmpty() && !hasIncompleteStamps,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Done, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            if (tripsList.isNotEmpty()) "${stringResource(R.string.save_all)} (${tripsList.size})"
                            else stringResource(R.string.save_all),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
        ) {
            if (tripsList.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text(
                            stringResource(R.string.no_stamps_detected),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = onScanAnother) {
                                Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.scan_page))
                            }
                            Button(onClick = { showAddDialog = true }) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Add Stamp")
                            }
                        }
                    }
                }
            } else {
                val arrivalCount = tripsList.count { it.type == ScanType.ARRIVAL }
                val departureCount = tripsList.count { it.type == ScanType.DEPARTURE }
                val unknownCount = tripsList.count { it.type == ScanType.UNKNOWN }
                val summaryParts = buildList {
                    add("${tripsList.size} ${if (tripsList.size == 1) "stamp" else "stamps"}")
                    if (departureCount > 0) add("$departureCount dep")
                    if (arrivalCount > 0) add("$arrivalCount arr")
                    if (unknownCount > 0) add("$unknownCount unknown")
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = summaryParts.joinToString(" • "),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }

                if (hasIncompleteStamps) {
                    Surface(
                        color = MaterialTheme.statusColors.warningContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.statusColors.warning,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Complete missing date or location on highlighted stamps to enable Save All.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.statusColors.onWarningContainer,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                } else if (hasSuspiciousDates) {
                    Surface(
                        color = MaterialTheme.statusColors.warningContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.statusColors.warning,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Unusual stamp date detected (e.g. before UK arrival or >10 years old). Tap thumbnail to double-check before saving.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.statusColors.onWarningContainer,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }

                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(tripsList) { index, trip ->
                        ReviewTripItem(
                            trip = trip,
                            isSuspiciousDate = trip.isDateSuspicious(profileArrivalDate),
                            onDelete = {
                                val updated = tripsList.toMutableList().apply { removeAt(index) }
                                tripsList = updated
                                viewModel.updatePendingTrips(updated)
                            },
                            onEdit = { editingIndex = index },
                            onInspectImage = { file -> zoomImageFile = file }
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var selectedDate by remember { mutableStateOf<LocalDate?>(LocalDate.now()) }
        var location by remember { mutableStateOf("") }
        var type by remember { mutableStateOf(ScanType.DEPARTURE) }

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add Stamp Manually", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    DatePickerField(
                        label = "Stamp Date",
                        selectedDate = selectedDate,
                        onDateSelected = { selectedDate = it },
                        modifier = Modifier.fillMaxWidth()
                    )

                    AirportAutocompleteField(
                        value = location,
                        onValueChange = { location = it },
                        label = stringResource(R.string.location),
                        placeholder = "e.g. London (LHR) or Kochi (COK)",
                        leadingIcon = { Icon(Icons.Default.Place, contentDescription = null) }
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = type == ScanType.ARRIVAL,
                            onClick = { type = ScanType.ARRIVAL },
                            label = { Text(stringResource(R.string.arrival)) },
                            leadingIcon = {
                                Icon(Icons.Default.FlightLand, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        )
                        FilterChip(
                            selected = type == ScanType.DEPARTURE,
                            onClick = { type = ScanType.DEPARTURE },
                            label = { Text(stringResource(R.string.departure)) },
                            leadingIcon = {
                                Icon(Icons.Default.FlightTakeoff, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (location.isNotBlank() && selectedDate != null) {
                            val updated = tripsList + DetectedTrip(selectedDate, location.trim(), type)
                            tripsList = updated
                            viewModel.updatePendingTrips(updated)
                            showAddDialog = false
                        }
                    },
                    enabled = location.isNotBlank() && selectedDate != null
                ) {
                    Text("Add Stamp")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (editingIndex in tripsList.indices) {
        val trip = tripsList[editingIndex]
        var selectedDate by remember(editingIndex) { mutableStateOf(trip.date) }
        var location by remember(editingIndex) { mutableStateOf(trip.location ?: "") }
        var type by remember(editingIndex) { mutableStateOf(trip.type) }

        AlertDialog(
            onDismissRequest = { editingIndex = -1 },
            title = { Text(stringResource(R.string.edit_stamp_data), fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val previewPath = trip.imagePath
                    if (!previewPath.isNullOrBlank()) {
                        val previewFile = File(previewPath)
                        if (previewFile.exists()) {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(128.dp)
                                    .clip(MaterialTheme.shapes.medium)
                                    .clickable { zoomImageFile = previewFile }
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    AsyncImage(
                                        model = previewFile,
                                        contentDescription = "Stamp reference preview",
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Fit
                                    )
                                    Surface(
                                        color = Color.Black.copy(alpha = 0.65f),
                                        shape = MaterialTheme.shapes.small,
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(6.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.ZoomIn,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                "Tap to zoom",
                                                color = Color.White,
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    DatePickerField(
                        label = "Stamp Date",
                        selectedDate = selectedDate,
                        onDateSelected = { selectedDate = it },
                        modifier = Modifier.fillMaxWidth()
                    )

                    AirportAutocompleteField(
                        value = location,
                        onValueChange = { location = it },
                        label = stringResource(R.string.location),
                        placeholder = "e.g. London (LHR) or Kochi (COK)",
                        leadingIcon = { Icon(Icons.Default.Place, contentDescription = null) }
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = type == ScanType.ARRIVAL,
                            onClick = { type = ScanType.ARRIVAL },
                            label = { Text(stringResource(R.string.arrival)) },
                            leadingIcon = {
                                Icon(Icons.Default.FlightLand, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        )
                        FilterChip(
                            selected = type == ScanType.DEPARTURE,
                            onClick = { type = ScanType.DEPARTURE },
                            label = { Text(stringResource(R.string.departure)) },
                            leadingIcon = {
                                Icon(Icons.Default.FlightTakeoff, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val updated = tripsList.toMutableList().apply {
                            this[editingIndex] = trip.copy(
                                date = selectedDate,
                                location = location.trim(),
                                type = type,
                                confidence = 1.0f
                            )
                        }
                        tripsList = updated
                        viewModel.updatePendingTrips(updated)
                        editingIndex = -1
                    },
                    enabled = selectedDate != null && location.isNotBlank()
                ) {
                    Text(stringResource(R.string.update))
                }
            },
            dismissButton = {
                TextButton(onClick = { editingIndex = -1 }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    val targetZoomFile = zoomImageFile
    if (targetZoomFile != null) {
        ZoomableImageDialog(
            imageFile = targetZoomFile,
            title = "Scanned Stamp",
            onDismiss = { zoomImageFile = null }
        )
    }
}

@Composable
fun ReviewTripItem(
    trip: DetectedTrip,
    isSuspiciousDate: Boolean = false,
    onDelete: () -> Unit,
    onEdit: () -> Unit,
    onInspectImage: (File) -> Unit = {}
) {
    val isIncomplete = trip.date == null || trip.location.isNullOrBlank()
    val typeBg = when (trip.type) {
        ScanType.ARRIVAL -> MaterialTheme.statusColors.safeContainer
        ScanType.DEPARTURE -> MaterialTheme.colorScheme.primaryContainer
        ScanType.UNKNOWN -> MaterialTheme.statusColors.warningContainer
    }
    val typeFg = when (trip.type) {
        ScanType.ARRIVAL -> MaterialTheme.statusColors.onSafeContainer
        ScanType.DEPARTURE -> MaterialTheme.colorScheme.onPrimaryContainer
        ScanType.UNKNOWN -> MaterialTheme.statusColors.onWarningContainer
    }

    OutlinedCard(
        onClick = onEdit,
        modifier = Modifier.fillMaxWidth(),
        border = if (isIncomplete || isSuspiciousDate) {
            BorderStroke(1.5.dp, MaterialTheme.statusColors.warning)
        } else {
            CardDefaults.outlinedCardBorder()
        }
    ) {
        Row(
            modifier = Modifier
                .padding(14.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val imagePath = trip.imagePath
            if (!imagePath.isNullOrBlank()) {
                val stampFile = File(imagePath)
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .clickable { onInspectImage(stampFile) }
                ) {
                    AsyncImage(
                        model = stampFile,
                        contentDescription = "Scanned Stamp Thumbnail",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(2.dp)
                            .size(18.dp)
                            .background(Color.Black.copy(alpha = 0.65f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.ZoomIn,
                            contentDescription = "Zoom Stamp",
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = trip.location?.takeIf { it.isNotBlank() } ?: "Unknown Location (Tap to Edit)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (trip.location.isNullOrBlank()) MaterialTheme.statusColors.warning else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = typeBg,
                        shape = MaterialTheme.shapes.extraSmall
                    ) {
                        Text(
                            text = trip.type.name,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = typeFg,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = trip.date?.format(STAMP_DATE_FORMATTER) ?: "Missing Date",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (trip.date == null || isSuspiciousDate) {
                            MaterialTheme.statusColors.warning
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontWeight = if (isSuspiciousDate) FontWeight.SemiBold else FontWeight.Normal
                    )
                    if (isSuspiciousDate && trip.date != null) {
                        Surface(
                            color = MaterialTheme.statusColors.warningContainer,
                            shape = MaterialTheme.shapes.extraSmall
                        ) {
                            Text(
                                text = "Verify Year",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.statusColors.onWarningContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }

            IconButton(onClick = onEdit) {
                Icon(Icons.Default.Edit, contentDescription = "Edit")
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

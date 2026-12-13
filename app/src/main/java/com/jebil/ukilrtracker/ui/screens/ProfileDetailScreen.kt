package com.jebil.ukilrtracker.ui.screens

import android.content.pm.ApplicationInfo
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.FlightLand
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.jebil.ukilrtracker.R
import com.jebil.ukilrtracker.data.entity.Absence
import com.jebil.ukilrtracker.data.entity.toTrip
import com.jebil.ukilrtracker.domain.ComplianceStatus
import com.jebil.ukilrtracker.ui.components.UKVI_CONTINUOUS_RESIDENCE_URL
import com.jebil.ukilrtracker.ui.components.ZoomableImageDialog
import com.jebil.ukilrtracker.ui.models.AbsenceUiModel
import com.jebil.ukilrtracker.ui.models.formatCountdownHuman
import com.jebil.ukilrtracker.ui.models.toUiModel
import com.jebil.ukilrtracker.ui.theme.statusColors
import com.jebil.ukilrtracker.util.ExportUtils
import com.jebil.ukilrtracker.viewmodel.TripViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val DETAIL_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy")

private enum class AbsenceFilter(val label: String) {
    ALL("All"),
    WITH_STAMPS("With Stamps"),
    ONGOING("Ongoing"),
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProfileDetailScreen(
    viewModel: TripViewModel,
    profileId: Long,
    onBack: () -> Unit,
    onAddTripClick: (Long) -> Unit,
    onEditTripClick: (Long, Long) -> Unit,
    onEditProfileClick: (Long) -> Unit,
    onScanClick: () -> Unit = {}
) {
    val profile by viewModel.currentProfile.collectAsState()
    val absences by viewModel.absences.collectAsState()
    val compliance by viewModel.complianceStatus.collectAsState()
    val allEvidence by viewModel.evidence.collectAsState()
    val rescanProgress by viewModel.rescanProgress.collectAsState()

    val context = LocalContext.current
    val isDebuggable = remember(context) {
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }
    val haptic = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }
    var absenceToDelete by remember { mutableStateOf<Absence?>(null) }
    var selectedAbsenceForStamps by remember { mutableStateOf<AbsenceUiModel?>(null) }
    var fabExpanded by remember { mutableStateOf(false) }
    var sortNewestFirst by remember { mutableStateOf(true) }
    var activeFilter by remember { mutableStateOf(AbsenceFilter.ALL) }
    var showUkviRulesDialog by remember { mutableStateOf(false) }
    var showRescanConfirmDialog by remember { mutableStateOf(false) }

    val savedScannedImageCount = remember(allEvidence) {
        allEvidence
            .filter { !it.imagePath.isNullOrBlank() && it.source != "MANUAL" }
            .mapNotNull { it.imagePath }
            .distinct()
            .size
    }

    // Always build chronological UI models first so isFirstArrival and gapDaysText stay accurate
    val chronologicalUiModels = remember(absences) {
        absences.mapIndexed { index, absence ->
            val isFirstArrival = absence.departureDate == null &&
                absence.returnDate != null &&
                index == 0
            val nextAbsence = if (index < absences.size - 1) absences[index + 1] else null
            absence.toUiModel(isFirstArrival, nextAbsence)
        }
    }

    val displayedUiModels = remember(chronologicalUiModels, sortNewestFirst, activeFilter) {
        val ordered = if (sortNewestFirst) chronologicalUiModels.asReversed() else chronologicalUiModels
        when (activeFilter) {
            AbsenceFilter.ALL -> ordered
            AbsenceFilter.WITH_STAMPS -> ordered.filter { it.evidenceIds.isNotEmpty() }
            AbsenceFilter.ONGOING -> ordered.filter { it.isOngoing }
        }
    }

    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(profileId) {
        viewModel.setProfileId(profileId)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            ProfileDetailTopBar(
                profileName = profile?.name,
                onBack = onBack,
                onEditProfileClick = { onEditProfileClick(profileId) },
                onExportCsv = {
                    profile?.let { p ->
                        val mappedTrips = absences
                            .filter { !(it.departureDate == null && it.returnDate != null) }
                            .map { it.toTrip() }
                        coroutineScope.launch {
                            ExportUtils.exportTripsToCsv(context, p, mappedTrips)
                        }
                    }
                },
                onExportPdf = {
                    profile?.let { p ->
                        val mappedTrips = absences
                            .filter { !(it.departureDate == null && it.returnDate != null) }
                            .map { it.toTrip() }
                        coroutineScope.launch {
                            ExportUtils.exportTripsToPdf(context, p, mappedTrips)
                        }
                    }
                },
                onRescanSavedStamps = {
                    showRescanConfirmDialog = true
                },
                hasSavedStamps = savedScannedImageCount > 0,
                isRescanning = rescanProgress != null,
                onRestoreCleanTrips = {
                    viewModel.purgeRecoveredEvidence(profileId)
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar("Clean trip history restored")
                    }
                }
            )
        },
        floatingActionButton = {
            if (absences.isNotEmpty() || fabExpanded) {
                ProfileDetailFAB(
                    expanded = fabExpanded,
                    onExpandedChange = { fabExpanded = it },
                    onScanClick = onScanClick,
                    onManualEntryClick = { onAddTripClick(profileId) }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 96.dp, top = 16.dp, start = 16.dp, end = 16.dp)
            ) {
                item {
                    Box(modifier = Modifier.padding(bottom = 12.dp)) {
                        ComplianceCard(
                            status = compliance,
                            onShowRulesClick = { showUkviRulesDialog = true }
                        )
                    }
                }

                if (absences.isNotEmpty()) {
                    item {
                        val tripAbsences = remember(absences) {
                            absences.filter { it.departureDate != null }
                        }
                        val today = remember { LocalDate.now() }
                        val tripDurations = remember(tripAbsences, today) {
                            tripAbsences.map { absence ->
                                val sDate = absence.departureDate!!
                                val eDate = if (absence.isOngoing) today else (absence.returnDate ?: sDate)
                                maxOf(0L, ChronoUnit.DAYS.between(sDate, eDate) - 1L)
                            }
                        }
                        val longestDays = tripDurations.maxOrNull() ?: 0L
                        val totalOutDays = tripDurations.sum()

                        Box(modifier = Modifier.padding(bottom = 12.dp)) {
                            QuickStatsStrip(
                                tripsCount = tripAbsences.size,
                                longestTripDays = longestDays,
                                totalOutDays = totalOutDays
                            )
                        }
                    }
                }

                stickyHeader {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        Column(modifier = Modifier.padding(top = 4.dp, bottom = 10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    stringResource(R.string.absence_history),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                if (absences.isNotEmpty()) {
                                    AssistChip(
                                        onClick = { sortNewestFirst = !sortNewestFirst },
                                        label = { Text(if (sortNewestFirst) "Newest" else "Oldest") },
                                        leadingIcon = {
                                            Icon(
                                                Icons.Default.SwapVert,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    )
                                }
                            }

                            if (absences.isNotEmpty()) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(top = 4.dp)
                                ) {
                                    AbsenceFilter.entries.forEach { filter ->
                                        FilterChip(
                                            selected = activeFilter == filter,
                                            onClick = { activeFilter = filter },
                                            label = { Text(filter.label) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (absences.isEmpty()) {
                    item {
                        EmptyAbsenceState(
                            onScanClick = onScanClick,
                            onManualEntryClick = { onAddTripClick(profileId) }
                        )
                    }
                } else if (displayedUiModels.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 36.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    "No trips match the \"${activeFilter.label}\" filter.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                TextButton(onClick = { activeFilter = AbsenceFilter.ALL }) {
                                    Text("Show All Trips")
                                }
                            }
                        }
                    }
                } else {
                    itemsIndexed(
                        items = displayedUiModels,
                        key = { _, uiModel -> uiModel.id }
                    ) { index, uiModel ->
                        val gapAfter = when {
                            activeFilter != AbsenceFilter.ALL -> null
                            !sortNewestFirst -> uiModel.gapDaysText
                            else -> displayedUiModels.getOrNull(index + 1)?.gapDaysText
                        }

                        val isFirstItem = index == 0
                        val isLastOverall = index == displayedUiModels.lastIndex
                        val isLastNodeWithoutGap = isLastOverall && gapAfter == null
                        val railLineColor = MaterialTheme.colorScheme.outlineVariant
                        val nodeColor = when {
                            uiModel.isOngoing -> MaterialTheme.colorScheme.error
                            uiModel.isFirstArrival -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        }

                        Column(modifier = Modifier.animateItem()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Min)
                            ) {
                                Canvas(
                                    modifier = Modifier
                                        .width(22.dp)
                                        .fillMaxHeight()
                                ) {
                                    val centerX = size.width / 2f
                                    val dotCenterY = 40.dp.toPx()
                                    val dotRadius = 5.dp.toPx()
                                    val ringGap = dotRadius + 3.dp.toPx()
                                    if (!isFirstItem) {
                                        drawLine(
                                            color = railLineColor,
                                            start = Offset(centerX, 0f),
                                            end = Offset(centerX, (dotCenterY - ringGap).coerceAtLeast(0f)),
                                            strokeWidth = 2.dp.toPx()
                                        )
                                    }
                                    if (!isLastNodeWithoutGap) {
                                        drawLine(
                                            color = railLineColor,
                                            start = Offset(centerX, (dotCenterY + ringGap).coerceAtMost(size.height)),
                                            end = Offset(centerX, size.height),
                                            strokeWidth = 2.dp.toPx()
                                        )
                                    }
                                    drawCircle(
                                        color = nodeColor.copy(alpha = 0.2f),
                                        radius = dotRadius + 3.dp.toPx(),
                                        center = Offset(centerX, dotCenterY)
                                    )
                                    drawCircle(
                                        color = nodeColor,
                                        radius = dotRadius,
                                        center = Offset(centerX, dotCenterY)
                                    )
                                }

                                Spacer(modifier = Modifier.width(6.dp))

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(bottom = if (gapAfter == null) 12.dp else 0.dp)
                                ) {
                                    AbsenceItem(
                                        uiModel = uiModel,
                                        onEdit = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onEditTripClick(profileId, uiModel.id)
                                        },
                                        onDelete = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            absenceToDelete = absences.find { it.id == uiModel.id }
                                        },
                                        onViewStamps = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            selectedAbsenceForStamps = uiModel
                                        }
                                    )
                                }
                            }

                            if (gapAfter != null) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(IntrinsicSize.Min),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Canvas(
                                        modifier = Modifier
                                            .width(22.dp)
                                            .fillMaxHeight()
                                    ) {
                                        val centerX = size.width / 2f
                                        drawLine(
                                            color = railLineColor,
                                            start = Offset(centerX, 0f),
                                            end = Offset(centerX, if (isLastOverall) size.height * 0.5f else size.height),
                                            strokeWidth = 2.dp.toPx()
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(vertical = 8.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                            shape = MaterialTheme.shapes.small
                                        ) {
                                            Text(
                                                text = gapAfter,
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (fabExpanded) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.3f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { fabExpanded = false }
                        )
                )
            }
        }
    }

    if (absenceToDelete != null) {
        AlertDialog(
            onDismissRequest = { absenceToDelete = null },
            title = { Text(stringResource(R.string.delete_absence_record)) },
            text = { Text(stringResource(R.string.delete_absence_confirmation)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        absenceToDelete?.let { viewModel.deleteAbsence(it) }
                        absenceToDelete = null
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar("Absence record deleted")
                        }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { absenceToDelete = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (selectedAbsenceForStamps != null) {
        val selectedUiModel = selectedAbsenceForStamps!!
        val relatedEvidence = remember(selectedUiModel, allEvidence) {
            val sDate = selectedUiModel.startDate
            val eDate = selectedUiModel.endDate
            if (sDate != null && eDate != null) {
                allEvidence.filter { ev ->
                    ev.id in selectedUiModel.evidenceIds ||
                        (!ev.date.isBefore(sDate) && !ev.date.isAfter(eDate))
                }.distinctBy { it.id }
            } else {
                allEvidence.filter { it.id in selectedUiModel.evidenceIds }
            }
        }

        var fullScreenImageFile by remember { mutableStateOf<File?>(null) }
        var currentTargetEvidenceId by remember { mutableStateOf<Long?>(null) }
        var showSavedScansPickerForEvidenceId by remember { mutableStateOf<Long?>(null) }

        val savedStampFiles by produceState(
            initialValue = emptyList(),
            selectedAbsenceForStamps
        ) {
            value = withContext(Dispatchers.IO) {
                val stampsDir = File(context.filesDir, "stamps")
                if (stampsDir.exists()) {
                    stampsDir.listFiles { _, name -> name.endsWith(".jpg", ignoreCase = true) }
                        ?.sortedByDescending { it.lastModified() } ?: emptyList()
                } else {
                    emptyList()
                }
            }
        }

        val existingImageFiles by produceState(
            initialValue = emptyMap(),
            relatedEvidence
        ) {
            value = withContext(Dispatchers.IO) {
                relatedEvidence.mapNotNull { ev ->
                    val path = ev.imagePath?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val file = File(path)
                    if (file.exists()) ev.id to file else null
                }.toMap()
            }
        }

        val galleryLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.GetContent()
        ) { uri: Uri? ->
            val evId = currentTargetEvidenceId
            if (uri != null && evId != null) {
                viewModel.updateEvidenceImagePath(context, evId, uri)
            }
        }

        AlertDialog(
            onDismissRequest = { selectedAbsenceForStamps = null },
            title = { Text("Stamp Evidence - ${selectedUiModel.tripName}") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    if (relatedEvidence.isEmpty()) {
                        Text("No direct stamp photos attached to this trip record.")
                    } else {
                        relatedEvidence.forEach { evidence ->
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = "${evidence.type}: ${evidence.date} - ${evidence.location ?: "Unspecified Port"}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Source: ${evidence.source}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )

                                    val imgFile = existingImageFiles[evidence.id]
                                    val hasImage = imgFile != null

                                    if (imgFile != null) {
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Card(
                                            shape = MaterialTheme.shapes.medium,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            AsyncImage(
                                                model = imgFile,
                                                contentDescription = "Passport Stamp Image",
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(260.dp)
                                                    .clickable { fullScreenImageFile = imgFile },
                                                contentScale = ContentScale.Fit
                                            )
                                        }
                                        Text(
                                            "Tap image to zoom & inspect",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(top = 4.dp)
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        TextButton(
                                            onClick = {
                                                currentTargetEvidenceId = evidence.id
                                                galleryLauncher.launch("image/*")
                                            }
                                        ) {
                                            Text(if (hasImage) "Gallery" else "+ Gallery")
                                        }

                                        if (savedStampFiles.isNotEmpty()) {
                                            TextButton(
                                                onClick = {
                                                    showSavedScansPickerForEvidenceId = evidence.id
                                                }
                                            ) {
                                                Text(if (hasImage) "Saved Scans" else "+ Saved Scans (${savedStampFiles.size})")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            dismissButton = {
                if (savedScannedImageCount > 0 && rescanProgress == null) {
                    TextButton(
                        onClick = {
                            selectedAbsenceForStamps = null
                            showRescanConfirmDialog = true
                        }
                    ) {
                        Text("Re-scan All")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedAbsenceForStamps = null }) {
                    Text("Close")
                }
            }
        )

        if (showSavedScansPickerForEvidenceId != null) {
            val evId = showSavedScansPickerForEvidenceId!!
            AlertDialog(
                onDismissRequest = { showSavedScansPickerForEvidenceId = null },
                title = { Text("Select Saved Stamp Photo", fontWeight = FontWeight.Bold) },
                text = {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(0.7f)
                    ) {
                        items(savedStampFiles) { file ->
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                ),
                                shape = MaterialTheme.shapes.large,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.updateEvidenceImagePath(context, evId, Uri.fromFile(file))
                                        showSavedScansPickerForEvidenceId = null
                                    }
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Card(
                                        shape = MaterialTheme.shapes.medium,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        AsyncImage(
                                            model = file,
                                            contentDescription = "Stamp Preview",
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(260.dp),
                                            contentScale = ContentScale.Fit
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = file.name,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "Tap card to attach this stamp image",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showSavedScansPickerForEvidenceId = null }) {
                        Text("Cancel", fontWeight = FontWeight.Bold)
                    }
                }
            )
        }

        val targetZoomFile = fullScreenImageFile
        if (targetZoomFile != null) {
            ZoomableImageDialog(
                imageFile = targetZoomFile,
                title = "Full Stamp Photo",
                onDismiss = { fullScreenImageFile = null }
            )
        }
    }

    if (showUkviRulesDialog) {
        UkviRulesGuideDialog(onDismiss = { showUkviRulesDialog = false })
    }

    if (showRescanConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showRescanConfirmDialog = false },
            icon = { Icon(Icons.Default.AutoFixHigh, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Re-scan Saved Stamps", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Re-analyze $savedScannedImageCount saved stamp photo(s) using the updated scanner and re-reconcile trips? Manual entries will not be affected."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRescanConfirmDialog = false
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        viewModel.reprocessAllScans(
                            profileId = profileId,
                            debugLogging = isDebuggable
                        ) { summary ->
                            val msg = buildString {
                                append("Re-scanned ${summary.imagesScanned} photo(s)")
                                val details = buildList {
                                    if (summary.updatedCount > 0) add("${summary.updatedCount} updated")
                                    if (summary.removedDuplicatesCount > 0) add("${summary.removedDuplicatesCount} duplicate(s) removed")
                                    if (summary.suspiciousCount > 0) add("${summary.suspiciousCount} need(s) date check")
                                }
                                if (details.isNotEmpty()) {
                                    append(": ${details.joinToString(", ")}")
                                } else {
                                    append(" — all stamps up to date")
                                }
                            }
                            coroutineScope.launch {
                                snackbarHostState.showSnackbar(msg)
                            }
                        }
                    }
                ) {
                    Text("Re-scan", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRescanConfirmDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    val activeRescan = rescanProgress
    if (activeRescan != null) {
        val (processed, total) = activeRescan
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Re-scanning Stamps", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (total > 0) {
                        LinearProgressIndicator(
                            progress = { (processed.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "Analyzing stamp $processed of $total…",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = "Preparing saved stamp photos…",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            },
            confirmButton = {}
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileDetailTopBar(
    profileName: String?,
    hasSavedStamps: Boolean = false,
    isRescanning: Boolean = false,
    onBack: () -> Unit,
    onEditProfileClick: () -> Unit,
    onExportCsv: () -> Unit,
    onExportPdf: () -> Unit,
    onRescanSavedStamps: () -> Unit = {},
    onRestoreCleanTrips: () -> Unit = {}
) {
    val haptic = LocalHapticFeedback.current
    var showExportMenu by remember { mutableStateOf(false) }

    TopAppBar(
        title = {
            Text(
                profileName ?: stringResource(R.string.profile_details),
                fontWeight = FontWeight.Bold
            )
        },
        navigationIcon = {
            IconButton(onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onBack()
            }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
        },
        actions = {
            IconButton(onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onEditProfileClick()
            }) {
                Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.edit_profile))
            }

            Box {
                IconButton(onClick = { showExportMenu = true }) {
                    Icon(Icons.Default.Download, contentDescription = stringResource(R.string.export))
                }

                DropdownMenu(
                    expanded = showExportMenu,
                    onDismissRequest = { showExportMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.export_as_csv)) },
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            showExportMenu = false
                            onExportCsv()
                        },
                        leadingIcon = { Icon(Icons.Default.Description, contentDescription = null) }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.export_as_pdf)) },
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            showExportMenu = false
                            onExportPdf()
                        },
                        leadingIcon = { Icon(Icons.Default.Description, contentDescription = null) }
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Re-scan Saved Stamps") },
                        enabled = hasSavedStamps && !isRescanning,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            showExportMenu = false
                            onRescanSavedStamps()
                        },
                        leadingIcon = { Icon(Icons.Default.AutoFixHigh, contentDescription = null) }
                    )
                    DropdownMenuItem(
                        text = { Text("Restore Clean Trips") },
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            showExportMenu = false
                            onRestoreCleanTrips()
                        },
                        leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) }
                    )
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background
        )
    )
}

@Composable
fun ProfileDetailFAB(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onScanClick: () -> Unit,
    onManualEntryClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 45f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "fab_rotation"
    )

    Column(horizontalAlignment = Alignment.End) {
        AnimatedVisibility(
            visible = expanded,
            enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut()
        ) {
            Column(horizontalAlignment = Alignment.End) {
                ExtendedFloatingActionButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onExpandedChange(false)
                        onScanClick()
                    },
                    icon = { Icon(Icons.Default.CameraAlt, contentDescription = null) },
                    text = { Text(stringResource(R.string.scan_page)) },
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(bottom = 10.dp)
                )

                ExtendedFloatingActionButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onExpandedChange(false)
                        onManualEntryClick()
                    },
                    icon = { Icon(Icons.Default.Edit, contentDescription = null) },
                    text = { Text(stringResource(R.string.manual_entry)) },
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            }
        }

        FloatingActionButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onExpandedChange(!expanded)
            },
            containerColor = if (expanded) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primary,
            contentColor = if (expanded) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onPrimary,
            shape = MaterialTheme.shapes.large
        ) {
            Icon(
                Icons.Default.Add,
                contentDescription = stringResource(R.string.add_trip_options),
                modifier = Modifier.rotate(rotation)
            )
        }
    }
}

@Composable
fun EmptyAbsenceState(
    onScanClick: () -> Unit,
    onManualEntryClick: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        shape = MaterialTheme.shapes.extraLarge
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp)
        ) {
            Surface(
                modifier = Modifier.size(64.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Default.FlightTakeoff,
                        contentDescription = null,
                        modifier = Modifier.size(30.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                stringResource(R.string.no_trips_recorded),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "Scan passport entry/exit stamps or manually add trips outside the UK.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FilledTonalButton(
                    onClick = onScanClick,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Scan Stamp")
                }
                Button(
                    onClick = onManualEntryClick,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Add Manual")
                }
            }
        }
    }
}

@Composable
fun ComplianceCard(
    status: ComplianceStatus?,
    onShowRulesClick: () -> Unit = {}
) {
    status ?: return
    val statusColors = MaterialTheme.statusColors

    val isNoDirectIlr = status.statusMessage.startsWith("No Direct ILR")
    val isBreachOrReset = status.peakAbsencesAny12Months > 180L ||
        status.clockResetDate != null ||
        status.statusMessage.startsWith("Pending")
    val isWarningOnly = !isBreachOrReset && status.isAtRisk

    val containerColor = when {
        isBreachOrReset -> MaterialTheme.colorScheme.errorContainer
        isWarningOnly -> statusColors.warningContainer
        else -> statusColors.safeContainer
    }
    val contentColor = when {
        isBreachOrReset -> MaterialTheme.colorScheme.onErrorContainer
        isWarningOnly -> statusColors.onWarningContainer
        else -> statusColors.onSafeContainer
    }
    val accentColor = when {
        isBreachOrReset -> MaterialTheme.colorScheme.error
        isWarningOnly -> statusColors.warning
        else -> statusColors.safe
    }
    val onAccentColor = when {
        isBreachOrReset -> MaterialTheme.colorScheme.onError
        isWarningOnly -> statusColors.onWarning
        else -> statusColors.onSafe
    }

    val targetProgress = (status.peakAbsencesAny12Months / 180f).coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(durationMillis = 1000, easing = LinearOutSlowInEasing),
        label = "progress"
    )

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.elevatedCardColors(containerColor = containerColor),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = status.statusMessage,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = contentColor
                    )
                    val remainingAllowance = 180L - status.peakAbsencesAny12Months
                    Text(
                        text = if (remainingAllowance >= 0L) {
                            "${remainingAllowance}d allowance remaining in peak window"
                        } else {
                            "Exceeded limit by ${-remainingAllowance}d"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor.copy(alpha = 0.85f)
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onShowRulesClick,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Default.Info,
                            contentDescription = "UKVI Absence Rules Guide",
                            tint = contentColor.copy(alpha = 0.78f),
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    Surface(
                        color = accentColor,
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Text(
                            text = "${status.peakAbsencesAny12Months}/180d",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.labelLarge,
                            color = onAccentColor,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            LinearProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp),
                color = accentColor,
                trackColor = contentColor.copy(alpha = 0.14f),
                strokeCap = StrokeCap.Round
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("0d", style = MaterialTheme.typography.labelSmall, color = contentColor.copy(alpha = 0.65f))
                Text("150d warn", style = MaterialTheme.typography.labelSmall, color = contentColor.copy(alpha = 0.65f))
                Text("180d limit", style = MaterialTheme.typography.labelSmall, color = contentColor.copy(alpha = 0.65f))
            }

            if (status.peakWindowStart != null) {
                Text(
                    text = stringResource(R.string.worst_window_starts, status.peakWindowStart.format(DETAIL_DATE_FORMATTER)),
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor.copy(alpha = 0.8f),
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                InfoItem(
                    label = stringResource(R.string.last_12m),
                    value = "${status.totalAbsencesLast12Months}d",
                    contentColor = contentColor
                )
                InfoItem(
                    label = stringResource(R.string.total_in_uk),
                    value = "${status.totalDaysInUK}d",
                    contentColor = contentColor
                )
                InfoItem(
                    label = if (status.clockResetDate != null) stringResource(R.string.new_ilr) else stringResource(R.string.remaining),
                    value = if (isNoDirectIlr) "N/A" else formatCountdownHuman(status.daysToFiveYears),
                    contentColor = contentColor
                )
            }

            val targetIlr = status.targetIlrDate
            val applyFrom = status.earliestApplicationDate
            if (targetIlr != null && applyFrom != null && !isNoDirectIlr) {
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    color = contentColor.copy(alpha = 0.08f),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.Event,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = contentColor
                        )
                        Text(
                            text = "Target: ${targetIlr.format(DETAIL_DATE_FORMATTER)} • Apply from ${applyFrom.format(DETAIL_DATE_FORMATTER)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = contentColor,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (status.clockResetDate != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.clock_restarted_message, status.clockResetDate.format(DETAIL_DATE_FORMATTER)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(8.dp),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
fun InfoItem(label: String, value: String, contentColor: Color) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor.copy(alpha = 0.7f),
            fontWeight = FontWeight.Bold
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.ExtraBold,
            color = contentColor
        )
    }
}

@Composable
fun AbsenceItem(
    uiModel: AbsenceUiModel,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onViewStamps: () -> Unit = {}
) {
    val interactionSource = remember { MutableInteractionSource() }
    val scale by animateFloatAsState(
        targetValue = if (interactionSource.collectIsPressedAsState().value) 0.97f else 1f,
        label = "scale"
    )

    val badgeContainerColor = if (uiModel.isOngoing) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
    }
    val badgeContentColor = if (uiModel.isOngoing) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.primary
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .scale(scale)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                onClick = onEdit
            ),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = badgeContainerColor,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.size(56.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        if (uiModel.hasDeparture) Icons.Default.FlightTakeoff else Icons.Default.FlightLand,
                        contentDescription = null,
                        tint = badgeContentColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = uiModel.durationText,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeContentColor,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = uiModel.tripName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (uiModel.isOngoing) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.extraSmall
                        ) {
                            Text(
                                stringResource(R.string.ongoing),
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }
                    if (uiModel.isPartial && !uiModel.isFirstArrival) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = MaterialTheme.shapes.extraSmall
                        ) {
                            Text(
                                stringResource(R.string.partial),
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }
                    if (uiModel.isFirstArrival) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            shape = MaterialTheme.shapes.extraSmall
                        ) {
                            Text(
                                stringResource(R.string.first_arrival),
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }
                }
                Text(
                    text = uiModel.dateRange,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (uiModel.isOngoing) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (uiModel.isOngoing) FontWeight.Bold else FontWeight.Normal
                )
                if (!uiModel.purpose.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        shape = MaterialTheme.shapes.extraSmall,
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        Text(
                            text = uiModel.purpose,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (uiModel.evidenceIds.isNotEmpty()) {
                IconButton(onClick = onViewStamps) {
                    Icon(
                        Icons.Default.Image,
                        contentDescription = "View Stamp Image",
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                    )
                }
            }

            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = stringResource(R.string.delete),
                    tint = MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                )
            }
        }
    }
}

@Composable
private fun QuickStatsStrip(
    tripsCount: Int,
    longestTripDays: Long,
    totalOutDays: Long
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            QuickStatCell(label = "Trips", value = "$tripsCount", modifier = Modifier.weight(1f))
            VerticalDivider(modifier = Modifier.height(26.dp), color = MaterialTheme.colorScheme.outlineVariant)
            QuickStatCell(label = "Longest Trip", value = "${longestTripDays}d", modifier = Modifier.weight(1f))
            VerticalDivider(modifier = Modifier.height(26.dp), color = MaterialTheme.colorScheme.outlineVariant)
            QuickStatCell(label = "Total Out", value = "${totalOutDays}d", modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun QuickStatCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun UkviRulesGuideDialog(onDismiss: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("UKVI Absence Rules Guide", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                UkviRuleBullet(
                    title = "180-Day Rolling 12-Month Limit",
                    description = "Under general Appendix Continuous Residence rules, you must not be outside the UK for more than 180 whole days in any rolling 12-month period during your qualifying residence period."
                )
                UkviRuleBullet(
                    title = "Departure & Return Days Excluded",
                    description = "Only whole 24-hour days spent outside the UK count toward your total. The day you leave and the day you return do not count."
                )
                UkviRuleBullet(
                    title = "28-Day Early Application Window",
                    description = "You can usually apply up to 28 days before completing your qualifying 3-year or 5-year continuous residence period."
                )
                UkviRuleBullet(
                    title = "Continuous Residence Reset",
                    description = "Exceeding 180 days in a rolling 12-month window generally breaks continuous residence and restarts the qualifying clock from your next UK return."
                )
                HorizontalDivider()
                Text(
                    text = "Source: UK Government — Immigration Rules Appendix Continuous Residence. Indefi is an independent tracking aid and is not affiliated with UKVI or the UK Home Office.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = { uriHandler.openUri(UKVI_CONTINUOUS_RESIDENCE_URL) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Open Official GOV.UK Guidance")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Got it", fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun UkviRuleBullet(title: String, description: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}


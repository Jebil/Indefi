package com.jebil.ukilrtracker.ui.screens

import androidx.compose.animation.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jebil.ukilrtracker.R
import com.jebil.ukilrtracker.data.entity.Trip
import com.jebil.ukilrtracker.data.entity.toTrip
import com.jebil.ukilrtracker.ui.components.DatePickerField
import com.jebil.ukilrtracker.ui.components.LocalDateSaver
import com.jebil.ukilrtracker.ui.theme.statusColors
import com.jebil.ukilrtracker.util.AirportData
import com.jebil.ukilrtracker.viewmodel.TripViewModel
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTripScreen(
    viewModel: TripViewModel,
    profileId: Long,
    tripId: Long? = null,
    initialStartDate: LocalDate? = null,
    initialEndDate: LocalDate? = null,
    initialOrigin: String? = null,
    initialDestination: String? = null,
    scanType: String? = null,
    onBack: () -> Unit,
    onScanClick: () -> Unit = {}
) {
    val existingAbsenceFlow = remember(tripId) {
        if (tripId != null) viewModel.getAbsenceById(tripId) else null
    }
    val existingAbsence by (existingAbsenceFlow?.collectAsState(initial = null) ?: remember { mutableStateOf(null) })

    val currentProfile by viewModel.currentProfile.collectAsState()
    val currentCompliance by viewModel.complianceStatus.collectAsState()
    val allAbsences by viewModel.absences.collectAsState()
    val haptic = LocalHapticFeedback.current
    val statusColors = MaterialTheme.statusColors

    var origin by rememberSaveable { mutableStateOf("") }
    var destination by rememberSaveable { mutableStateOf("") }
    var purpose by rememberSaveable { mutableStateOf("") }
    var startDate by rememberSaveable(stateSaver = LocalDateSaver) { mutableStateOf<LocalDate?>(null) }
    var endDate by rememberSaveable(stateSaver = LocalDateSaver) { mutableStateOf<LocalDate?>(null) }
    var hasInitializedExisting by rememberSaveable { mutableStateOf(false) }
    var hasInitializedScan by rememberSaveable { mutableStateOf(false) }

    val predictedCompliance = remember(startDate, endDate, allAbsences, currentProfile) {
        val profile = currentProfile
        val sDate = startDate
        val eDate = endDate
        if (sDate != null && eDate != null && profile != null) {
            if (sDate.isAfter(eDate)) return@remember null
            val simulatedTrip = Trip(id = tripId ?: 0L, profileId = profileId, startDate = sDate, endDate = eDate)
            val simulatedTrips = allAbsences.filter { it.id != (tripId ?: -1L) }.map { it.toTrip() } + simulatedTrip
            viewModel.simulateCompliance(simulatedTrips, profile)
        } else null
    }

    LaunchedEffect(existingAbsence) {
        val loaded = existingAbsence
        if (loaded != null && !hasInitializedExisting) {
            origin = loaded.departurePort ?: loaded.overseasOrigin ?: ""
            destination = loaded.overseasDest ?: loaded.returnPort ?: ""
            purpose = loaded.purpose ?: ""
            startDate = loaded.departureDate ?: loaded.returnDate
            endDate = loaded.returnDate
            hasInitializedExisting = true
        }
    }

    LaunchedEffect(initialOrigin, initialDestination, initialStartDate, initialEndDate) {
        if (tripId == null && !hasInitializedScan) {
            if (initialOrigin != null) origin = AirportData.standardizeLocation(initialOrigin) ?: initialOrigin
            if (initialDestination != null) destination = AirportData.standardizeLocation(initialDestination) ?: initialDestination
            if (initialStartDate != null) startDate = initialStartDate
            if (initialEndDate != null) endDate = initialEndDate
            hasInitializedScan = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (tripId != null) stringResource(R.string.edit_trip) else stringResource(R.string.add_trip), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onScanClick) {
                        Icon(Icons.Default.CameraAlt, contentDescription = "Scan Passport")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .imePadding()
                .padding(16.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            AnimatedVisibility(visible = scanType != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Default.Info, null, tint = MaterialTheme.colorScheme.primary)
                        val message = when (scanType) {
                            "ARRIVAL" -> "Detected Return to UK at ${destination.ifBlank { "Unknown" }}. Pre-filled as Arrival Port."
                            "DEPARTURE" -> "Detected Departure from UK at ${origin.ifBlank { "Unknown" }}. Pre-filled as Departure Port."
                            else -> "Detected stamp data. Pre-filled available info."
                        }
                        Text(message, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        Icons.Default.Info,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        "UKVI rules: departure & return days do not count — only full days outside the UK.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text(
                stringResource(R.string.record_absence_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )

            AirportAutocompleteField(
                value = origin,
                onValueChange = { origin = it },
                label = stringResource(R.string.departure_port_label),
                placeholder = stringResource(R.string.departure_port_placeholder),
                leadingIcon = { Icon(Icons.Default.Place, null) }
            )

            AirportAutocompleteField(
                value = destination,
                onValueChange = { destination = it },
                label = stringResource(R.string.overseas_destination_label),
                placeholder = stringResource(R.string.overseas_destination_placeholder),
                leadingIcon = { Icon(Icons.Default.Place, null) }
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = purpose,
                    onValueChange = { purpose = it },
                    label = { Text(stringResource(R.string.purpose_optional)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                val quickPurposes = listOf("Holiday", "Family Visit", "Business", "Personal")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    quickPurposes.forEach { preset ->
                        val selected = purpose.equals(preset, ignoreCase = true)
                        FilterChip(
                            selected = selected,
                            onClick = { purpose = if (selected) "" else preset },
                            label = { Text(preset) }
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                DatePickerField(
                    label = stringResource(R.string.departure_date),
                    selectedDate = startDate,
                    onDateSelected = { startDate = it },
                    modifier = Modifier.weight(1f)
                )
                DatePickerField(
                    label = stringResource(R.string.arrival_date),
                    selectedDate = endDate,
                    onDateSelected = { endDate = it },
                    modifier = Modifier.weight(1f)
                )
            }

            val anchorStartDate = startDate
            AnimatedVisibility(visible = anchorStartDate != null) {
                if (anchorStartDate != null) {
                    val quickDurations = listOf(3L, 7L, 14L, 21L, 30L)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Quick return:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        quickDurations.forEach { days ->
                            val targetEnd = anchorStartDate.plusDays(days)
                            val selected = endDate == targetEnd
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    endDate = targetEnd
                                },
                                label = { Text("+${days}d") }
                            )
                        }
                    }
                }
            }

            val sDate = startDate
            val eDate = endDate
            AnimatedVisibility(visible = sDate != null && eDate != null) {
                if (sDate != null && eDate != null) {
                    val rawDiff = ChronoUnit.DAYS.between(sDate, eDate)
                    val duration = maxOf(0L, rawDiff - 1L)
                    val isErrorTier = rawDiff < 0 || (
                        predictedCompliance != null && (
                            predictedCompliance.peakAbsencesAny12Months > 180L ||
                                predictedCompliance.clockResetDate != null
                            )
                        )
                    val isWarningTier = !isErrorTier && predictedCompliance?.isAtRisk == true

                    val cardBg = when {
                        isErrorTier -> MaterialTheme.colorScheme.errorContainer
                        isWarningTier -> statusColors.warningContainer
                        else -> statusColors.safeContainer
                    }
                    val cardFg = when {
                        isErrorTier -> MaterialTheme.colorScheme.onErrorContainer
                        isWarningTier -> statusColors.onWarningContainer
                        else -> statusColors.onSafeContainer
                    }
                    val barColor = when {
                        isErrorTier -> MaterialTheme.colorScheme.error
                        isWarningTier -> statusColors.warning
                        else -> statusColors.safe
                    }

                    Card(
                        colors = CardDefaults.cardColors(containerColor = cardBg),
                        modifier = Modifier.fillMaxWidth().animateContentSize()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = if (rawDiff < 0) stringResource(R.string.date_error_return_before_departure)
                                else pluralStringResource(R.plurals.days_outside_uk, duration.toInt(), duration.toInt()),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = cardFg
                            )

                            if (rawDiff >= 0 && predictedCompliance != null) {
                                Text(
                                    text = stringResource(R.string.compliance_status, predictedCompliance.statusMessage),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cardFg
                                )
                                val beforePeak = currentCompliance?.peakAbsencesAny12Months
                                val afterPeak = predictedCompliance.peakAbsencesAny12Months
                                val allowanceLeft = (180L - afterPeak).coerceAtLeast(0L)
                                val deltaText = if (beforePeak != null && beforePeak != afterPeak) {
                                    "Peak: ${beforePeak}d → ${afterPeak}d / 180d • ${allowanceLeft}d allowance left"
                                } else {
                                    "Peak: ${afterPeak}d / 180d • ${allowanceLeft}d allowance left"
                                }
                                Text(
                                    text = deltaText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cardFg.copy(alpha = 0.85f)
                                )
                                LinearProgressIndicator(
                                    progress = { (afterPeak / 180f).coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp)
                                        .height(6.dp),
                                    color = barColor,
                                    trackColor = cardFg.copy(alpha = 0.16f),
                                    strokeCap = StrokeCap.Round
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            val isSaveEnabled = (origin.isNotBlank() || destination.isNotBlank()) &&
                    sDate != null && eDate != null && !sDate.isAfter(eDate)

            Button(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (sDate != null && eDate != null) {
                        val cleanOrigin = origin.trim()
                        val cleanDest = destination.trim()
                        val cleanPurpose = purpose.trim().ifBlank { null }
                        val finalOrigin = AirportData.standardizeLocation(cleanOrigin) ?: cleanOrigin
                        val finalDest = AirportData.standardizeLocation(cleanDest) ?: cleanDest

                        if (tripId != null) {
                            viewModel.updateTrip(profileId, tripId, sDate, eDate, finalOrigin.ifBlank { null }, finalDest.ifBlank { null }, cleanPurpose)
                        } else {
                            viewModel.addTrip(profileId, sDate, eDate, finalOrigin.ifBlank { null }, finalDest.ifBlank { null }, cleanPurpose)
                        }
                        onBack()
                    }
                },
                modifier = Modifier.fillMaxWidth().height(56.dp),
                enabled = isSaveEnabled,
                shape = MaterialTheme.shapes.large
            ) {
                Text(
                    if (tripId != null) stringResource(R.string.update_trip) else stringResource(R.string.save_trip_record),
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AirportAutocompleteField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    leadingIcon: @Composable (() -> Unit)? = null
) {
    var expanded by remember { mutableStateOf(false) }
    val suggestions = remember(value, expanded) {
        if (value.length >= 2 && expanded) AirportData.searchAirports(value) else emptyList()
    }

    ExposedDropdownMenuBox(
        expanded = expanded && suggestions.isNotEmpty(),
        onExpandedChange = { expanded = it },
        modifier = modifier
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = {
                onValueChange(it)
                expanded = true
            },
            label = { Text(label) },
            placeholder = { Text(placeholder) },
            leadingIcon = leadingIcon,
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryEditable, true),
            singleLine = true
        )

        if (suggestions.isNotEmpty()) {
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                suggestions.forEach { airport ->
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(
                                    text = "${airport.city} (${airport.code})",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${airport.name}, ${airport.country}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        onClick = {
                            onValueChange("${airport.city} (${airport.code})")
                            expanded = false
                        },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Place,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    )
                }
            }
        }
    }
}

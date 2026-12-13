package com.jebil.ukilrtracker.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jebil.ukilrtracker.data.entity.Profile
import com.jebil.ukilrtracker.domain.ComplianceStatus
import com.jebil.ukilrtracker.ui.models.formatCountdownHuman
import com.jebil.ukilrtracker.ui.theme.statusColors
import com.jebil.ukilrtracker.viewmodel.ProfileViewModel
import com.jebil.ukilrtracker.viewmodel.TripViewModel
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val PROFILE_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: ProfileViewModel,
    tripViewModel: TripViewModel,
    onAddProfileClick: () -> Unit,
    onProfileClick: (Long) -> Unit,
    onEditProfileClick: (Long) -> Unit = {},
    onScanClick: (Long) -> Unit = {}
) {
    val profiles by viewModel.allProfiles.collectAsState()
    val allCompliance by tripViewModel.allProfilesCompliance.collectAsState()
    var profileToDelete by remember { mutableStateOf<Profile?>(null) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var isSearchActive by remember { mutableStateOf(false) }
    val searchFocusRequester = remember { FocusRequester() }

    LaunchedEffect(isSearchActive) {
        if (isSearchActive) {
            searchFocusRequester.requestFocus()
        }
    }

    val filteredProfiles = remember(profiles, searchQuery) {
        val query = searchQuery.trim()
        if (query.isEmpty()) profiles
        else profiles.filter { profile ->
            profile.name.contains(query, ignoreCase = true) ||
                profile.passportNumber?.contains(query, ignoreCase = true) == true ||
                profile.nationality?.contains(query, ignoreCase = true) == true ||
                profile.visaType?.displayName?.contains(query, ignoreCase = true) == true
        }
    }

    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    val backupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
        onResult = { uri ->
            uri?.let {
                viewModel.backupData(
                    context,
                    it,
                    onSuccess = { Toast.makeText(context, "Backup saved!", Toast.LENGTH_SHORT).show() },
                    onError = { msg -> Toast.makeText(context, "Backup failed: $msg", Toast.LENGTH_LONG).show() }
                )
            }
        }
    )

    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            uri?.let {
                viewModel.restoreData(
                    context,
                    it,
                    onSuccess = {
                        Toast.makeText(context, "Data restored! Restarting app...", Toast.LENGTH_LONG).show()
                        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
                        if (launchIntent != null) {
                            val restartIntent = Intent.makeRestartActivityTask(launchIntent.component)
                            context.startActivity(restartIntent)
                            Runtime.getRuntime().exit(0)
                        }
                    },
                    onError = { msg -> Toast.makeText(context, "Restore failed: $msg", Toast.LENGTH_LONG).show() }
                )
            }
        }
    )

    Scaffold(
        topBar = {
            Column {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            "Indefi",
                            fontWeight = FontWeight.ExtraBold,
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    },
                    actions = {
                        if (profiles.isNotEmpty()) {
                            IconButton(onClick = {
                                isSearchActive = !isSearchActive
                                if (!isSearchActive) searchQuery = ""
                            }) {
                                Icon(
                                    if (isSearchActive) Icons.Default.Close else Icons.Default.Search,
                                    contentDescription = if (isSearchActive) "Close Search" else "Search Profiles"
                                )
                            }
                        }
                        IconButton(onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            showAboutDialog = true
                        }) {
                            Icon(Icons.Default.Info, contentDescription = "About & Backup")
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )

                AnimatedVisibility(visible = isSearchActive) {
                    TextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .focusRequester(searchFocusRequester),
                        placeholder = { Text("Search name, passport, visa, or nationality...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear Search")
                                }
                            }
                        },
                        singleLine = true,
                        shape = MaterialTheme.shapes.large,
                        colors = TextFieldDefaults.colors(
                            focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                            unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent
                        )
                    )
                }
            }
        },
        floatingActionButton = {
            AnimatedVisibility(
                visible = profiles.isNotEmpty(),
                enter = scaleIn() + fadeIn(),
                exit = scaleOut() + fadeOut()
            ) {
                ExtendedFloatingActionButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onAddProfileClick()
                    },
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("New Profile", fontWeight = FontWeight.Bold) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            }
        }
    ) { innerPadding ->
        if (profiles.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    Surface(
                        modifier = Modifier.size(96.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Default.FlightTakeoff,
                                contentDescription = null,
                                modifier = Modifier.size(44.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                    Text(
                        "Start your ILR Journey",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "Track UK absences for yourself and your family privately on-device.",
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(24.dp))

                    OutlinedCard(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OnboardingStepRow("1", "Create a profile with your visa route and arrival date")
                            OnboardingStepRow("2", "Scan passport stamps with AI OCR or log trips manually")
                            OnboardingStepRow("3", "Monitor your 180-day UKVI rolling 12-month allowance")
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    Button(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onAddProfileClick()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp),
                        shape = MaterialTheme.shapes.large
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Add First Profile", fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            val attentionCount = remember(profiles, allCompliance) {
                profiles.count { allCompliance[it.id]?.isAtRisk == true }
            }
            val onTrackCount = profiles.size - attentionCount

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(bottom = 96.dp, top = 8.dp, start = 16.dp, end = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    FamilyOverviewBanner(
                        totalProfiles = profiles.size,
                        onTrackCount = onTrackCount,
                        attentionCount = attentionCount
                    )
                }

                if (filteredProfiles.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "No profiles matching \"${searchQuery.trim()}\"",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                TextButton(onClick = { searchQuery = "" }) {
                                    Text("Clear Filter")
                                }
                            }
                        }
                    }
                } else {
                    itemsIndexed(
                        items = filteredProfiles,
                        key = { _, profile -> profile.id }
                    ) { _, profile ->
                        Box(modifier = Modifier.animateItem()) {
                            ProfileCard(
                                profile = profile,
                                compliance = allCompliance[profile.id],
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onProfileClick(profile.id)
                                },
                                onScanClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onScanClick(profile.id)
                                },
                                onEditClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onEditProfileClick(profile.id)
                                },
                                onDeleteClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    profileToDelete = profile
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (profileToDelete != null) {
        AlertDialog(
            onDismissRequest = { profileToDelete = null },
            title = { Text("Delete Profile") },
            text = { Text("Are you sure you want to delete ${profileToDelete?.name}? This will remove all their trip history permanently.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        profileToDelete?.let { viewModel.deleteProfile(it) }
                        profileToDelete = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { profileToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            icon = { Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("About Indefi & Your Privacy", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    AboutItem(
                        icon = Icons.Default.Storage,
                        title = "Local Storage Only",
                        description = "All your profile and trip data is stored exclusively on your device's internal database. We do not use any cloud services or servers."
                    )

                    AboutItem(
                        icon = Icons.Default.Lock,
                        title = "Zero Data Extraction",
                        description = "Your personal information, passport numbers, and travel history never leave your device. There is no background syncing or data collection."
                    )

                    AboutItem(
                        icon = Icons.Default.Info,
                        title = "Image Processing",
                        description = "When you scan a passport or stamp, the image is processed locally using on-device machine learning. Cropped stamp photos are saved privately on your device so you can review them later, are never uploaded, and are deleted when you remove the trip."
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                    Text("Support & Legal", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val uriHandler = LocalUriHandler.current
                        OutlinedButton(
                            onClick = { uriHandler.openUri("https://jebil.github.io/Indefi/privacy-policy.html") },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Privacy Policy")
                        }
                        OutlinedButton(
                            onClick = { uriHandler.openUri(com.jebil.ukilrtracker.ui.components.UKVI_CONTINUOUS_RESIDENCE_URL) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("GOV.UK Rules")
                        }
                    }

                    Text("Advanced Tools", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { backupLauncher.launch("indefi_backup_${LocalDate.now()}.db") },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Export Backup")
                        }
                        OutlinedButton(
                            onClick = { restoreLauncher.launch(arrayOf("application/octet-stream", "*/*")) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Import Backup")
                        }
                    }

                    Text(
                        text = "Indefi is built with a 'Privacy First' approach to ensure your sensitive immigration data remains completely under your control.",
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 8.dp),
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) {
                    Text("Close")
                }
            }
        )
    }
}

@Composable
private fun OnboardingStepRow(stepNumber: String, text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            modifier = Modifier.size(26.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = stepNumber,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun FamilyOverviewBanner(
    totalProfiles: Int,
    onTrackCount: Int,
    attentionCount: Int
) {
    val statusColors = MaterialTheme.statusColors
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$totalProfiles ${if (totalProfiles == 1) "Profile" else "Profiles"} Tracked",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (onTrackCount > 0) {
                        Surface(
                            color = statusColors.safeContainer,
                            shape = MaterialTheme.shapes.small
                        ) {
                            Text(
                                text = "$onTrackCount On Track",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = statusColors.onSafeContainer
                            )
                        }
                    }
                    if (attentionCount > 0) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.small
                        ) {
                            Text(
                                text = "$attentionCount Attention",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }
            Text(
                text = "Monitoring UKVI 180-day absence allowance across any rolling 12-month window.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun AboutItem(icon: ImageVector, title: String, description: String) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(description, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun ProfileCard(
    profile: Profile,
    compliance: ComplianceStatus?,
    onClick: () -> Unit,
    onScanClick: () -> Unit,
    onEditClick: () -> Unit = {},
    onDeleteClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val statusColors = MaterialTheme.statusColors
    var showMenu by remember { mutableStateOf(false) }

    val today = LocalDate.now()
    val targetYears = profile.visaType?.yearsToILR?.toLong() ?: 5L

    val effectiveArrivalDate = compliance?.clockResetDate ?: profile.dateOfArrival
    val targetDate = if (targetYears > 0) effectiveArrivalDate?.plusYears(targetYears) else null

    val totalDaysNeeded = if (effectiveArrivalDate != null && targetDate != null) {
        ChronoUnit.DAYS.between(effectiveArrivalDate, targetDate)
    } else 0L
    val daysPassed = if (effectiveArrivalDate != null && totalDaysNeeded > 0) {
        ChronoUnit.DAYS.between(effectiveArrivalDate, today).coerceIn(0, totalDaysNeeded)
    } else 0L
    val targetProgress = if (totalDaysNeeded > 0) daysPassed.toFloat() / totalDaysNeeded.toFloat() else 0f

    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
        label = "progress"
    )

    val daysRemaining = compliance?.daysToFiveYears ?: (totalDaysNeeded - daysPassed).coerceAtLeast(0)

    val remainingText = when {
        targetYears == 0L -> "N/A"
        effectiveArrivalDate == null -> "--"
        daysRemaining <= 0L && targetProgress >= 1f -> "Eligible"
        else -> formatCountdownHuman(daysRemaining)
    }

    val isBreachOrReset = compliance != null && (
        compliance.peakAbsencesAny12Months > 180L ||
            compliance.clockResetDate != null ||
            effectiveArrivalDate == null
        )
    val isWarningOnly = compliance != null && !isBreachOrReset && compliance.isAtRisk

    val ringColor = when {
        isBreachOrReset -> MaterialTheme.colorScheme.error
        isWarningOnly -> statusColors.warning
        else -> statusColors.safe
    }

    val cardContainerColor = when {
        isBreachOrReset -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
        isWarningOnly -> statusColors.warningContainer.copy(alpha = 0.55f)
        else -> MaterialTheme.colorScheme.surface
    }

    val statusTextColor = when {
        isBreachOrReset -> MaterialTheme.colorScheme.error
        isWarningOnly -> statusColors.warning
        else -> statusColors.safe
    }

    val statusIcon = when {
        isBreachOrReset -> Icons.Default.Error
        isWarningOnly -> Icons.Default.Warning
        else -> Icons.Default.CheckCircle
    }

    val interactionSource = remember { MutableInteractionSource() }
    val scale by animateFloatAsState(
        targetValue = if (interactionSource.collectIsPressedAsState().value) 0.98f else 1f,
        label = "scale"
    )

    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .scale(scale),
        shape = MaterialTheme.shapes.extraLarge,
        interactionSource = interactionSource,
        colors = CardDefaults.cardColors(containerColor = cardContainerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 18.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(66.dp)) {
                CircularProgressIndicator(
                    progress = { animatedProgress },
                    modifier = Modifier.fillMaxSize(),
                    color = ringColor,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round,
                    strokeWidth = 6.dp
                )
                Text(
                    text = remainingText,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 11.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    maxLines = 1
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = profile.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (profile.visaType != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.8f),
                        shape = MaterialTheme.shapes.extraSmall
                    ) {
                        Text(
                            text = profile.visaType.displayName,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (compliance != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            statusIcon,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = statusTextColor
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = compliance.statusMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = statusTextColor,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Text(
                        text = "Peak: ${compliance.peakAbsencesAny12Months}/180d",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    LinearProgressIndicator(
                        progress = { (compliance.peakAbsencesAny12Months / 180f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp, bottom = 2.dp)
                            .height(4.dp),
                        color = statusTextColor,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        strokeCap = StrokeCap.Round
                    )

                    val applyDate = compliance.earliestApplicationDate
                    if (applyDate != null && targetYears > 0L) {
                        Text(
                            text = "Apply from ${applyDate.format(PROFILE_DATE_FORMATTER)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else {
                    val arrivalText = profile.dateOfArrival?.format(PROFILE_DATE_FORMATTER) ?: "Pending Scan / Arrival"
                    Text(
                        text = "Arrived: $arrivalText",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            Spacer(modifier = Modifier.width(4.dp))

            FilledTonalIconButton(
                onClick = onScanClick,
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            ) {
                Icon(Icons.Default.CameraAlt, contentDescription = "Scan Passport")
            }

            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "More Options")
                }
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Edit Profile") },
                        leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                        onClick = {
                            showMenu = false
                            onEditClick()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete Profile", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = {
                            showMenu = false
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onDeleteClick()
                        }
                    )
                }
            }
        }
    }
}

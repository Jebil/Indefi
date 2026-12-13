package com.jebil.ukilrtracker.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jebil.ukilrtracker.data.entity.Profile
import com.jebil.ukilrtracker.data.entity.VisaType
import com.jebil.ukilrtracker.ui.components.DatePickerField
import com.jebil.ukilrtracker.ui.components.LocalDateSaver
import com.jebil.ukilrtracker.ui.components.VisaTypeDropdown
import com.jebil.ukilrtracker.viewmodel.ProfileViewModel
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val PROFILE_PREVIEW_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddProfileScreen(
    viewModel: ProfileViewModel,
    profileId: Long? = null,
    onBack: () -> Unit
) {
    val existingProfileFlow = remember(profileId) {
        if (profileId != null) viewModel.getProfileById(profileId) else null
    }
    val existingProfile by (existingProfileFlow?.collectAsState(initial = null) ?: remember { mutableStateOf(null) })

    var name by rememberSaveable { mutableStateOf("") }
    var nameTouched by rememberSaveable { mutableStateOf(false) }
    var passportNumber by rememberSaveable { mutableStateOf("") }
    var nationality by rememberSaveable { mutableStateOf("") }
    var visaType by rememberSaveable { mutableStateOf<VisaType?>(null) }
    var arrivalDate by rememberSaveable(stateSaver = LocalDateSaver) { mutableStateOf<LocalDate?>(null) }
    var dob by rememberSaveable(stateSaver = LocalDateSaver) { mutableStateOf<LocalDate?>(null) }
    var hasInitialized by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(existingProfile) {
        val loaded = existingProfile
        if (loaded != null && !hasInitialized) {
            name = loaded.name
            passportNumber = loaded.passportNumber ?: ""
            nationality = loaded.nationality ?: ""
            visaType = loaded.visaType
            arrivalDate = loaded.dateOfArrival
            dob = loaded.dateOfBirth
            hasInitialized = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (profileId == null) "Add Profile" else "Edit Profile",
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
            OutlinedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        "Personal Details",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    OutlinedTextField(
                        value = name,
                        onValueChange = {
                            nameTouched = true
                            name = it
                        },
                        label = { Text("Full Name*") },
                        leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                        isError = nameTouched && name.isBlank(),
                        supportingText = if (nameTouched && name.isBlank()) {
                            { Text("Please enter a full name") }
                        } else null,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    OutlinedTextField(
                        value = passportNumber,
                        onValueChange = { passportNumber = it },
                        label = { Text("Passport Number") },
                        leadingIcon = { Icon(Icons.Default.Badge, contentDescription = null) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    OutlinedTextField(
                        value = nationality,
                        onValueChange = { nationality = it },
                        label = { Text("Nationality") },
                        leadingIcon = { Icon(Icons.Default.Flag, contentDescription = null) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    DatePickerField(
                        label = "Date of Birth",
                        selectedDate = dob,
                        onDateSelected = { dob = it }
                    )
                }
            }

            OutlinedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        "Immigration & Visa",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    VisaTypeDropdown(
                        selectedType = visaType,
                        onTypeSelected = { visaType = it }
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        DatePickerField(
                            label = "Official UK Arrival Date",
                            selectedDate = arrivalDate,
                            onDateSelected = { arrivalDate = it }
                        )
                        Text(
                            text = "Optional: leave blank to auto-detect from your first UK arrival stamp.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = visaType != null) {
                visaType?.let { selectedVisa ->
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                Icons.Default.Event,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = selectedVisa.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                if (selectedVisa.yearsToILR == 0) {
                                    Text(
                                        text = "This visa route does not directly lead to ILR.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                } else {
                                    val arr = arrivalDate
                                    if (arr != null) {
                                        val target = arr.plusYears(selectedVisa.yearsToILR.toLong())
                                        val applyFrom = target.minusDays(28)
                                        Text(
                                            text = "${selectedVisa.yearsToILR}-year route • Target ILR: ${target.format(PROFILE_PREVIEW_FORMATTER)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        Text(
                                            text = "Earliest application (28d prior): ${applyFrom.format(PROFILE_PREVIEW_FORMATTER)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    } else {
                                        Text(
                                            text = "${selectedVisa.yearsToILR}-year qualifying route. Add an arrival date to calculate your target ILR date.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Button(
                onClick = {
                    val cleanName = name.trim()
                    val cleanPassport = passportNumber.trim().ifBlank { null }
                    val cleanNationality = nationality.trim().ifBlank { null }
                    if (cleanName.isNotBlank()) {
                        if (profileId == null) {
                            viewModel.addProfile(cleanName, arrivalDate, cleanPassport, cleanNationality, dob, visaType)
                        } else {
                            viewModel.updateProfile(Profile(profileId, cleanName, arrivalDate, cleanPassport, cleanNationality, dob, visaType))
                        }
                        onBack()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = MaterialTheme.shapes.large,
                enabled = name.isNotBlank()
            ) {
                Text(
                    if (profileId == null) "Save Profile" else "Update Profile",
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

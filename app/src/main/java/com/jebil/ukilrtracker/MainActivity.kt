package com.jebil.ukilrtracker

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.rememberNavController
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.jebil.ukilrtracker.navigation.AppNavGraph
import com.jebil.ukilrtracker.ui.components.LegalDisclaimer
import com.jebil.ukilrtracker.ui.theme.IndefiTheme
import com.jebil.ukilrtracker.viewmodel.ProfileViewModel
import com.jebil.ukilrtracker.viewmodel.TripViewModel
import com.jebil.ukilrtracker.viewmodel.ViewModelFactory
import com.jebil.ukilrtracker.widget.ILRWidget
import com.jebil.ukilrtracker.worker.ComplianceWorker
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setupBackgroundWork()

        val app = application as IndefiApplication
        val preferencesManager = app.preferencesManager
        val eligibilityService = app.eligibilityService

        setContent {
            IndefiTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    var databaseError by remember { mutableStateOf<String?>(null) }
                    val repositories = remember {
                        try {
                            app.getProfileRepository() to app.getTripRepository()
                        } catch (e: Exception) {
                            Log.e("MainActivity", "Database initialization failed", e)
                            databaseError = e.message ?: "Unknown database error"
                            null
                        }
                    }

                    if (databaseError != null) {
                        Box(
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("Critical Error: $databaseError. Please clear app data and restart.")
                        }
                    } else if (repositories != null) {
                        val hasAcceptedDisclaimer by preferencesManager.hasAcceptedDisclaimer.collectAsState(initial = null)
                        var notificationPrompted by rememberSaveable { mutableStateOf(false) }

                        val notificationPermissionLauncher = rememberLauncherForActivityResult(
                            contract = ActivityResultContracts.RequestPermission()
                        ) { /* User decision handled by OS */ }

                        LaunchedEffect(hasAcceptedDisclaimer) {
                            if (hasAcceptedDisclaimer == true &&
                                !notificationPrompted &&
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                            ) {
                                notificationPrompted = true
                                val granted = ContextCompat.checkSelfPermission(
                                    this@MainActivity,
                                    Manifest.permission.POST_NOTIFICATIONS
                                ) == PackageManager.PERMISSION_GRANTED
                                if (!granted) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }
                        }

                        if (hasAcceptedDisclaimer == false) {
                            LegalDisclaimer {
                                lifecycleScope.launch {
                                    preferencesManager.setDisclaimerAccepted()
                                }
                            }
                        }

                        val (profileRepository, tripRepository) = repositories
                        val navController = rememberNavController()
                        val factory = remember {
                            ViewModelFactory(
                                profileRepository = profileRepository,
                                tripRepository = tripRepository,
                                eligibilityService = eligibilityService,
                                preferencesManager = preferencesManager,
                                onDataChanged = { runCatching { ILRWidget().updateAll(applicationContext) } }
                            )
                        }
                        val profileViewModel: ProfileViewModel = viewModel(factory = factory)
                        val tripViewModel: TripViewModel = viewModel(factory = factory)

                        AppNavGraph(
                            navController = navController,
                            profileViewModel = profileViewModel,
                            tripViewModel = tripViewModel
                        )
                    }
                }
            }
        }
    }

    private fun setupBackgroundWork() {
        val workRequest = PeriodicWorkRequestBuilder<ComplianceWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(1, TimeUnit.HOURS)
            .build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "ComplianceCheck",
            ExistingPeriodicWorkPolicy.KEEP,
            workRequest
        )
    }
}

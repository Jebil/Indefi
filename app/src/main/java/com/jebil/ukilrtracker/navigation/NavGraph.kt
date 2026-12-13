package com.jebil.ukilrtracker.navigation

import android.net.Uri
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.jebil.ukilrtracker.ui.screens.AddProfileScreen
import com.jebil.ukilrtracker.ui.screens.AddTripScreen
import com.jebil.ukilrtracker.ui.screens.CameraScreen
import com.jebil.ukilrtracker.ui.screens.MainScreen
import com.jebil.ukilrtracker.ui.screens.ProfileDetailScreen
import com.jebil.ukilrtracker.ui.screens.ReviewScansScreen
import com.jebil.ukilrtracker.viewmodel.ProfileViewModel
import com.jebil.ukilrtracker.viewmodel.TripViewModel
import java.time.LocalDate

sealed class Screen(val route: String) {
    object Main : Screen("main")
    object AddProfile : Screen("add_profile?profileId={profileId}") {
        fun createRoute(profileId: Long? = null) = if (profileId != null) "add_profile?profileId=$profileId" else "add_profile"
    }
    object ProfileDetail : Screen("profile_detail/{profileId}") {
        fun createRoute(profileId: Long) = "profile_detail/$profileId"
    }
    object AddTrip : Screen("add_trip/{profileId}?tripId={tripId}&startDate={startDate}&endDate={endDate}&origin={origin}&destination={destination}&scanType={scanType}") {
        fun createRoute(
            profileId: Long,
            tripId: Long? = null,
            startDate: String? = null,
            endDate: String? = null,
            origin: String? = null,
            destination: String? = null,
            scanType: String? = null,
        ): String {
            var route = "add_trip/$profileId"
            val params = mutableListOf<String>()
            if (tripId != null) params.add("tripId=$tripId")
            if (startDate != null) params.add("startDate=${Uri.encode(startDate)}")
            if (endDate != null) params.add("endDate=${Uri.encode(endDate)}")
            if (origin != null) params.add("origin=${Uri.encode(origin)}")
            if (destination != null) params.add("destination=${Uri.encode(destination)}")
            if (scanType != null) params.add("scanType=${Uri.encode(scanType)}")

            if (params.isNotEmpty()) {
                route += "?" + params.joinToString("&")
            }
            return route
        }
    }
    object Camera : Screen("camera/{profileId}?append={append}") {
        fun createRoute(profileId: Long, append: Boolean = false) = "camera/$profileId?append=$append"
    }
    object ReviewScans : Screen("review_scans/{profileId}") {
        fun createRoute(profileId: Long) = "review_scans/$profileId"
    }
}

@Composable
fun AppNavGraph(
    navController: NavHostController,
    profileViewModel: ProfileViewModel,
    tripViewModel: TripViewModel
) {
    NavHost(
        navController = navController,
        startDestination = Screen.Main.route,
        enterTransition = {
            slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Left, tween(250)) + fadeIn(tween(200))
        },
        exitTransition = {
            slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Left, tween(250)) + fadeOut(tween(150))
        },
        popEnterTransition = {
            slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Right, tween(250)) + fadeIn(tween(200))
        },
        popExitTransition = {
            slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Right, tween(250)) + fadeOut(tween(150))
        }
    ) {
        composable(Screen.Main.route) {
            MainScreen(
                viewModel = profileViewModel,
                tripViewModel = tripViewModel,
                onAddProfileClick = { navController.navigate(Screen.AddProfile.route) },
                onProfileClick = { profileId ->
                    navController.navigate(Screen.ProfileDetail.createRoute(profileId))
                },
                onEditProfileClick = { profileId ->
                    navController.navigate(Screen.AddProfile.createRoute(profileId))
                },
                onScanClick = { profileId ->
                    navController.navigate(Screen.ProfileDetail.createRoute(profileId))
                    navController.navigate(Screen.Camera.createRoute(profileId))
                }
            )
        }

        composable(
            route = Screen.AddProfile.route,
            arguments = listOf(
                navArgument("profileId") {
                    type = NavType.LongType
                    defaultValue = -1L
                }
            )
        ) { backStackEntry ->
            val profileId = backStackEntry.arguments?.getLong("profileId") ?: -1L
            AddProfileScreen(
                viewModel = profileViewModel,
                profileId = if (profileId != -1L) profileId else null,
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.ProfileDetail.route,
            arguments = listOf(navArgument("profileId") { type = NavType.LongType })
        ) { backStackEntry ->
            val profileId = backStackEntry.arguments?.getLong("profileId") ?: return@composable
            ProfileDetailScreen(
                viewModel = tripViewModel,
                profileViewModel = profileViewModel,
                profileId = profileId,
                onBack = { navController.popBackStack() },
                onAddTripClick = { id ->
                    navController.navigate(Screen.AddTrip.createRoute(profileId = id))
                },
                onEditTripClick = { id, tripId ->
                    navController.navigate(Screen.AddTrip.createRoute(profileId = id, tripId = tripId))
                },
                onEditProfileClick = { id ->
                    navController.navigate(Screen.AddProfile.createRoute(id))
                },
                onScanClick = {
                    navController.navigate(Screen.Camera.createRoute(profileId))
                }
            )
        }

        composable(
            route = Screen.AddTrip.route,
            arguments = listOf(
                navArgument("profileId") { type = NavType.LongType },
                navArgument("tripId") {
                    type = NavType.LongType
                    defaultValue = -1L
                },
                navArgument("startDate") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("endDate") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("origin") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("destination") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("scanType") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                }
            )
        ) { backStackEntry ->
            val profileId = backStackEntry.arguments?.getLong("profileId") ?: return@composable
            val tripId = backStackEntry.arguments?.getLong("tripId") ?: -1L
            val startDateStr = backStackEntry.arguments?.getString("startDate")
            val endDateStr = backStackEntry.arguments?.getString("endDate")
            val origin = backStackEntry.arguments?.getString("origin")
            val destination = backStackEntry.arguments?.getString("destination")
            val scanTypeStr = backStackEntry.arguments?.getString("scanType")

            val initialStartDate = startDateStr?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val initialEndDate = endDateStr?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

            AddTripScreen(
                viewModel = tripViewModel,
                profileId = profileId,
                tripId = if (tripId != -1L) tripId else null,
                initialStartDate = initialStartDate,
                initialEndDate = initialEndDate,
                initialOrigin = origin,
                initialDestination = destination,
                scanType = scanTypeStr,
                onBack = { navController.popBackStack() },
                onScanClick = { navController.navigate(Screen.Camera.createRoute(profileId)) }
            )
        }

        composable(
            route = Screen.Camera.route,
            arguments = listOf(
                navArgument("profileId") { type = NavType.LongType },
                navArgument("append") {
                    type = NavType.BoolType
                    defaultValue = false
                }
            )
        ) { backStackEntry ->
            val profileId = backStackEntry.arguments?.getLong("profileId") ?: -1L
            val append = backStackEntry.arguments?.getBoolean("append") ?: false
            LaunchedEffect(profileId) {
                if (profileId != -1L) {
                    tripViewModel.setProfileId(profileId)
                }
            }
            val queuedCount = if (append) {
                tripViewModel.pendingScans.collectAsState().value?.trips?.size ?: 0
            } else {
                0
            }
            val profileArrivalDate = tripViewModel.currentProfile.collectAsState().value?.dateOfArrival

            CameraScreen(
                existingQueuedCount = queuedCount,
                profileArrivalDate = profileArrivalDate,
                onResultDetected = { result ->
                    if (profileId != -1L && result.trips.isNotEmpty()) {
                        if (append) {
                            tripViewModel.appendPendingScans(result)
                            navController.popBackStack()
                        } else {
                            tripViewModel.setPendingScans(result)
                            navController.navigate(Screen.ReviewScans.createRoute(profileId)) {
                                popUpTo(Screen.Camera.route) { inclusive = true }
                            }
                        }
                    } else {
                        navController.popBackStack()
                    }
                },
                onBack = { navController.popBackStack() }
            )
        }

        composable(
            route = Screen.ReviewScans.route,
            arguments = listOf(navArgument("profileId") { type = NavType.LongType })
        ) { backStackEntry ->
            val profileId = backStackEntry.arguments?.getLong("profileId") ?: return@composable
            val scanResult = tripViewModel.pendingScans.collectAsState().value

            ReviewScansScreen(
                viewModel = tripViewModel,
                profileId = profileId,
                initialTrips = scanResult?.trips ?: emptyList(),
                onBack = {
                    tripViewModel.clearPendingScans()
                    navController.popBackStack()
                },
                onScanAnother = {
                    navController.navigate(Screen.Camera.createRoute(profileId, append = true))
                },
                onSaveAll = {
                    tripViewModel.clearPendingScans()
                    if (!navController.popBackStack(Screen.ProfileDetail.route, inclusive = false)) {
                        navController.popBackStack()
                    }
                }
            )
        }
    }
}

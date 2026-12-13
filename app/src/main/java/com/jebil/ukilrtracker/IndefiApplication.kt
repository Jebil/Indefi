package com.jebil.ukilrtracker

import android.app.Application
import com.jebil.ukilrtracker.data.AppDatabase
import com.jebil.ukilrtracker.data.repository.ProfileRepository
import com.jebil.ukilrtracker.data.repository.TripRepository
import com.jebil.ukilrtracker.domain.EligibilityService
import com.jebil.ukilrtracker.domain.ReconciliationService
import com.jebil.ukilrtracker.util.AirportData
import com.jebil.ukilrtracker.util.PreferencesManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class IndefiApplication : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val preferencesManager: PreferencesManager by lazy { PreferencesManager(this) }
    val eligibilityService: EligibilityService by lazy { EligibilityService() }
    val reconciliationService: ReconciliationService by lazy { ReconciliationService() }

    fun getDatabase(): AppDatabase = AppDatabase.getDatabase(this)

    fun getProfileRepository(): ProfileRepository {
        return ProfileRepository(getDatabase().profileDao())
    }

    fun getTripRepository(): TripRepository {
        val db = getDatabase()
        return TripRepository(
            db.absenceDao(),
            db.tripEvidenceDao(),
            db.profileDao(),
            reconciliationService
        )
    }

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            AirportData.loadAirports(applicationContext)
        }
    }
}

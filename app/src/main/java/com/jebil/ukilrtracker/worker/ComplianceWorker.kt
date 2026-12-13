package com.jebil.ukilrtracker.worker

import android.content.Context
import android.util.Log
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.jebil.ukilrtracker.IndefiApplication
import com.jebil.ukilrtracker.data.AppDatabase
import com.jebil.ukilrtracker.data.entity.toTrip
import com.jebil.ukilrtracker.domain.EligibilityService
import com.jebil.ukilrtracker.util.NotificationHelper
import com.jebil.ukilrtracker.widget.ILRWidget
import kotlinx.coroutines.flow.first

class ComplianceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        return try {
            val app = applicationContext as? IndefiApplication
            val db = app?.getDatabase() ?: AppDatabase.getDatabase(applicationContext)
            val profileDao = db.profileDao()
            val absenceDao = db.absenceDao()
            val eligibilityService = app?.eligibilityService ?: EligibilityService()
            val helper = NotificationHelper(applicationContext)

            val profiles = profileDao.getAllProfiles().first()
            profiles.forEach { profile ->
                val absences = absenceDao.getAbsencesForProfile(profile.id).first()
                val trips = absences.map { it.toTrip() }
                val status = eligibilityService.calculateCompliance(trips, profile)

                if (status.isAtRisk) {
                    helper.showComplianceWarning(
                        message = "${profile.name}: ${status.statusMessage}",
                        notificationId = NotificationHelper.NOTIFICATION_ID + profile.id.toInt(),
                    )
                }
            }

            runCatching { ILRWidget().updateAll(applicationContext) }
            Result.success()
        } catch (e: Exception) {
            Log.e("ComplianceWorker", "Compliance check failed", e)
            Result.retry()
        }
    }
}

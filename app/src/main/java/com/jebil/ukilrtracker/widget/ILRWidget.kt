package com.jebil.ukilrtracker.widget

import android.content.Context
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.jebil.ukilrtracker.MainActivity
import com.jebil.ukilrtracker.data.AppDatabase
import com.jebil.ukilrtracker.data.entity.toTrip
import com.jebil.ukilrtracker.domain.EligibilityService
import com.jebil.ukilrtracker.ui.models.formatCountdownHuman
import kotlinx.coroutines.flow.first

class ILRWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val db = AppDatabase.getDatabase(context)
        val profileDao = db.profileDao()
        val absenceDao = db.absenceDao()
        val eligibilityService = EligibilityService()

        val profile = profileDao.getAllProfiles().first().firstOrNull()
        val absences = profile?.let { absenceDao.getAbsencesForProfile(it.id).first() } ?: emptyList()
        val compliance = profile?.let { eligibilityService.calculateCompliance(absences.map { a -> a.toTrip() }, it) }

        provideContent {
            GlanceTheme {
                Column(
                    modifier = GlanceModifier
                        .fillMaxSize()
                        .cornerRadius(16.dp)
                        .background(GlanceTheme.colors.primaryContainer)
                        .padding(12.dp)
                        .clickable(actionStartActivity(android.content.Intent(context, MainActivity::class.java))),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (profile != null && compliance != null) {
                        val isDirectIlr = (profile.visaType?.yearsToILR ?: 5) > 0
                        val countdownText = when {
                            !isDirectIlr -> "N/A"
                            profile.dateOfArrival == null -> "--"
                            else -> formatCountdownHuman(compliance.daysToFiveYears)
                        }

                        Text(
                            text = profile.name,
                            style = TextStyle(
                                fontWeight = FontWeight.Bold,
                                color = GlanceTheme.colors.onPrimaryContainer
                            )
                        )
                        Text(
                            text = countdownText,
                            style = TextStyle(
                                fontWeight = FontWeight.Bold,
                                fontSize = 22.sp,
                                color = GlanceTheme.colors.onPrimaryContainer
                            )
                        )
                        Text(
                            text = if (isDirectIlr) "To ILR" else "No Direct ILR",
                            style = TextStyle(
                                fontSize = 12.sp,
                                color = GlanceTheme.colors.onPrimaryContainer
                            )
                        )

                        Text(
                            text = "Peak: ${compliance.peakAbsencesAny12Months}/180d",
                            style = TextStyle(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (compliance.isAtRisk) GlanceTheme.colors.error else GlanceTheme.colors.onPrimaryContainer
                            ),
                            modifier = GlanceModifier.padding(top = 4.dp)
                        )
                    } else {
                        Text(text = "No Profile Found", style = TextStyle(color = GlanceTheme.colors.onPrimaryContainer))
                    }
                }
            }
        }
    }
}

class ILRWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ILRWidget()
}

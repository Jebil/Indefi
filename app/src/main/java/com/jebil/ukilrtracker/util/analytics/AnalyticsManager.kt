package com.jebil.ukilrtracker.util.analytics

import android.util.Log

/**
 * Lightweight local analytics manager for tracking user behavior and app health.
 * In a real-world app, this would integrate with Firebase or similar.
 */
object AnalyticsManager {
    private const val TAG = "IndefiAnalytics"

    fun logEvent(event: String, params: Map<String, Any>? = null) {
        Log.d(TAG, "EVENT: $event | PARAMS: $params")
        // Implementation could store events locally for later export or troubleshooting
    }

    fun logError(context: String, throwable: Throwable) {
        Log.e(TAG, "ERROR in $context", throwable)
    }

    // Predefined events
    const val EVENT_AI_SCAN_SUCCESS = "ai_scan_success"
    const val EVENT_AI_SCAN_FAILED = "ai_scan_failed"
    const val EVENT_TRIP_CREATED = "trip_created"
    const val EVENT_EXPORT_CSV = "export_csv"
    const val EVENT_EXPORT_PDF = "export_pdf"
    const val EVENT_COMPLIANCE_BREACH = "compliance_breach"
}

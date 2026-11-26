package com.jeltia.app

// ── Data models matching the backend JSON response ───────────────────────────

data class Medicine(
    val name:      String,
    val dose:      String?,
    val frequency: String?,
    val duration:  String?,
    val route:     String?
) {
    /** One-line summary shown as the subtitle in the bottom sheet row. */
    fun toDisplayString(): String {
        val parts = listOfNotNull(dose, frequency, duration, route)
        val details = if (parts.isNotEmpty()) parts.joinToString(" · ") else ""
        return "$name|$details"
    }
}

data class Treatment(
    val name:     String,
    val area:     String?,
    val sessions: String?,
    val notes:    String?
) {
    fun toDisplayString(): String {
        val parts = listOfNotNull(area, sessions, notes)
        val details = if (parts.isNotEmpty()) parts.joinToString(" · ") else ""
        return "$name|$details"
    }
}

data class AnalysisResult(
    val medicines:  List<Medicine>,
    val treatments: List<Treatment>
)

// ── Exception ─────────────────────────────────────────────────────────────────

class AnalysisException(message: String) : Exception(message)

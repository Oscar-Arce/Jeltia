package com.jeltia.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persists analysis results keyed by PDF filename using SharedPreferences.
 * Each user gets their own SharedPreferences file so their data never bleeds
 * into another user's view on a shared device.
 * Values are stored as JSON strings so no extra library is needed.
 */
object AnalysisCache {

    // One prefs file per user: "jeltia_analysis_cache_<userKey>"
    private fun prefsName(userKey: String) =
        "jeltia_analysis_cache_${userKey.replace('/', '_')}"

    private fun prefs(context: Context, userKey: String) =
        context.applicationContext
            .getSharedPreferences(prefsName(userKey), Context.MODE_PRIVATE)

    fun save(context: Context, userKey: String, fileName: String, result: AnalysisResult) {
        val json = JSONObject().apply {
            put("medicines", JSONArray().also { arr ->
                result.medicines.forEach { m ->
                    arr.put(JSONObject().apply {
                        put("name",      m.name)
                        put("dose",      m.dose      ?: JSONObject.NULL)
                        put("frequency", m.frequency ?: JSONObject.NULL)
                        put("duration",  m.duration  ?: JSONObject.NULL)
                        put("route",     m.route     ?: JSONObject.NULL)
                    })
                }
            })
            put("treatments", JSONArray().also { arr ->
                result.treatments.forEach { t ->
                    arr.put(JSONObject().apply {
                        put("name",     t.name)
                        put("area",     t.area     ?: JSONObject.NULL)
                        put("sessions", t.sessions ?: JSONObject.NULL)
                        put("notes",    t.notes    ?: JSONObject.NULL)
                    })
                }
            })
        }
        prefs(context, userKey)
            .edit()
            .putString(fileName, json.toString())
            .apply()
    }

    fun load(context: Context, userKey: String, fileName: String): AnalysisResult? {
        val raw = prefs(context, userKey).getString(fileName, null) ?: return null
        return try {
            val obj = JSONObject(raw)
            val medicines = mutableListOf<Medicine>()
            val medArr = obj.getJSONArray("medicines")
            for (i in 0 until medArr.length()) {
                val m = medArr.getJSONObject(i)
                medicines.add(Medicine(
                    name      = m.getString("name"),
                    dose      = m.optNonNullString("dose"),
                    frequency = m.optNonNullString("frequency"),
                    duration  = m.optNonNullString("duration"),
                    route     = m.optNonNullString("route")
                ))
            }
            val treatments = mutableListOf<Treatment>()
            val treatArr = obj.getJSONArray("treatments")
            for (i in 0 until treatArr.length()) {
                val t = treatArr.getJSONObject(i)
                treatments.add(Treatment(
                    name     = t.getString("name"),
                    area     = t.optNonNullString("area"),
                    sessions = t.optNonNullString("sessions"),
                    notes    = t.optNonNullString("notes")
                ))
            }
            AnalysisResult(medicines, treatments)
        } catch (e: Exception) {
            null
        }
    }

    fun has(context: Context, userKey: String, fileName: String): Boolean =
        prefs(context, userKey).contains(fileName)

    fun remove(context: Context, userKey: String, fileName: String) {
        prefs(context, userKey).edit().remove(fileName).apply()
    }

    // JSONObject.optString(key, "") returns the literal string "null" for JSON null.
    // This helper returns null instead, and also treats blank strings as null.
    private fun JSONObject.optNonNullString(key: String): String? =
        if (isNull(key)) null else optString(key, "").takeIf { it.isNotBlank() }
}

package com.jeltia.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persists analysis results keyed by PDF filename using SharedPreferences.
 * Values are stored as JSON strings so no extra library is needed.
 */
object AnalysisCache {

    private const val PREFS_NAME = "jeltia_analysis_cache"

    fun save(context: Context, fileName: String, result: AnalysisResult) {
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
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(fileName, json.toString())
            .apply()
    }

    fun load(context: Context, fileName: String): AnalysisResult? {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(fileName, null) ?: return null
        return try {
            val obj = JSONObject(raw)
            val medicines = mutableListOf<Medicine>()
            val medArr = obj.getJSONArray("medicines")
            for (i in 0 until medArr.length()) {
                val m = medArr.getJSONObject(i)
                medicines.add(Medicine(
                    name      = m.getString("name"),
                    dose      = m.optString("dose").takeIf      { it.isNotEmpty() },
                    frequency = m.optString("frequency").takeIf { it.isNotEmpty() },
                    duration  = m.optString("duration").takeIf  { it.isNotEmpty() },
                    route     = m.optString("route").takeIf     { it.isNotEmpty() }
                ))
            }
            val treatments = mutableListOf<Treatment>()
            val treatArr = obj.getJSONArray("treatments")
            for (i in 0 until treatArr.length()) {
                val t = treatArr.getJSONObject(i)
                treatments.add(Treatment(
                    name     = t.getString("name"),
                    area     = t.optString("area").takeIf     { it.isNotEmpty() },
                    sessions = t.optString("sessions").takeIf { it.isNotEmpty() },
                    notes    = t.optString("notes").takeIf    { it.isNotEmpty() }
                ))
            }
            AnalysisResult(medicines, treatments)
        } catch (e: Exception) {
            null
        }
    }

    fun has(context: Context, fileName: String): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .contains(fileName)

    fun remove(context: Context, fileName: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(fileName)
            .apply()
    }
}

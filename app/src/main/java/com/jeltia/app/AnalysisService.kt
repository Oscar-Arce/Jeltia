package com.jeltia.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Sends a PDF file to the Jeltia backend and returns the extracted
 * medicines and treatments as an AnalysisResult.
 *
 * All network I/O runs on Dispatchers.IO — never call this on the main thread.
 */
object AnalysisService {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)   // watsonx extraction can take ~60s
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Analyze a local PDF file.
     * @throws AnalysisException on any HTTP or parse error.
     */
    suspend fun analyze(file: File): AnalysisResult = withContext(Dispatchers.IO) {
        val requestBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "pdf",
                file.name,
                file.asRequestBody("application/pdf".toMediaType())
            )
            .build()

        val request = Request.Builder()
            .url("${BuildConfig.BACKEND_URL}/analyze-pdf")
            .addHeader("X-App-Token", BuildConfig.APP_SECRET_KEY)
            .post(requestBody)
            .build()

        val response = try {
            client.newCall(request).execute()
        } catch (e: Exception) {
            throw AnalysisException("No se pudo conectar con el servidor: ${e.message}")
        }

        response.use { resp ->
            val body = resp.body?.string() ?: ""

            if (!resp.isSuccessful) {
                val errorMsg = try {
                    JSONObject(body).optString("error", "Error desconocido")
                } catch (_: Exception) {
                    "El servidor respondió con HTTP ${resp.code}"
                }
                throw AnalysisException(errorMsg)
            }

            try {
                parseResult(body)
            } catch (e: Exception) {
                throw AnalysisException("No se pudo leer el resultado del análisis: ${e.message}")
            }
        }
    }

    private fun parseResult(json: String): AnalysisResult {
        val root = JSONObject(json)

        val medicines = buildList {
            val arr = root.optJSONArray("medicines") ?: return@buildList
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                add(Medicine(
                    name      = obj.optString("name",      "Desconocido"),
                    dose      = obj.optString("dose",      "").takeIf { it.isNotBlank() },
                    frequency = obj.optString("frequency", "").takeIf { it.isNotBlank() },
                    duration  = obj.optString("duration",  "").takeIf { it.isNotBlank() },
                    route     = obj.optString("route",     "").takeIf { it.isNotBlank() }
                ))
            }
        }

        val treatments = buildList {
            val arr = root.optJSONArray("treatments") ?: return@buildList
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                add(Treatment(
                    name     = obj.optString("name",     "Desconocido"),
                    area     = obj.optString("area",     "").takeIf { it.isNotBlank() },
                    sessions = obj.optString("sessions", "").takeIf { it.isNotBlank() },
                    notes    = obj.optString("notes",    "").takeIf { it.isNotBlank() }
                ))
            }
        }

        return AnalysisResult(medicines = medicines, treatments = treatments)
    }
}

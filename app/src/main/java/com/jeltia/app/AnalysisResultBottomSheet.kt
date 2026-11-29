package com.jeltia.app

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AnalysisResultBottomSheet : BottomSheetDialogFragment() {

    companion object {
        private const val ARG_MEDICINES  = "medicines"
        private const val ARG_TREATMENTS = "treatments"

        fun newInstance(result: AnalysisResult): AnalysisResultBottomSheet {
            val sheet = AnalysisResultBottomSheet()
            sheet.arguments = Bundle().apply {
                putStringArrayList(ARG_MEDICINES,  ArrayList(result.medicines.map  { it.toDisplayString() }))
                putStringArrayList(ARG_TREATMENTS, ArrayList(result.treatments.map { it.toDisplayString() }))
            }
            return sheet
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.bottom_sheet_analysis, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val medicines  = arguments?.getStringArrayList(ARG_MEDICINES)  ?: emptyList<String>()
        val treatments = arguments?.getStringArrayList(ARG_TREATMENTS) ?: emptyList<String>()

        // ── Medicines ─────────────────────────────────────────────────────────
        val recyclerMedicines = view.findViewById<RecyclerView>(R.id.recyclerMedicines)
        val tvNoMedicines     = view.findViewById<TextView>(R.id.tvNoMedicines)

        if (medicines.isEmpty()) {
            recyclerMedicines.visibility = View.GONE
            tvNoMedicines.visibility     = View.VISIBLE
        } else {
            tvNoMedicines.visibility     = View.GONE
            recyclerMedicines.visibility = View.VISIBLE
            recyclerMedicines.layoutManager = LinearLayoutManager(requireContext())
            recyclerMedicines.adapter = AnalysisItemAdapter(
                medicines.map { line ->
                    val parts = line.split("|", limit = 2)
                    AnalysisItemAdapter.AnalysisItem(
                        name    = parts.getOrElse(0) { line }.trim(),
                        details = parts.getOrElse(1) { "" }.trim()
                    )
                }
            )
        }

        // ── Treatments ────────────────────────────────────────────────────────
        val recyclerTreatments = view.findViewById<RecyclerView>(R.id.recyclerTreatments)
        val tvNoTreatments     = view.findViewById<TextView>(R.id.tvNoTreatments)

        if (treatments.isEmpty()) {
            recyclerTreatments.visibility = View.GONE
            tvNoTreatments.visibility     = View.VISIBLE
        } else {
            tvNoTreatments.visibility     = View.GONE
            recyclerTreatments.visibility = View.VISIBLE
            recyclerTreatments.layoutManager = LinearLayoutManager(requireContext())
            recyclerTreatments.adapter = AnalysisItemAdapter(
                treatments.map { line ->
                    val parts = line.split("|", limit = 2)
                    AnalysisItemAdapter.AnalysisItem(
                        name    = parts.getOrElse(0) { line }.trim(),
                        details = parts.getOrElse(1) { "" }.trim()
                    )
                }
            )
        }

        // ── QR Code button ────────────────────────────────────────────────────
        view.findViewById<MaterialButton>(R.id.btnGenerateQr).setOnClickListener {
            showQrDialog(medicines, treatments)
        }
    }

    // ── QR helpers ────────────────────────────────────────────────────────────

    private fun showQrDialog(medicines: List<String>, treatments: List<String>) {
        val text = buildQrText(medicines, treatments)
        lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.Default) { generateQrBitmap(text, 600) }
                ?: return@launch

            val dialogView = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_qr_code, null)
            dialogView.findViewById<ImageView>(R.id.ivQrCode).setImageBitmap(bitmap)

            AlertDialog.Builder(requireContext())
                .setTitle(getString(R.string.qr_dialog_title))
                .setView(dialogView)
                .setPositiveButton(getString(R.string.qr_dialog_close), null)
                .show()
        }
    }

    private fun buildQrText(medicines: List<String>, treatments: List<String>): String {
        val sb = StringBuilder()
        sb.appendLine("=== ANÁLISIS JELTIA ===")
        sb.appendLine()
        if (medicines.isNotEmpty()) {
            sb.appendLine("MEDICAMENTOS:")
            medicines.forEach { line ->
                val parts = line.split("|", limit = 2)
                val name    = parts.getOrElse(0) { line }.trim()
                val details = parts.getOrElse(1) { "" }.trim()
                sb.append("  - $name")
                if (details.isNotEmpty()) sb.append(": $details")
                sb.appendLine()
            }
            sb.appendLine()
        }
        if (treatments.isNotEmpty()) {
            sb.appendLine("TRATAMIENTOS:")
            treatments.forEach { line ->
                val parts = line.split("|", limit = 2)
                val name    = parts.getOrElse(0) { line }.trim()
                val details = parts.getOrElse(1) { "" }.trim()
                sb.append("  - $name")
                if (details.isNotEmpty()) sb.append(": $details")
                sb.appendLine()
            }
        }
        return sb.toString().trim()
    }

    private fun generateQrBitmap(text: String, size: Int): Bitmap? {
        return try {
            val hints = mapOf(EncodeHintType.MARGIN to 1)
            val bits = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
            val pixels = IntArray(size * size) { i ->
                if (bits[i % size, i / size]) Color.BLACK else Color.WHITE
            }
            Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565).also { bmp ->
                bmp.setPixels(pixels, 0, size, 0, 0, size, size)
            }
        } catch (e: Exception) {
            null
        }
    }
}

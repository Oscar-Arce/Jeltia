package com.jeltia.app

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

class AnalysisResultBottomSheet : BottomSheetDialogFragment() {

    companion object {
        private const val ARG_MEDICINES  = "medicines"
        private const val ARG_TREATMENTS = "treatments"

        /**
         * Create a new instance with the analysis result.
         * Medicines and treatments are passed as ArrayList<String> of formatted lines.
         */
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

        // ── Medicines ─────────────────────────────────────────────────────
        val recyclerMedicines  = view.findViewById<RecyclerView>(R.id.recyclerMedicines)
        val tvNoMedicines      = view.findViewById<TextView>(R.id.tvNoMedicines)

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

        // ── Treatments ────────────────────────────────────────────────────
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
    }
}

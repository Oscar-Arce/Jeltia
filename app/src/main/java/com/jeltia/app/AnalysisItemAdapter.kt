package com.jeltia.app

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/**
 * Generic adapter for analysis result rows.
 * Each item has a bold name and an optional details subtitle.
 */
class AnalysisItemAdapter(
    private val items: List<AnalysisItem>
) : RecyclerView.Adapter<AnalysisItemAdapter.ViewHolder>() {

    data class AnalysisItem(val name: String, val details: String)

    inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvName:    TextView = view.findViewById(R.id.tvAnalysisItemName)
        val tvDetails: TextView = view.findViewById(R.id.tvAnalysisItemDetails)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.analysis_item, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        holder.tvName.text = item.name
        if (item.details.isNotBlank()) {
            holder.tvDetails.visibility = View.VISIBLE
            holder.tvDetails.text = item.details
        } else {
            holder.tvDetails.visibility = View.GONE
        }
    }

    override fun getItemCount(): Int = items.size
}

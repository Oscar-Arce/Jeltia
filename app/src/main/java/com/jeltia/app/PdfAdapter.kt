package com.jeltia.app

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import java.io.File
import java.util.Date

class PdfAdapter(
    private val items:      MutableList<File>,
    private val onOpen:     (File) -> Unit,
    private val onDelete:   ((File) -> Unit)?        = null,
    private val onAnalyze:  ((File) -> Unit)?        = null,
    private val onShowQr:   ((File) -> Unit)?        = null,
    private val isAnalyzed: ((File) -> Boolean)?     = null,
    newFileName: String?                             = null
) : RecyclerView.Adapter<PdfAdapter.ViewHolder>() {

    /** Filename (not path) of the most-recently imported PDF. Shown with a NEW badge. */
    private var newFile: String? = newFileName

    /** Call after the user opens the new file to dismiss the badge. */
    fun clearNewBadge() {
        val prev = newFile ?: return
        newFile = null
        val idx = items.indexOfFirst { it.name == prev }
        if (idx >= 0) notifyItemChanged(idx)
    }

    /** Positions currently being analyzed — their Analyze button is disabled. */
    private val analyzingPositions = mutableSetOf<Int>()

    fun setAnalyzing(position: Int, analyzing: Boolean) {
        if (analyzing) analyzingPositions.add(position) else analyzingPositions.remove(position)
        notifyItemChanged(position)
    }

    inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvName:     TextView       = view.findViewById(R.id.tvPdfName)
        val tvMeta:     TextView       = view.findViewById(R.id.tvPdfMeta)
        val tvNewBadge: TextView       = view.findViewById(R.id.tvNewBadge)
        val ivDelete:   ImageView      = view.findViewById(R.id.ivDelete)
        val btnAnalyze: MaterialButton = view.findViewById(R.id.btnAnalyze)
        val btnShowQr:  MaterialButton = view.findViewById(R.id.btnShowQr)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.pdf_item, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val file = items[position]
        holder.tvName.text = file.nameWithoutExtension
        holder.tvMeta.text = "${humanReadableSize(file.length())}  ·  ${formatDate(file.lastModified())}"

        // NEW badge
        holder.tvNewBadge.visibility =
            if (file.name == newFile) View.VISIBLE else View.GONE

        holder.itemView.setOnClickListener {
            clearNewBadge()
            onOpen(file)
        }

        // Delete button
        if (onDelete != null) {
            holder.ivDelete.visibility = View.VISIBLE
            holder.ivDelete.setOnClickListener { onDelete.invoke(file) }
        } else {
            holder.ivDelete.visibility = View.GONE
        }

        // Analyze button
        if (onAnalyze != null) {
            holder.btnAnalyze.visibility = View.VISIBLE
            holder.btnAnalyze.isEnabled  = position !in analyzingPositions
            holder.btnAnalyze.setOnClickListener { onAnalyze.invoke(file) }
        } else {
            holder.btnAnalyze.visibility = View.GONE
        }

        // QR button — visible only when this PDF has a cached analysis result
        val analyzed = isAnalyzed?.invoke(file) == true
        if (onShowQr != null && analyzed) {
            holder.btnShowQr.visibility = View.VISIBLE
            holder.btnShowQr.setOnClickListener { onShowQr.invoke(file) }
        } else {
            holder.btnShowQr.visibility = View.GONE
        }
    }

    override fun getItemCount(): Int = items.size

    // ── Formatting helpers ────────────────────────────────────────────────────

    companion object {
        private val DATE_FORMAT = java.text.SimpleDateFormat("MMM d, yyyy", java.util.Locale.getDefault())
    }

    private fun humanReadableSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        var value = bytes.toDouble()
        val units = "KMGTPE"
        var unitIndex = 0
        while (value >= 1024.0 && unitIndex < units.length - 1) {
            value /= 1024.0
            unitIndex++
        }
        return "%.1f %cB".format(value, units[unitIndex])
    }

    private fun formatDate(millis: Long): String = DATE_FORMAT.format(Date(millis))
}

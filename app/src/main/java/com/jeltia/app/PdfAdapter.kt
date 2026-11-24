package com.jeltia.app

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.text.CharacterIterator
import java.text.StringCharacterIterator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PdfAdapter(
    private val items: List<File>,
    private val onOpen: (File) -> Unit,
    private val onDelete: ((File) -> Unit)? = null   // null = hide delete button
) : RecyclerView.Adapter<PdfAdapter.ViewHolder>() {

    inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvName: TextView   = view.findViewById(R.id.tvPdfName)
        val tvMeta: TextView   = view.findViewById(R.id.tvPdfMeta)
        val ivDelete: ImageView = view.findViewById(R.id.ivDelete)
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
        holder.itemView.setOnClickListener { onOpen(file) }
        if (onDelete != null) {
            holder.ivDelete.visibility = View.VISIBLE
            holder.ivDelete.setOnClickListener { onDelete.invoke(file) }
        } else {
            holder.ivDelete.visibility = View.GONE
        }
    }

    override fun getItemCount(): Int = items.size

    // ── Formatting helpers ────────────────────────────────────────────────

    private fun humanReadableSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        var value = bytes.toDouble()
        val ci: CharacterIterator = StringCharacterIterator("KMGTPE")
        while (value >= 1024.0) {
            value /= 1024.0
            ci.next()
        }
        return "%.1f %cB".format(value, ci.current())
    }

    private fun formatDate(millis: Long): String {
        val sdf = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
        return sdf.format(Date(millis))
    }
}

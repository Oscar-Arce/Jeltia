package com.jeltia.app

import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import java.io.File
import java.io.FileOutputStream

class PdfScanActivity : AppCompatActivity() {

    private lateinit var btnSelectPdf: MaterialButton
    private lateinit var tvStatus: TextView

    private val pickPdf = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@registerForActivityResult
        var importedCount = 0
        for (uri in uris) {
            val name = resolveFileName(uri)
            val destDir = File(filesDir, "pdfs").also { if (!it.exists()) it.mkdirs() }
            val dest = File(destDir, name)
            if (dest.exists()) continue          // already in library
            try {
                contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { output -> input.copyTo(output) }
                }
                importedCount++
            } catch (e: Exception) {
                Snackbar.make(btnSelectPdf,
                    getString(R.string.pdf_import_error),
                    Snackbar.LENGTH_SHORT).show()
            }
        }
        if (importedCount > 0) {
            val msg = if (importedCount == 1)
                getString(R.string.pdf_imported_one)
            else
                getString(R.string.pdf_imported_many, importedCount)
            tvStatus.text = msg
            tvStatus.visibility = View.VISIBLE
            Snackbar.make(btnSelectPdf, msg, Snackbar.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pdf_scan)

        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { finish() }

        btnSelectPdf = findViewById(R.id.btnSelectPdf)
        tvStatus     = findViewById(R.id.tvScanStatus)

        btnSelectPdf.setOnClickListener {
            tvStatus.visibility = View.GONE
            pickPdf.launch(arrayOf("application/pdf", "application/octet-stream", "*/*"))
        }
    }

    private fun resolveFileName(uri: Uri): String {
        var name: String? = null
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (cursor.moveToFirst() && idx >= 0) name = cursor.getString(idx)
        }
        val resolved = name?.takeIf { it.isNotBlank() } ?: "document_${System.currentTimeMillis()}"
        return if (resolved.endsWith(".pdf", ignoreCase = true)) resolved else "$resolved.pdf"
    }
}

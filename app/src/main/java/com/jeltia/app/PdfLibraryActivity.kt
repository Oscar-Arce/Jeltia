package com.jeltia.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

class PdfLibraryActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_NEW_FILE = "extra_new_file"
    }

    private lateinit var recyclerView: RecyclerView
    private lateinit var tvEmpty: TextView
    private lateinit var fabAddPdf: FloatingActionButton

    private lateinit var adapter: PdfAdapter
    private val pdfList = mutableListOf<File>()

    private val pickPdf = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@registerForActivityResult
        var importedCount = 0
        for (uri in uris) {
            val name = resolveFileName(uri)
            if (pdfList.any { it.name == name }) continue
            val copied = copyPdfToAppStorage(uri, name)
            if (copied != null) {
                pdfList.add(0, copied)
                adapter.notifyItemInserted(0)
                importedCount++
            }
        }
        if (importedCount > 0) {
            updateEmptyState()
            val msg = if (importedCount == 1)
                getString(R.string.pdf_imported_one)
            else
                getString(R.string.pdf_imported_many, importedCount)
            Snackbar.make(fabAddPdf, msg, Snackbar.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pdf_library)

        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { finish() }

        recyclerView = findViewById(R.id.recyclerViewPdfs)
        tvEmpty      = findViewById(R.id.tvEmpty)
        fabAddPdf    = findViewById(R.id.fabAddPdf)

        loadSavedPdfs()

        val newFileName = intent.getStringExtra(EXTRA_NEW_FILE)

        adapter = PdfAdapter(
            items       = pdfList,
            onOpen      = { file -> openPdf(file) },
            onDelete    = { file -> deletePdf(file) },
            onAnalyze   = { file -> analyzePdf(file) },
            onShowQr    = { file -> showQrForFile(file) },
            isAnalyzed  = { file -> AnalysisCache.has(this, file.name) },
            newFileName = newFileName
        )
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter

        updateEmptyState()

        fabAddPdf.setOnClickListener {
            pickPdf.launch(arrayOf("application/pdf", "application/octet-stream", "*/*"))
        }
    }

    // ── Analysis ──────────────────────────────────────────────────────────────

    private fun analyzePdf(file: File) {
        val position = pdfList.indexOf(file)
        if (position < 0) return

        adapter.setAnalyzing(position, true)

        val snackbar = Snackbar.make(fabAddPdf, getString(R.string.analysis_analyzing), Snackbar.LENGTH_INDEFINITE)
        snackbar.show()

        lifecycleScope.launch {
            try {
                val result = AnalysisService.analyze(file)
                AnalysisCache.save(this@PdfLibraryActivity, file.name, result)
                snackbar.dismiss()
                adapter.notifyItemChanged(position) // refresh QR button visibility
                AnalysisResultBottomSheet.newInstance(result)
                    .show(supportFragmentManager, "analysis_result")
            } catch (e: AnalysisException) {
                snackbar.dismiss()
                Snackbar.make(fabAddPdf, e.message ?: getString(R.string.analysis_error), Snackbar.LENGTH_LONG).show()
            } finally {
                adapter.setAnalyzing(position, false)
            }
        }
    }

    private fun showQrForFile(file: File) {
        val result = AnalysisCache.load(this, file.name) ?: return
        AnalysisResultBottomSheet.newInstance(result)
            .show(supportFragmentManager, "qr_result")
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun pdfDir(): File {
        val dir = File(filesDir, "pdfs")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun loadSavedPdfs() {
        pdfList.clear()
        pdfDir().listFiles { f -> f.extension.equals("pdf", ignoreCase = true)
        }?.sortedByDescending { it.lastModified() }
            ?.let { pdfList.addAll(it) }
    }

    private fun copyPdfToAppStorage(uri: Uri, name: String): File? {
        return try {
            val dest = File(pdfDir(), name)
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output -> input.copyTo(output) }
            }
            dest
        } catch (e: Exception) {
            Snackbar.make(fabAddPdf,
                getString(R.string.pdf_import_error),
                Snackbar.LENGTH_SHORT).show()
            null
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

    private fun deletePdf(file: File) {
        AnalysisCache.remove(this, file.name)
        file.delete()
        val idx = pdfList.indexOf(file)
        if (idx >= 0) {
            pdfList.removeAt(idx)
            adapter.notifyItemRemoved(idx)
        }
        updateEmptyState()
        Snackbar.make(fabAddPdf,
            getString(R.string.pdf_deleted),
            Snackbar.LENGTH_SHORT).show()
    }

    private fun openPdf(file: File) {
        val uri = androidx.core.content.FileProvider.getUriForFile(
            this, "${packageName}.provider", file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/pdf")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.pdf_open_with)))
    }

    private fun updateEmptyState() {
        tvEmpty.visibility      = if (pdfList.isEmpty()) View.VISIBLE else View.GONE
        recyclerView.visibility = if (pdfList.isEmpty()) View.GONE   else View.VISIBLE
    }
}

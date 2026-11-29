package com.jeltia.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

class PdfLibraryActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_NEW_FILE   = "extra_new_file"
        const val EXTRA_USER_KEY   = "extra_user_key"
    }

    private val viewModel: PdfLibraryViewModel by viewModels()

    private lateinit var recyclerView: RecyclerView
    private lateinit var tvEmpty: TextView
    private lateinit var fabAddPdf: FloatingActionButton

    private lateinit var adapter: PdfAdapter
    private val pdfList = mutableListOf<File>()

    /** Composite key "orgName/userNumber" scoping storage to this user. */
    private var userKey: String = ""

    private var analyzingSnackbar: Snackbar? = null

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

        userKey = intent.getStringExtra(EXTRA_USER_KEY) ?: ""

        loadSavedPdfs()

        val newFileName = intent.getStringExtra(EXTRA_NEW_FILE)

        adapter = PdfAdapter(
            items       = pdfList,
            onOpen      = { file -> openPdf(file) },
            onDelete    = { file -> deletePdf(file) },
            onAnalyze   = { file -> analyzePdf(file) },
            onShowQr    = { file -> showQrForFile(file) },
            isAnalyzed  = { file -> AnalysisCache.has(this, userKey, file.name) },
            newFileName = newFileName
        )
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter

        updateEmptyState()

        fabAddPdf.setOnClickListener {
            pickPdf.launch(arrayOf("application/pdf", "application/octet-stream", "*/*"))
        }

        // Observe analysis state safely — only while the Activity is STARTED.
        // This prevents BottomSheet.show() from being called after onSaveInstanceState,
        // and also survives screen rotation (ViewModel is retained).
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.analysisState.collect { state ->
                    when (state) {
                        is PdfLibraryViewModel.AnalysisState.Idle -> Unit

                        is PdfLibraryViewModel.AnalysisState.Analyzing -> {
                            adapter.setAnalyzing(state.position, true)
                            if (analyzingSnackbar == null) {
                                analyzingSnackbar = Snackbar.make(
                                    fabAddPdf,
                                    getString(R.string.analysis_analyzing),
                                    Snackbar.LENGTH_INDEFINITE
                                ).also { it.show() }
                            }
                        }

                        is PdfLibraryViewModel.AnalysisState.Success -> {
                            AnalysisCache.save(this@PdfLibraryActivity, userKey, state.file.name, state.result)
                            analyzingSnackbar?.dismiss()
                            analyzingSnackbar = null
                            adapter.setAnalyzing(state.position, false)
                            adapter.notifyItemChanged(state.position)
                            AnalysisResultBottomSheet.newInstance(state.result)
                                .show(supportFragmentManager, "analysis_result")
                            viewModel.resetState()
                        }

                        is PdfLibraryViewModel.AnalysisState.Error -> {
                            analyzingSnackbar?.dismiss()
                            analyzingSnackbar = null
                            adapter.setAnalyzing(state.position, false)
                            Snackbar.make(
                                fabAddPdf,
                                state.message,
                                Snackbar.LENGTH_LONG
                            ).show()
                            viewModel.resetState()
                        }
                    }
                }
            }
        }
    }

    // ── Analysis ──────────────────────────────────────────────────────────────

    private fun analyzePdf(file: File) {
        val position = pdfList.indexOf(file)
        if (position < 0) return
        viewModel.analyze(file, position)
    }

    private fun showQrForFile(file: File) {
        val result = AnalysisCache.load(this, userKey, file.name) ?: return
        AnalysisResultBottomSheet.newInstance(result)
            .show(supportFragmentManager, "qr_result")
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun pdfDir(): File {
        // Scoped to the current user so different users never share PDF files.
        val dir = File(filesDir, "pdfs/$userKey")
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
        AnalysisCache.remove(this, userKey, file.name)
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

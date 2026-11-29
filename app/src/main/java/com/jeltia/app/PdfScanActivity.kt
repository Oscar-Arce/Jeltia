package com.jeltia.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import java.io.File
import java.io.FileOutputStream

class PdfScanActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_USER_KEY = "extra_user_key"
    }

    private lateinit var btnSelectPdf:   MaterialButton
    private lateinit var btnScanCamera:  MaterialButton
    private lateinit var tvStatus:       TextView

    /** Composite key "orgName/userNumber" scoping storage to this user. */
    private var userKey: String = ""

    /** Temporary file that TakePicture writes the full-resolution image into. */
    private var cameraImageFile: File? = null

    // ── File picker ───────────────────────────────────────────────────────────

    private val pickPdf = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@registerForActivityResult
        var importedCount = 0
        var lastImportedName: String? = null
        for (uri in uris) {
            val name = resolveFileName(uri)
            val destDir = pdfDir()
            val dest = File(destDir, name)
            if (dest.exists()) continue
            try {
                contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { output -> input.copyTo(output) }
                }
                importedCount++
                lastImportedName = name
            } catch (e: Exception) {
                showError(getString(R.string.pdf_import_error))
            }
        }
        showImportResult(importedCount, lastImportedName)
    }

    // ── Camera capture ────────────────────────────────────────────────────────

    private val takePicture = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        if (!success) return@registerForActivityResult
        val imgFile = cameraImageFile ?: return@registerForActivityResult
        try {
            val bitmap = BitmapFactory.decodeFile(imgFile.absolutePath)
                ?: throw IllegalStateException("Could not decode captured image")
            val pdfFile = uniquePdfFile("scan")
            imageToPdf(bitmap, pdfFile)
            bitmap.recycle()
            showImportResult(1, pdfFile.name)
        } catch (e: Exception) {
            showError(getString(R.string.scan_camera_error))
        } finally {
            imgFile.delete()
            cameraImageFile = null
        }
    }

    // ── Permission request ────────────────────────────────────────────────────

    private val requestCameraPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted: Boolean ->
        if (granted) launchCamera()
        else Snackbar.make(btnScanCamera,
            getString(R.string.scan_camera_permission_denied),
            Snackbar.LENGTH_LONG).show()
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pdf_scan)
        userKey = intent.getStringExtra(EXTRA_USER_KEY) ?: ""

        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { finish() }

        btnSelectPdf  = findViewById(R.id.btnSelectPdf)
        btnScanCamera = findViewById(R.id.btnScanCamera)
        tvStatus      = findViewById(R.id.tvScanStatus)

        btnSelectPdf.setOnClickListener {
            tvStatus.visibility = View.GONE
            pickPdf.launch(arrayOf("application/pdf", "application/octet-stream", "*/*"))
        }

        btnScanCamera.setOnClickListener {
            tvStatus.visibility = View.GONE
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
                launchCamera()
            } else {
                requestCameraPermission.launch(Manifest.permission.CAMERA)
            }
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun launchCamera() {
        val tmpFile = File(cacheDir, "camera_capture_${System.currentTimeMillis()}.jpg")
        cameraImageFile = tmpFile
        val uri = FileProvider.getUriForFile(this, "${packageName}.provider", tmpFile)
        takePicture.launch(uri)
    }

    /** Renders [bitmap] into a single-page A4-proportioned PDF and saves it to [dest]. */
    private fun imageToPdf(bitmap: Bitmap, dest: File) {
        // A4 at 72 dpi: 595 × 842 pt
        val pageWidth  = 595
        val pageHeight = 842

        val doc  = PdfDocument()
        val info = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create()
        val page = doc.startPage(info)

        val canvas = page.canvas
        val paint  = Paint(Paint.ANTI_ALIAS_FLAG)

        // Scale bitmap to fit the page while keeping aspect ratio
        val scale = minOf(
            pageWidth.toFloat()  / bitmap.width,
            pageHeight.toFloat() / bitmap.height
        )
        val drawW = (bitmap.width  * scale).toInt()
        val drawH = (bitmap.height * scale).toInt()
        val left  = (pageWidth  - drawW) / 2f
        val top   = (pageHeight - drawH) / 2f

        val scaled = Bitmap.createScaledBitmap(bitmap, drawW, drawH, true)
        canvas.drawBitmap(scaled, left, top, paint)
        scaled.recycle()

        doc.finishPage(page)
        FileOutputStream(dest).use { doc.writeTo(it) }
        doc.close()
    }

    private fun uniquePdfFile(prefix: String): File {
        val dir  = pdfDir()
        var name = "${prefix}_${System.currentTimeMillis()}.pdf"
        var dest = File(dir, name)
        var n    = 1
        while (dest.exists()) {
            name = "${prefix}_${System.currentTimeMillis()}_${n++}.pdf"
            dest = File(dir, name)
        }
        return dest
    }

    private fun pdfDir(): File =
        File(filesDir, "pdfs/$userKey").also { if (!it.exists()) it.mkdirs() }

    private fun showImportResult(count: Int, lastFileName: String? = null) {
        if (count <= 0) return
        val intent = Intent(this, PdfLibraryActivity::class.java).apply {
            putExtra(PdfLibraryActivity.EXTRA_USER_KEY, userKey)
            if (lastFileName != null)
                putExtra(PdfLibraryActivity.EXTRA_NEW_FILE, lastFileName)
        }
        startActivity(intent)
        finish()
    }

    private fun showError(msg: String) {
        Snackbar.make(btnSelectPdf, msg, Snackbar.LENGTH_SHORT).show()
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

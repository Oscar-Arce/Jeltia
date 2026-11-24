package com.jeltia.app

import android.net.Uri
import android.os.Bundle
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

class UserSettingsActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_USER_NUMBER = "extra_user_number"
    }

    private lateinit var ivProfilePhoto: ImageView
    private lateinit var fabChangePhoto: FloatingActionButton
    private lateinit var tilDisplayName: TextInputLayout
    private lateinit var etDisplayName: TextInputEditText
    private lateinit var etUserNumber: TextInputEditText
    private lateinit var btnSave: MaterialButton

    // Launcher for picking an image from the gallery
    private val pickImage = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            ivProfilePhoto.setImageURI(it)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_user_settings)

        // Toolbar back navigation
        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { finish() }

        ivProfilePhoto  = findViewById(R.id.ivProfilePhoto)
        fabChangePhoto  = findViewById(R.id.fabChangePhoto)
        tilDisplayName  = findViewById(R.id.tilDisplayName)
        etDisplayName   = findViewById(R.id.etDisplayName)
        etUserNumber    = findViewById(R.id.etUserNumber)
        btnSave         = findViewById(R.id.btnSaveSettings)

        // Populate read-only user number passed from MainActivity
        val userNumber = intent.getStringExtra(EXTRA_USER_NUMBER) ?: ""
        etUserNumber.setText(userNumber)

        // Photo picker
        fabChangePhoto.setOnClickListener {
            pickImage.launch("image/*")
        }
        ivProfilePhoto.setOnClickListener {
            pickImage.launch("image/*")
        }

        // Save — no backend yet, just validate name and confirm
        btnSave.setOnClickListener {
            val name = etDisplayName.text?.toString()?.trim() ?: ""
            if (name.isEmpty()) {
                tilDisplayName.error = getString(R.string.settings_error_name_empty)
                return@setOnClickListener
            }
            tilDisplayName.error = null
            Snackbar.make(
                btnSave,
                getString(R.string.settings_saved_ok),
                Snackbar.LENGTH_SHORT
            ).show()
        }
    }
}

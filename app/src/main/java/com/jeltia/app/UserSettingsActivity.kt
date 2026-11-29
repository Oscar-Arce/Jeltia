package com.jeltia.app

import android.net.Uri
import android.os.Bundle
import android.widget.ImageView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class UserSettingsActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_USER_NUMBER = "extra_user_number"
        const val EXTRA_ORG_NAME    = "extra_org_name"
    }

    private lateinit var ivProfilePhoto: ImageView
    private lateinit var fabChangePhoto: FloatingActionButton
    private lateinit var tilDisplayName: TextInputLayout
    private lateinit var etDisplayName:  TextInputEditText
    private lateinit var etUserNumber:   TextInputEditText
    private lateinit var btnSave:        MaterialButton

    private var userNumber: String = ""
    private var orgName:    String = ""

    /** URI of the photo the user just picked — null if unchanged this session. */
    private var pendingPhotoUri: Uri? = null

    private val pickImage = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri ?: return@registerForActivityResult
        pendingPhotoUri = uri
        ivProfilePhoto.setImageURI(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_user_settings)

        val toolbar = findViewById<Toolbar>(R.id.toolbar)
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.setNavigationOnClickListener { finish() }

        ivProfilePhoto = findViewById(R.id.ivProfilePhoto)
        fabChangePhoto = findViewById(R.id.fabChangePhoto)
        tilDisplayName = findViewById(R.id.tilDisplayName)
        etDisplayName  = findViewById(R.id.etDisplayName)
        etUserNumber   = findViewById(R.id.etUserNumber)
        btnSave        = findViewById(R.id.btnSaveSettings)

        userNumber = intent.getStringExtra(EXTRA_USER_NUMBER) ?: ""
        orgName    = intent.getStringExtra(EXTRA_ORG_NAME)    ?: ""

        etUserNumber.setText(userNumber)

        // Pre-fill from stored profile
        val user = UserStore.findUser(this, userNumber, orgName)
        if (user != null) {
            // Show displayName if the user set one before, otherwise fall back to registration name
            val nameToShow = user.displayName.takeIf { it.isNotBlank() } ?: user.name
            etDisplayName.setText(nameToShow)

            // Restore persisted profile photo
            if (user.photoUri.isNotBlank()) {
                val photoFile = File(user.photoUri)
                if (photoFile.exists()) {
                    ivProfilePhoto.setImageURI(Uri.fromFile(photoFile))
                }
            }
        }

        fabChangePhoto.setOnClickListener { pickImage.launch("image/*") }
        ivProfilePhoto.setOnClickListener { pickImage.launch("image/*") }

        btnSave.setOnClickListener {
            val name = etDisplayName.text?.toString()?.trim() ?: ""
            if (name.isEmpty()) {
                tilDisplayName.error = getString(R.string.settings_error_name_empty)
                return@setOnClickListener
            }
            tilDisplayName.error = null
            btnSave.isEnabled = false

            val capturedUri = pendingPhotoUri
            val existingPath = UserStore.findUser(this, userNumber, orgName)?.photoUri ?: ""

            lifecycleScope.launch {
                // Copy photo on IO thread — may read large image bytes
                val savedPhotoPath = if (capturedUri != null) {
                    withContext(Dispatchers.IO) { copyPhotoToPrivateStorage(capturedUri) }
                        ?: existingPath
                } else {
                    existingPath
                }

                UserStore.saveProfile(this@UserSettingsActivity, userNumber, orgName, name, savedPhotoPath)
                pendingPhotoUri = null   // committed — no longer pending
                btnSave.isEnabled = true
                Snackbar.make(btnSave, getString(R.string.settings_saved_ok), Snackbar.LENGTH_SHORT).show()
            }
        }
    }

    /**
     * Copies the image at [uri] into [filesDir]/profile_photos/ and returns
     * the absolute path of the copy. Returns null on failure.
     */
    private fun copyPhotoToPrivateStorage(uri: Uri): String? {
        return try {
            val dir = File(filesDir, "profile_photos").also { it.mkdirs() }
            val dest = File(dir, "photo_${userNumber}.jpg")
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output -> input.copyTo(output) }
            }
            dest.absolutePath
        } catch (e: Exception) {
            null
        }
    }
}

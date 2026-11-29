package com.jeltia.app

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

class RegisterActivity : AppCompatActivity() {

    private lateinit var tilName:        TextInputLayout
    private lateinit var etName:         TextInputEditText
    private lateinit var tilHospital:    TextInputLayout
    private lateinit var etHospital:     TextInputEditText
    private lateinit var tilUserNumber:  TextInputLayout
    private lateinit var etUserNumber:   TextInputEditText
    private lateinit var btnRegister:    MaterialButton
    private lateinit var btnBackToLogin: MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_register)

        tilName        = findViewById(R.id.tilName)
        etName         = findViewById(R.id.etName)
        tilHospital    = findViewById(R.id.tilHospital)
        etHospital     = findViewById(R.id.etHospital)
        tilUserNumber  = findViewById(R.id.tilUserNumber)
        etUserNumber   = findViewById(R.id.etUserNumber)
        btnRegister    = findViewById(R.id.btnRegister)
        btnBackToLogin = findViewById(R.id.btnBackToLogin)

        btnRegister.setOnClickListener {
            if (!validate()) return@setOnClickListener

            val name       = etName.text.toString().trim()
            val orgName    = etHospital.text.toString().trim().lowercase()
            val userNumber = etUserNumber.text.toString().trim()

            val registered = UserStore.register(this, name, userNumber, orgName)
            if (!registered) {
                Snackbar.make(
                    findViewById(android.R.id.content),
                    getString(R.string.error_register_duplicate),
                    Snackbar.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }

            val intent = Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_ORG_NAME, orgName)
                putExtra(MainActivity.EXTRA_USER_NUMBER, userNumber)
            }
            startActivity(intent)
            finish()
        }

        btnBackToLogin.setOnClickListener { finish() }
    }

    private fun validate(): Boolean {
        var ok = true

        val name = etName.text?.toString()?.trim() ?: ""
        if (name.isEmpty()) {
            tilName.error = getString(R.string.error_empty_name)
            ok = false
        } else {
            tilName.error = null
        }

        val hospital = etHospital.text?.toString()?.trim() ?: ""
        if (hospital.isEmpty()) {
            tilHospital.error = getString(R.string.error_empty_hospital)
            ok = false
        } else {
            tilHospital.error = null
        }

        val userNumber = etUserNumber.text?.toString()?.trim() ?: ""
        if (userNumber.isEmpty()) {
            tilUserNumber.error = getString(R.string.error_empty_user_number)
            ok = false
        } else {
            tilUserNumber.error = null
        }

        return ok
    }
}

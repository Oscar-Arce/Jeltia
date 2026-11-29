package com.jeltia.app

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

class LoginActivity : AppCompatActivity() {

    private lateinit var tilOrgName:    TextInputLayout
    private lateinit var etOrgName:     TextInputEditText
    private lateinit var tilUserNumber: TextInputLayout
    private lateinit var etUserNumber:  TextInputEditText
    private lateinit var btnLogin:      MaterialButton
    private lateinit var btnRegister:   MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        tilOrgName    = findViewById(R.id.tilOrgName)
        etOrgName     = findViewById(R.id.etOrgName)
        tilUserNumber = findViewById(R.id.tilUserNumber)
        etUserNumber  = findViewById(R.id.etUserNumber)
        btnLogin      = findViewById(R.id.btnLogin)
        btnRegister   = findViewById(R.id.btnRegister)

        btnLogin.setOnClickListener {
            val orgName    = etOrgName.text?.toString()?.trim() ?: ""
            val userNumber = etUserNumber.text?.toString()?.trim() ?: ""

            var valid = true

            if (orgName.isEmpty()) {
                tilOrgName.error = getString(R.string.error_empty_org_name)
                valid = false
            } else {
                tilOrgName.error = null
            }

            if (userNumber.isEmpty()) {
                tilUserNumber.error = getString(R.string.error_empty_user_number)
                valid = false
            } else {
                tilUserNumber.error = null
            }

            if (!valid) return@setOnClickListener

            val user = UserStore.login(this, userNumber, orgName)
            if (user == null) {
                Snackbar.make(
                    findViewById(android.R.id.content),
                    getString(R.string.error_invalid_credentials),
                    Snackbar.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }

            val intent = Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_ORG_NAME, orgName.lowercase())
                putExtra(MainActivity.EXTRA_USER_NUMBER, userNumber)
            }
            startActivity(intent)
            finish()
        }

        btnRegister.setOnClickListener {
            startActivity(Intent(this, RegisterActivity::class.java))
        }
    }
}

package com.jeltia.app

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

class LoginActivity : AppCompatActivity() {

    private lateinit var tilUserNumber: TextInputLayout
    private lateinit var etUserNumber:  TextInputEditText
    private lateinit var btnLogin:      MaterialButton
    private lateinit var btnRegister:   MaterialButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        tilUserNumber = findViewById(R.id.tilUserNumber)
        etUserNumber  = findViewById(R.id.etUserNumber)
        btnLogin      = findViewById(R.id.btnLogin)
        btnRegister   = findViewById(R.id.btnRegister)

        btnLogin.setOnClickListener {
            val userNumber = etUserNumber.text?.toString()?.trim() ?: ""

            if (userNumber.isEmpty()) {
                tilUserNumber.error = getString(R.string.error_empty_user_number)
                return@setOnClickListener
            }

            tilUserNumber.error = null

            val intent = Intent(this, MainActivity::class.java).apply {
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

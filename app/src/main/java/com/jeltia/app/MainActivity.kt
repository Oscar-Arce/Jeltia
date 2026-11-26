package com.jeltia.app

import android.content.Intent
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.widget.TextView
import androidx.activity.addCallback
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.cardview.widget.CardView
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.navigation.NavigationView
import java.io.File

class MainActivity : AppCompatActivity(), NavigationView.OnNavigationItemSelectedListener {

    companion object {
        const val EXTRA_USER_NUMBER = "extra_user_number"
        private const val RECENT_LIMIT = 5
    }

    private lateinit var drawerLayout: DrawerLayout
    private lateinit var navigationView: NavigationView
    private lateinit var toolbar: Toolbar
    private lateinit var recyclerRecentPdfs: RecyclerView
    private lateinit var cardEmpty: CardView
    private lateinit var btnViewAllPdfs: MaterialButton
    private var userNumber: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        drawerLayout      = findViewById(R.id.drawerLayout)
        navigationView    = findViewById(R.id.navigationView)
        toolbar           = findViewById(R.id.toolbar)
        recyclerRecentPdfs = findViewById(R.id.recyclerRecentPdfs)
        cardEmpty         = findViewById(R.id.cardEmpty)
        btnViewAllPdfs    = findViewById(R.id.btnViewAllPdfs)

        setSupportActionBar(toolbar)

        val toggle = ActionBarDrawerToggle(
            this, drawerLayout, toolbar,
            R.string.drawer_open, R.string.drawer_close
        )
        drawerLayout.addDrawerListener(toggle)
        toggle.syncState()

        navigationView.setNavigationItemSelectedListener(this)

        userNumber = intent.getStringExtra(EXTRA_USER_NUMBER) ?: ""
        val header = navigationView.getHeaderView(0)
        header.findViewById<TextView>(R.id.tvNavUserNumber).text = "#$userNumber"

        recyclerRecentPdfs.layoutManager = LinearLayoutManager(this)
        recyclerRecentPdfs.isNestedScrollingEnabled = false

        btnViewAllPdfs.setOnClickListener {
            startActivity(Intent(this, PdfLibraryActivity::class.java))
        }

        onBackPressedDispatcher.addCallback(this) {
            if (drawerLayout.isDrawerOpen(GravityCompat.START)) {
                drawerLayout.closeDrawer(GravityCompat.START)
            } else {
                isEnabled = false
                onBackPressedDispatcher.onBackPressed()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        loadRecentPdfs()
    }

    private fun loadRecentPdfs() {
        val pdfDir = File(filesDir, "pdfs")
        val recent = pdfDir.listFiles { f -> f.extension.equals("pdf", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?.take(RECENT_LIMIT)
            ?: emptyList()

        if (recent.isEmpty()) {
            recyclerRecentPdfs.visibility = View.GONE
            cardEmpty.visibility = View.VISIBLE
        } else {
            cardEmpty.visibility = View.GONE
            recyclerRecentPdfs.visibility = View.VISIBLE
            recyclerRecentPdfs.adapter = PdfAdapter(
                recent.toMutableList(),
                onOpen = { file -> openPdf(file) }
                // onDelete omitted → delete button hidden on home screen
            )
        }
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

    override fun onNavigationItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.nav_option1 -> startActivity(Intent(this, PdfScanActivity::class.java))
            R.id.nav_option2 -> startActivity(Intent(this, PdfLibraryActivity::class.java))
            R.id.nav_settings -> {
                startActivity(Intent(this, UserSettingsActivity::class.java).apply {
                    putExtra(UserSettingsActivity.EXTRA_USER_NUMBER, userNumber)
                })
            }
            R.id.nav_logout -> {
                startActivity(Intent(this, LoginActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                })
            }
            // nav_option3..5 — no functionality yet
        }
        drawerLayout.closeDrawer(GravityCompat.START)
        return true
    }

}

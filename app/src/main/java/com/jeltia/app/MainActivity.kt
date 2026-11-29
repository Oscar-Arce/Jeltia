package com.jeltia.app

import android.content.Intent
import android.graphics.PorterDuff
import android.net.Uri
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.addCallback
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.cardview.widget.CardView
import androidx.core.content.ContextCompat
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.navigation.NavigationView
import java.io.File

class MainActivity : AppCompatActivity(), NavigationView.OnNavigationItemSelectedListener {

    companion object {
        const val EXTRA_ORG_NAME    = "extra_org_name"
        const val EXTRA_USER_NUMBER = "extra_user_number"
        private const val RECENT_LIMIT = 5
    }

    private lateinit var drawerLayout: DrawerLayout
    private lateinit var navigationView: NavigationView
    private lateinit var toolbar: Toolbar
    private lateinit var recyclerRecentPdfs: RecyclerView
    private lateinit var cardEmpty: CardView
    private lateinit var btnViewAllPdfs: MaterialButton
    private lateinit var btnScanPdf: MaterialButton
    private var userNumber: String = ""
    private var orgName:    String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        drawerLayout      = findViewById(R.id.drawerLayout)
        navigationView    = findViewById(R.id.navigationView)
        toolbar           = findViewById(R.id.toolbar)
        recyclerRecentPdfs = findViewById(R.id.recyclerRecentPdfs)
        cardEmpty         = findViewById(R.id.cardEmpty)
        btnViewAllPdfs    = findViewById(R.id.btnViewAllPdfs)
        btnScanPdf        = findViewById(R.id.btnScanPdf)

        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayShowTitleEnabled(false)

        val toggle = ActionBarDrawerToggle(
            this, drawerLayout, toolbar,
            R.string.drawer_open, R.string.drawer_close
        )
        drawerLayout.addDrawerListener(toggle)
        toggle.syncState()
        toggle.drawerArrowDrawable.setColorFilter(
            ContextCompat.getColor(this, R.color.white), PorterDuff.Mode.SRC_IN
        )

        navigationView.setNavigationItemSelectedListener(this)

        userNumber = intent.getStringExtra(EXTRA_USER_NUMBER) ?: ""
        orgName    = intent.getStringExtra(EXTRA_ORG_NAME) ?: ""

        val header = navigationView.getHeaderView(0)
        header.findViewById<TextView>(R.id.tvNavUserNumber).text = "#$userNumber"

        recyclerRecentPdfs.layoutManager = LinearLayoutManager(this)
        recyclerRecentPdfs.isNestedScrollingEnabled = false

        btnViewAllPdfs.setOnClickListener {
            startActivity(Intent(this, PdfLibraryActivity::class.java).apply {
                putExtra(PdfLibraryActivity.EXTRA_USER_KEY, userKey())
            })
        }

        btnScanPdf.setOnClickListener {
            startActivity(Intent(this, PdfScanActivity::class.java).apply {
                putExtra(PdfScanActivity.EXTRA_USER_KEY, userKey())
            })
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
        refreshNavHeader()
        loadRecentPdfs()
    }

    private fun refreshNavHeader() {
        val header = navigationView.getHeaderView(0)
        val user   = UserStore.findUser(this, userNumber, orgName)

        header.findViewById<TextView>(R.id.tvNavUserName).text =
            user?.name?.takeIf { it.isNotBlank() } ?: getString(R.string.nav_user_label)

        val ivAvatar = header.findViewById<ImageView>(R.id.ivNavAvatar)
        val photoPath = user?.photoUri?.takeIf { it.isNotBlank() }
        if (photoPath != null) {
            val f = File(photoPath)
            if (f.exists()) {
                ivAvatar.setImageURI(Uri.fromFile(f))
            } else {
                ivAvatar.setImageURI(null)
            }
        } else {
            ivAvatar.setImageURI(null)
        }
    }

    /** Composite key scoping storage for the current session's user. */
    private fun userKey(): String = "$orgName/$userNumber"

    private fun loadRecentPdfs() {
        val pdfDir = File(filesDir, "pdfs/${userKey()}")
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
            R.id.nav_option1 -> startActivity(Intent(this, PdfScanActivity::class.java).apply {
                putExtra(PdfScanActivity.EXTRA_USER_KEY, userKey())
            })
            R.id.nav_option2 -> startActivity(Intent(this, PdfLibraryActivity::class.java).apply {
                putExtra(PdfLibraryActivity.EXTRA_USER_KEY, userKey())
            })
            R.id.nav_settings -> {
                startActivity(Intent(this, UserSettingsActivity::class.java).apply {
                    putExtra(UserSettingsActivity.EXTRA_USER_NUMBER, userNumber)
                    putExtra(UserSettingsActivity.EXTRA_ORG_NAME, orgName)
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

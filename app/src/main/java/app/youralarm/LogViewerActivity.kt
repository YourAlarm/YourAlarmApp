package app.youralarm

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.appbar.MaterialToolbar

class LogViewerActivity : AppCompatActivity() {

    private lateinit var textView: TextView
    private lateinit var scrollView: ScrollView
    private var showingHistory = false

    private val listener: () -> Unit = {
        runOnUiThread { refreshLog() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }

        val toolbar = MaterialToolbar(
            ContextThemeWrapper(this, R.style.Theme_YourAlarm_Toolbar),
            null,
            androidx.appcompat.R.attr.toolbarStyle
        ).apply {
            title = getString(R.string.log_viewer_title)
            setBackgroundColor(ContextCompat.getColor(this@LogViewerActivity, R.color.colorPrimary))
            setTitleTextColor(ContextCompat.getColor(this@LogViewerActivity, android.R.color.white))
            popupTheme = R.style.Theme_YourAlarm_Popup
        }
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.navigationIcon?.setTint(ContextCompat.getColor(this, android.R.color.white))
        root.addView(toolbar)

        textView = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 12f
            setPadding(12, 8, 12, 8)
            setTextIsSelectable(true)
        }
        scrollView = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            addView(textView)
        }
        root.addView(scrollView)

        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.updatePadding(
                left = systemBars.left,
                top = systemBars.top,
                right = systemBars.right,
                bottom = systemBars.bottom
            )
            insets
        }

        refreshLog()
    }

    override fun onResume() {
        super.onResume()
        AppLogger.addListener(listener)
        refreshLog()
    }

    override fun onPause() {
        super.onPause()
        AppLogger.removeListener(listener)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, MENU_LOAD_HISTORY, 0, R.string.log_load_history).apply {
            setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        }
        menu.add(0, MENU_SHARE, 1, R.string.log_share).apply {
            setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
            setIcon(android.R.drawable.ic_menu_share)
        }
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            android.R.id.home -> {
                finish(); true
            }

            MENU_LOAD_HISTORY -> {
                showingHistory = true
                refreshLog()
                true
            }

            MENU_SHARE -> {
                shareLog(); true
            }

            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun refreshLog() {
        val text = if (showingHistory) {
            AppLogger.loadHistory().joinToString("\n")
        } else {
            val entries = AppLogger.entries()
            if (entries.isEmpty()) {
                getString(R.string.log_empty)
            } else {
                entries.joinToString("\n")
            }
        }
        textView.text = text
        scrollView.post { scrollView.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun shareLog() {
        val text = textView.text.toString()
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.log_share_subject))
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.log_share)))
    }

    companion object {
        private const val MENU_SHARE = 1
        private const val MENU_LOAD_HISTORY = 3
    }
}

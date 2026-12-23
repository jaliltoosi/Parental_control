package ir.parentalcontrol.app.ui.guide

import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import ir.parentalcontrol.app.R
import ir.parentalcontrol.app.util.applyDisplayNameToRecents
import ir.parentalcontrol.app.util.displayAppName

/** راهنمای حریم خصوصی و راهکارهای قانونی (محدودیت حالت ناشناس، گروه‌ها و کانال‌ها) */
class GuideActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_guide)
        findViewById<android.widget.Button>(R.id.btnGuideBack).setOnClickListener { finish() }
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        title = getString(R.string.guide_title)
    }

    override fun onResume() {
        super.onResume()
        applyDisplayNameToRecents()
        findViewById<TextView>(R.id.txtGuideAppName).text = displayAppName()
        ir.parentalcontrol.app.ui.ParentalAuth.GateGuard.enforce(this)
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}

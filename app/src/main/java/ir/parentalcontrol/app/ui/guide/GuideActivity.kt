package ir.parentalcontrol.app.ui.guide

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import ir.parentalcontrol.app.R
import ir.parentalcontrol.app.util.applyDisplayNameToRecents

/** راهنمای حریم خصوصی و راهکارهای قانونی (محدودیت حالت ناشناس، گروه‌ها و کانال‌ها) */
class GuideActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_guide)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        title = getString(R.string.guide_title)
    }

    override fun onResume() {
        super.onResume()
        applyDisplayNameToRecents()
        ir.parentalcontrol.app.ui.ParentalAuth.GateGuard.enforce(this)
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}

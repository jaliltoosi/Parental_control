package ir.parentalcontrol.app

import android.app.Application
import ir.parentalcontrol.core.store.ReportRepository
import ir.parentalcontrol.monitor.AlertManager

/** نقطه شروع برنامه — راه‌اندازی مخزن گزارش‌ها و کانال‌های اعلان */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        ReportRepository.attach(this)
        AlertManager.ensureChannels(this)
    }
}

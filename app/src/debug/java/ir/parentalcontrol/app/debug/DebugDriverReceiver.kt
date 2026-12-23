package ir.parentalcontrol.app.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import ir.parentalcontrol.app.MainActivity
import ir.parentalcontrol.app.screen.AutoShotSync
import ir.parentalcontrol.app.screen.ChildConfigActivity
import ir.parentalcontrol.app.screen.ChildConfigSync
import ir.parentalcontrol.app.screen.P2PClient
import ir.parentalcontrol.app.screen.ParentHomeActivity
import ir.parentalcontrol.app.screen.ParentReportsActivity
import ir.parentalcontrol.app.screen.ParentViewerActivity
import ir.parentalcontrol.app.screen.PhotoGalleryActivity
import ir.parentalcontrol.app.screen.ScreenShareActivity
import ir.parentalcontrol.app.screen.ScreenShareService
import ir.parentalcontrol.core.store.ChildConfig
import ir.parentalcontrol.core.store.ChildProfile
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.core.util.PhotoCrypto
import ir.parentalcontrol.core.util.ShareUid
import ir.parentalcontrol.app.ui.ParentalGate
import ir.parentalcontrol.monitor.MonitorScheduler
import java.net.HttpURLConnection
import java.net.URL

/**
 * ابزار تست خودکار نسخهٔ debug (فقط در APK دیباگ؛ در نسخهٔ release وجود ندارد).
 * از طریق ADB دستورهای راه‌اندازی/آزمون را اجرا و نتیجه را با تگ PCDebug در logcat ثبت می‌کند.
 */
class DebugDriverReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "PCDebug"
        private const val CHILD_ID = "debug-child"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val cmd = intent.getStringExtra("cmd") ?: return
        val pending = goAsync()
        Thread({
            try {
                handle(context.applicationContext, cmd, intent)
            } catch (e: Exception) {
                Log.e(TAG, "cmd=$cmd failed", e)
            } finally {
                pending.finish()
            }
        }, "pc-debug-driver").start()
    }

    private fun handle(context: Context, cmd: String, intent: Intent) {
        val settings = SettingsStore(context)
        val pin = intent.getStringExtra("pin")
        val user = intent.getStringExtra("user")
        val pass = intent.getStringExtra("pass")
        when (cmd) {
            "dump_state" -> {
                Log.i(
                    TAG,
                    "STATE role=${settings.deviceRole} hasRole=${settings.hasRole} " +
                        "onboarding=${settings.onboardingDone} monitoring=${settings.monitoringEnabled} " +
                        "hasPin=${settings.hasPin()} pinReset=${settings.pinResetRequired} " +
                        "hasParentAccount=${settings.hasParentAccount()} parentUser=${settings.parentUsername} " +
                        "uid=${settings.shareUid} autoShotMin=${settings.autoScreenshotIntervalMin} " +
                        "launcherIndex=${settings.launcherNameIndex} children=" +
                        settings.childProfiles().joinToString(";") {
                            "${it.id}|${it.name}|${it.uid}|${it.username}|${it.password}"
                        }
                )
            }
            "unlock_gate" -> {
                ParentalGate.unlock()
                Log.i(TAG, "unlock_gate done")
            }
            "lock_gate" -> {
                ParentalGate.lock()
                Log.i(TAG, "lock_gate done")
            }
            "setup_parent" -> {
                settings.deviceRole = SettingsStore.ROLE_PARENT
                settings.onboardingDone = true
                settings.biometricEnabled = false
                if (!pin.isNullOrEmpty()) settings.setPin(pin)
                if (!user.isNullOrEmpty() && pass != null) settings.setParentAccount(user, pass)
                settings.launcherNameIndex = 0
                MonitorScheduler.stop(context)
                ScreenShareService.stop(context)
                Log.i(TAG, "setup_parent done uid=${settings.shareUid}")
            }
            "setup_child" -> {
                settings.deviceRole = SettingsStore.ROLE_CHILD
                settings.onboardingDone = true
                settings.monitoringEnabled = true
                settings.biometricEnabled = false
                if (!pin.isNullOrEmpty()) settings.setPin(pin)
                if (!user.isNullOrEmpty() && pass != null) settings.setParentAccount(user, pass)
                settings.launcherNameIndex = 0
                MonitorScheduler.sync(context)
                Log.i(TAG, "setup_child done uid=${settings.shareUid}")
            }
            "add_child" -> {
                val name = intent.getStringExtra("name") ?: "تبلت تست"
                val uid = intent.getStringExtra("uid").orEmpty()
                val cu = user ?: "parent"
                val cp = pass ?: "13631363"
                settings.upsertChildProfile(
                    ChildProfile(CHILD_ID, name, uid, cu, cp)
                )
                val config = settings.childConfig(CHILD_ID)
                settings.saveChildConfig(CHILD_ID, config)
                Log.i(TAG, "add_child done uid=$uid profile=${settings.childProfiles()}")
            }
            "start_share" -> {
                ScreenShareService.startAccessibility(context)
                Thread.sleep(2500)
                Log.i(
                    TAG,
                    "start_share running=${ScreenShareService.running} " +
                        "addr=${ScreenShareService.activeAddress} err=${ScreenShareService.lastErrorRes}"
                )
            }
            "stop_share" -> {
                ScreenShareService.stop(context)
                Thread.sleep(800)
                Log.i(TAG, "stop_share running=${ScreenShareService.running}")
            }
            "set_auto_shot" -> {
                val min = intent.getStringExtra("min")?.toIntOrNull() ?: 0
                settings.autoScreenshotIntervalMin = min
                Log.i(TAG, "set_auto_shot min=${settings.autoScreenshotIntervalMin}")
            }
            "parent_home" -> {
                start(context, Intent(context, ParentHomeActivity::class.java))
                Log.i(TAG, "parent_home started")
            }
            "main" -> {
                start(context, Intent(context, MainActivity::class.java))
                Log.i(TAG, "main started")
            }
            "share_activity" -> {
                start(context, Intent(context, ScreenShareActivity::class.java))
                Log.i(TAG, "share_activity started")
            }
            "viewer" -> {
                val child = intent.getStringExtra("child_id") ?: CHILD_ID
                start(
                    context,
                    Intent(context, ParentViewerActivity::class.java)
                        .putExtra(ParentViewerActivity.EXTRA_CHILD_ID, child)
                )
                Log.i(TAG, "viewer started child=$child")
            }
            "reports" -> {
                val child = intent.getStringExtra("child_id") ?: CHILD_ID
                start(
                    context,
                    Intent(context, ParentReportsActivity::class.java)
                        .putExtra(ParentReportsActivity.EXTRA_CHILD_ID, child)
                )
                Log.i(TAG, "reports started child=$child")
            }
            "config" -> {
                val child = intent.getStringExtra("child_id") ?: CHILD_ID
                start(
                    context,
                    Intent(context, ChildConfigActivity::class.java)
                        .putExtra(ChildConfigActivity.EXTRA_CHILD_ID, child)
                )
                Log.i(TAG, "config started child=$child")
            }
            "gallery" -> {
                start(context, Intent(context, PhotoGalleryActivity::class.java))
                Log.i(TAG, "gallery started")
            }
            "send_request" -> {
                val uid = intent.getStringExtra("uid").orEmpty()
                val u = user ?: "parent"
                val host = intent.getStringExtra("host")
                val ok = P2PClient.sendShareRequest(uid, u, host)
                Log.i(TAG, "send_request uid=$uid host=$host ok=$ok")
            }
            "set_child_config" -> {
                val child = intent.getStringExtra("child_id") ?: CHILD_ID
                val profile = settings.childProfiles().firstOrNull { it.id == child }
                if (profile == null) {
                    Log.i(TAG, "set_child_config child not found")
                    return
                }
                val old = settings.childConfig(child)
                val config = old.copy(
                    screenLimitMin = intent.getStringExtra("screen")?.toIntOrNull()
                        ?: old.screenLimitMin,
                    socialLimitMin = intent.getStringExtra("social")?.toIntOrNull()
                        ?: old.socialLimitMin,
                    blockCategories = intent.getStringExtra("blockCategories")?.toBoolean()
                        ?: old.blockCategories,
                    monitoringEnabled = intent.getStringExtra("monitoring")?.toBoolean()
                        ?: old.monitoringEnabled,
                    socialPackages = intent.getStringExtra("socialPackages")?.let { raw ->
                        raw.split(',', ' ', ';').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                    } ?: old.socialPackages,
                    blocklist = intent.getStringExtra("blocklist")?.let { raw ->
                        raw.split(',', ' ').mapNotNull {
                            ir.parentalcontrol.core.util.DomainUtil.normalizeHost(it)
                        }.toSet()
                    } ?: old.blocklist
                )
                settings.saveChildConfig(child, config)
                val pushed = try {
                    ChildConfigSync.pushIfConfigured(settings, profile, 2)
                } catch (e: Exception) {
                    false
                }
                Log.i(TAG, "set_child_config saved=$config pushed=$pushed")
            }
            "auto_sync" -> {
                val childId = intent.getStringExtra("child_id") ?: CHILD_ID
                val profile = settings.childProfiles().firstOrNull { it.id == childId }
                if (profile == null) {
                    Log.i(TAG, "auto_sync child not found")
                    return
                }
                val ep = P2PClient.discover(profile.uid, profile.username, profile.password, 2)
                if (ep == null) {
                    Log.i(TAG, "auto_sync discover failed")
                    return
                }
                val n = AutoShotSync.fetchPending(
                    P2PClient.Endpoint(ep.host, ep.port),
                    profile.uid, profile.username, profile.password, profile.name
                )
                Log.i(TAG, "auto_sync fetched=$n")
            }
            "probe" -> {
                val uid = ShareUid.normalize(intent.getStringExtra("uid").orEmpty())
                val u = user ?: "parent"
                val p = pass ?: "13631363"
                probe(
                    uid, u, p,
                    withAudio = intent.getBooleanExtra("audio", false),
                    withCamera = intent.getBooleanExtra("camera", false)
                )
            }
            else -> Log.i(TAG, "unknown cmd=$cmd")
        }
    }

    private fun start(context: Context, intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    private fun probe(uid: String, user: String, pass: String, withAudio: Boolean, withCamera: Boolean) {
        if (!ShareUid.isValid(uid)) {
            Log.i(TAG, "PROBE invalid uid=$uid")
            return
        }
        val ep = P2PClient.discover(uid, user, pass, 2)
        if (ep == null) {
            Log.i(TAG, "PROBE discover=failed uid=$uid")
            return
        }
        Log.i(TAG, "PROBE endpoint=${ep.host}:${ep.port}")
        val auth = P2PClient.authHeader(user, pass)
        val info = P2PClient.getBytes(ep, "/info", auth, 5000)
        Log.i(
            TAG,
            "PROBE info=${info?.toString(Charsets.UTF_8)?.trim()} " +
                "match=${info?.toString(Charsets.UTF_8)?.trim()?.equals(uid, true)}"
        )
        val frame = P2PClient.getBytes(ep, "/frame.jpg", auth, 6000)
        val plainFrame = frame?.let { PhotoCrypto.decrypt(it, user, pass, uid) }
        val isJpeg = plainFrame != null && plainFrame.size > 3 &&
            plainFrame[0] == 0xFF.toByte() && plainFrame[1] == 0xD8.toByte()
        Log.i(TAG, "PROBE frame enc=${frame?.size} dec=${plainFrame?.size} jpeg=$isJpeg")
        val capEnc = P2PClient.getBytes(ep, "/capture/screen", auth, 8000)
        val cap = capEnc?.let { PhotoCrypto.decrypt(it, user, pass, uid) }
        Log.i(TAG, "PROBE capture_screen enc=${capEnc?.size} dec=${cap?.size}")
        if (withCamera) {
            val camEnc = P2PClient.getBytes(ep, "/capture/camera?lens=front", auth, 15000)
            val cam = camEnc?.let { PhotoCrypto.decrypt(it, user, pass, uid) }
            Log.i(TAG, "PROBE capture_camera_front enc=${camEnc?.size} dec=${cam?.size}")
        }
        val datesEnc = P2PClient.getBytes(ep, "/reports/dates", auth, 6000)
        val dates = datesEnc?.let { PhotoCrypto.decrypt(it, user, pass, uid)?.toString(Charsets.UTF_8) }
        Log.i(TAG, "PROBE reports_dates=$dates")
        val dayDate = try {
            org.json.JSONArray(dates ?: "[]").optString(0, "")
        } catch (e: Exception) {
            ""
        }
        if (dayDate.isNotEmpty()) {
            val dayEnc = P2PClient.getBytes(ep, "/reports/day?date=$dayDate", auth, 6000)
            val day = dayEnc?.let { PhotoCrypto.decrypt(it, user, pass, uid)?.toString(Charsets.UTF_8) }
            Log.i(TAG, "PROBE report_day date=$dayDate dec=${day?.length}")
        }
        val cfgEnc = P2PClient.getBytes(ep, "/config/get", auth, 6000)
        val cfg = cfgEnc?.let { PhotoCrypto.decrypt(it, user, pass, uid)?.toString(Charsets.UTF_8) }
        Log.i(TAG, "PROBE config=$cfg")
        val autoEnc = P2PClient.getBytes(ep, "/auto-shots/list", auth, 6000)
        val auto = autoEnc?.let { PhotoCrypto.decrypt(it, user, pass, uid)?.toString(Charsets.UTF_8) }
        Log.i(TAG, "PROBE auto_shots=$auto")
        val bad = P2PClient.getBytes(ep, "/info", P2PClient.authHeader(user, "wrong"), 3000)
        Log.i(TAG, "PROBE bad_auth_rejected=${bad == null}")
        if (withAudio) {
            var conn: HttpURLConnection? = null
            val result = try {
                val c = (URL("http://${ep.host}:${ep.port}/audio/stream")
                    .openConnection() as HttpURLConnection).apply {
                    connectTimeout = 3000
                    readTimeout = 8000
                    requestMethod = "GET"
                    useCaches = false
                    setRequestProperty("Authorization", auth)
                    setRequestProperty("Cache-Control", "no-store")
                }
                conn = c
                val code = c.responseCode
                if (code == HttpURLConnection.HTTP_OK) {
                    val buf = ByteArray(2048)
                    val n = c.inputStream.read(buf)
                    "code=$code firstRead=$n"
                } else {
                    "code=$code"
                }
            } catch (e: Exception) {
                "err=${e.javaClass.simpleName}:${e.message}"
            } finally {
                try {
                    conn?.disconnect()
                } catch (e: Exception) {
                    // نادیده
                }
            }
            Log.i(TAG, "PROBE audio=$result")
        }
    }
}

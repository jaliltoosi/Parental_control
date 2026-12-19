package ir.parentalcontrol.app.screen

import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Base64
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import ir.parentalcontrol.app.R
import ir.parentalcontrol.app.ui.ParentalAuth
import ir.parentalcontrol.app.ui.Ui
import ir.parentalcontrol.app.util.applyDisplayNameToRecents
import ir.parentalcontrol.core.store.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * صفحه «مشاهده زنده صفحه فرزند» روی گوشی والدین.
 *
 * این صفحه به سرور محلیِ گوشی فرزند (فقط در همان شبکه Wi-Fi) وصل می‌شود و هر فریم
 * را با احراز هویت Basic (نام کاربری و رمز عبور والدینِ تعریف‌شده در تنظیمات گوشی فرزند)
 * دریافت و نمایش می‌دهد. رمز عبور در این گوشی ذخیره نمی‌شود.
 */
class ParentViewerActivity : AppCompatActivity() {

    private lateinit var settings: SettingsStore
    private lateinit var inputAddress: EditText
    private lateinit var inputUser: EditText
    private lateinit var inputPass: EditText
    private lateinit var btnConnect: Button
    private lateinit var txtStatus: TextView
    private lateinit var image: ImageView
    private var viewJob: Job? = null

    private sealed class FetchResult {
        class Frame(val bytes: ByteArray) : FetchResult()
        object Unauthorized : FetchResult()
        object Waiting : FetchResult()
        object Error : FetchResult()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_parent_viewer)
        settings = SettingsStore(this)
        inputAddress = findViewById(R.id.inputViewerAddress)
        inputUser = findViewById(R.id.inputViewerUser)
        inputPass = findViewById(R.id.inputViewerPass)
        btnConnect = findViewById(R.id.btnViewerConnect)
        txtStatus = findViewById(R.id.txtViewerStatus)
        image = findViewById(R.id.imgViewerFrame)

        findViewById<Button>(R.id.btnViewerBack).setOnClickListener { finish() }
        btnConnect.setOnClickListener { toggleConnect() }

        if (savedInstanceState == null) {
            inputAddress.setText(settings.viewerAddress)
            inputUser.setText(settings.viewerUsername)
        }
    }

    override fun onResume() {
        super.onResume()
        applyDisplayNameToRecents()
        ParentalAuth.GateGuard.enforce(this)
    }

    override fun onStop() {
        super.onStop()
        stopViewing(clearStatus = false)
    }

    override fun onDestroy() {
        viewJob?.cancel()
        viewJob = null
        super.onDestroy()
    }

    // ---------- اتصال ----------

    private fun toggleConnect() {
        if (viewJob?.isActive == true) {
            stopViewing(clearStatus = true)
            return
        }
        val rawAddress = inputAddress.text?.toString().orEmpty().trim()
        val base = normalizeBase(rawAddress)
        if (base == null) {
            txtStatus.text = getString(R.string.viewer_invalid_address)
            Ui.message(findViewById(R.id.viewerRoot), R.string.viewer_invalid_address)
            return
        }
        val user = inputUser.text?.toString().orEmpty().trim()
        val pass = inputPass.text?.toString().orEmpty()
        if (user.isEmpty() || pass.isEmpty()) {
            txtStatus.text = getString(R.string.viewer_credentials_required)
            return
        }
        // فقط نشانی و نام کاربری برای اتصال بعدی نگه داشته می‌شود؛ رمز ذخیره نمی‌شود
        settings.viewerAddress = rawAddress
        settings.viewerUsername = user

        btnConnect.text = getString(R.string.viewer_disconnect)
        txtStatus.text = getString(R.string.viewer_connecting)

        viewJob = lifecycleScope.launch(Dispatchers.IO) {
            val auth = "Basic " + Base64.encodeToString(
                "$user:$pass".toByteArray(Charsets.UTF_8),
                Base64.NO_WRAP
            )
            var failures = 0
            while (isActive) {
                when (val result = fetchFrame("$base/frame.jpg", auth)) {
                    is FetchResult.Frame -> {
                        failures = 0
                        val bmp = BitmapFactory.decodeByteArray(
                            result.bytes, 0, result.bytes.size
                        )
                        if (bmp != null) {
                            withContext(Dispatchers.Main) {
                                if (isActive) {
                                    image.setImageBitmap(bmp)
                                    txtStatus.text = getString(R.string.viewer_connected)
                                } else {
                                    bmp.recycle()
                                }
                            }
                        }
                    }
                    FetchResult.Unauthorized -> {
                        withContext(Dispatchers.Main) {
                            txtStatus.text = getString(R.string.viewer_unauthorized)
                            resetConnectButton()
                        }
                        return@launch
                    }
                    FetchResult.Waiting -> {
                        withContext(Dispatchers.Main) {
                            if (isActive) txtStatus.text = getString(R.string.viewer_waiting)
                        }
                    }
                    FetchResult.Error -> {
                        failures++
                        if (failures == 1 || failures % 5 == 0) {
                            withContext(Dispatchers.Main) {
                                if (isActive) txtStatus.text = getString(R.string.viewer_error)
                            }
                        }
                        if (failures >= 30) {
                            withContext(Dispatchers.Main) {
                                txtStatus.text = getString(R.string.viewer_error)
                                resetConnectButton()
                            }
                            return@launch
                        }
                    }
                }
                delay(600)
            }
        }
    }

    private fun stopViewing(clearStatus: Boolean) {
        viewJob?.cancel()
        viewJob = null
        btnConnect.text = getString(R.string.viewer_connect)
        image.setImageDrawable(null)
        if (clearStatus) txtStatus.text = getString(R.string.viewer_idle)
    }

    private fun resetConnectButton() {
        btnConnect.text = getString(R.string.viewer_connect)
    }

    /** تبدیل ورودی کاربر به نشانی پایه (مثلاً «192.168.1.20:8089» ← «http://192.168.1.20:8089») */
    private fun normalizeBase(raw: String): String? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        if (s.startsWith("http://", ignoreCase = true)) s = s.substring(7)
        else if (s.startsWith("https://", ignoreCase = true)) s = s.substring(8)
        s = s.substringBefore('/')
        if (s.isEmpty()) return null
        if (!s.contains(':')) s = "$s:${ScreenShareService.DEFAULT_PORT}"
        val host = s.substringBefore(':')
        val portStr = s.substringAfter(':', "")
        if (host.isEmpty() || !host.matches(Regex("^[A-Za-z0-9.\\-]+$"))) return null
        val port = portStr.toIntOrNull() ?: return null
        if (port !in 1..65535) return null
        return "http://$host:$port"
    }

    private fun fetchFrame(url: String, auth: String): FetchResult {
        var conn: HttpURLConnection? = null
        return try {
            val c = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 3000
                readTimeout = 5000
                requestMethod = "GET"
                useCaches = false
                setRequestProperty("Authorization", auth)
                setRequestProperty("Cache-Control", "no-store")
            }
            conn = c
            when (c.responseCode) {
                HttpURLConnection.HTTP_OK -> {
                    val bytes = c.inputStream.use { it.readBytes() }
                    if (bytes.isEmpty()) FetchResult.Waiting else FetchResult.Frame(bytes)
                }
                HttpURLConnection.HTTP_UNAUTHORIZED, HttpURLConnection.HTTP_FORBIDDEN ->
                    FetchResult.Unauthorized
                503 -> FetchResult.Waiting
                else -> FetchResult.Error
            }
        } catch (e: Exception) {
            FetchResult.Error
        } finally {
            try {
                conn?.disconnect()
            } catch (e: Exception) {
                // نادیده
            }
        }
    }
}

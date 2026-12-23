package ir.parentalcontrol.app.ui

import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import ir.parentalcontrol.app.R
import ir.parentalcontrol.app.util.displayAppName
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.core.time.PersianDigits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference

/**
 * قفل والدین: بازه زمانی معتبر بودن احراز هویت + ورود با بیومتریک یا رمز.
 * تنظیمات و عملیات حذف گزارش فقط با عبور از این قفل در دسترس‌اند.
 *
 * این قفل با هر رفتن برنامه به پس‌زمینه (توقف همه فعالیت‌ها) به‌صورت خودکار
 * بسته می‌شود و هنگام بازگشت، ورود والدین دوباره الزامی است.
 */
object ParentalGate {
    private const val VALID_MINUTES = 20
    private var unlockedUntil = 0L

    /** پس از لاگین موفق والدین فراخوانی می‌شود (مثلاً برای تغییر عنوان برنامه) */
    var onUnlock: (() -> Unit)? = null

    fun unlock() {
        unlockedUntil = System.currentTimeMillis() + VALID_MINUTES * 60_000L
        try {
            onUnlock?.invoke()
        } catch (e: Exception) {
            // نباید مانع احراز هویت شود
        }
    }

    fun lock() {
        unlockedUntil = 0L
    }

    fun isUnlocked(): Boolean = System.currentTimeMillis() < unlockedUntil
}

object ParentalAuth {

    /**
     * الزام ورود والدین هنگام بازگشت به برنامه.
     *
     * با هر رفتن به پس‌زمینه، [ParentalGate] قفل می‌شود و با هر بالا آمدن برنامه،
     * همین متد ورود (رمز یا بیومتریک) را الزامی می‌کند. در صورت انصراف،
     * فعالیت بسته می‌شود تا محتوا بدون احراز هویت دیده نشود.
     */
    object GateGuard {
        /**
         * فعالیتی که احراز هویت روی آن در جریان است.
         *
         * با مرجع «ضعیف» نگه‌داشته می‌شود تا اگر فعالیت در میانه احراز هویت از بین رفت
         * (مثلاً کشته شدن فرآیند یا چرخش صفحه)، پرچم گیر نکند و در فراخوانی بعدی
         * احراز هویت دوباره نمایش داده شود — قبلاً همین گیرکردن باعث دور زدن رمز می‌شد.
         */
        private var showing: WeakReference<FragmentActivity>? = null

        fun enforce(activity: FragmentActivity) {
            if (activity.isFinishing || activity.isDestroyed) return
            val active = showing?.get()
            if (active != null && !active.isFinishing && !active.isDestroyed) return
            val settings = SettingsStore(activity)
            if (!settings.onboardingDone || !settings.hasPin()) return
            if (ParentalGate.isUnlocked()) return

            val ref = WeakReference(activity)
            showing = ref
            var settled = false
            authenticate(activity, settings) { ok ->
                if (settled) return@authenticate
                settled = true
                if (showing === ref) showing = null
                if (!ok && !activity.isFinishing && !activity.isDestroyed) {
                    activity.finish()
                }
            }
        }
    }

    /** ورود والدین: بیومتریک (در صورت فعال بودن) یا رمز عبور */
    fun authenticate(activity: FragmentActivity, settings: SettingsStore, onResult: (Boolean) -> Unit) {
        // هنگام قفل/احراز هویت، همهٔ پنجره‌های زیرین با پوشش مات پنهان می‌شوند
        val shield = AuthShield(activity).also { it.show() }
        var settled = false
        val deliver: (Boolean) -> Unit = { ok ->
            if (!settled) {
                settled = true
                shield.dismiss()
                onResult(ok)
            }
        }
        if (!settings.hasPin()) {
            showSetPin(activity, settings, deliver)
            return
        }
        // در اولین ورود با رمز پیش‌فرض، بیومتریک غیرفعال است تا کاربر ابتدا رمز را تغییر دهد
        if (settings.pinResetRequired) {
            showPin(activity, settings, deliver)
            return
        }

        val canBiometric = settings.biometricEnabled &&
            BiometricManager.from(activity).canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            ) == BiometricManager.BIOMETRIC_SUCCESS

        if (canBiometric) {
            val prompt = BiometricPrompt(
                activity,
                ContextCompat.getMainExecutor(activity),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        ParentalGate.unlock()
                        deliver(true)
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        when (errorCode) {
                            BiometricPrompt.ERROR_USER_CANCELED,
                            BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                            BiometricPrompt.ERROR_CANCELED -> deliver(false)
                            else -> showPin(activity, settings, deliver)
                        }
                    }
                }
            )
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle(activity.displayAppName())
                .setSubtitle(activity.getString(R.string.auth_subtitle))
                .setAllowedAuthenticators(
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL
                )
                .build()
            try {
                prompt.authenticate(info)
            } catch (e: Exception) {
                showPin(activity, settings, deliver)
            }
        } else {
            showPin(activity, settings, deliver)
        }
    }

    /**
     * احراز هویت فقط با رمز عبور والدین (بدون بیومتریک) — برای عملیات حساس
     * مانند تغییر نقش گوشی (والدین / فرزند).
     */
    fun authenticateWithPin(
        activity: FragmentActivity,
        settings: SettingsStore,
        messageRes: Int,
        onResult: (Boolean) -> Unit
    ) {
        val shield = AuthShield(activity).also { it.show() }
        var settled = false
        val result: (Boolean) -> Unit = { ok ->
            if (!settled) {
                settled = true
                shield.dismiss()
                onResult(ok)
            }
        }
        if (!settings.hasPin()) {
            showSetPin(activity, settings, result)
            return
        }
        showPin(activity, settings, result, messageRes)
    }

    /** دیالوگ رمز عبور — عنوان دیالوگ همان نام نمایشی برنامه است */
    private fun showPin(
        activity: FragmentActivity,
        settings: SettingsStore,
        onResult: (Boolean) -> Unit,
        messageRes: Int = R.string.auth_subtitle
    ) {
        var settled = false
        var deliveringReset = false
        fun deliver(ok: Boolean) {
            if (settled) return
            settled = true
            onResult(ok)
        }
        // پس از چند ورود ناموفق، ورود موقتاً قفل می‌شود (محافظت در برابر حدس رمز)
        val lockRemaining = settings.pinLockRemainingMs()
        if (lockRemaining > 0) {
            val view = activity.layoutInflater.inflate(R.layout.dialog_pin_verify, null)
            view.findViewById<TextView>(R.id.txtPinTitle).text = activity.displayAppName()
            view.findViewById<TextView>(R.id.txtPinMessage).text =
                activity.getString(R.string.auth_locked, formatDuration(lockRemaining))
            view.findViewById<View>(R.id.pinInputLayout).visibility = View.GONE
            view.findViewById<View>(R.id.btnPinCancel).visibility = View.GONE
            val okBtn = view.findViewById<MaterialButton>(R.id.btnPinConfirm)
            okBtn.text = activity.getString(R.string.auth_locked_ok)
            val dialog = MaterialAlertDialogBuilder(activity)
                .setView(view)
                .setCancelable(true)
                .create()
            okBtn.setOnClickListener { dialog.dismiss() }
            dialog.setOnDismissListener { deliver(false) }
            dialog.show()
            return
        }

        val dialogView = activity.layoutInflater.inflate(R.layout.dialog_pin_verify, null)
        val title = dialogView.findViewById<TextView>(R.id.txtPinTitle)
        val message = dialogView.findViewById<TextView>(R.id.txtPinMessage)
        val inputLayout = dialogView.findViewById<TextInputLayout>(R.id.pinInputLayout)
        val input = dialogView.findViewById<TextInputEditText>(R.id.pinInput)
        val btnOk = dialogView.findViewById<MaterialButton>(R.id.btnPinConfirm)
        val btnCancel = dialogView.findViewById<MaterialButton>(R.id.btnPinCancel)
        title.text = activity.displayAppName()
        message.text = activity.getString(messageRes)

        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(dialogView)
            .setCancelable(true)
            .create()
        var busy = false
        btnCancel.setOnClickListener { dialog.dismiss() }
        btnOk.setOnClickListener {
            if (busy) return@setOnClickListener
            val pin = input.text?.toString().orEmpty()
            if (pin.length < 4) {
                inputLayout.error = activity.getString(R.string.pin_too_short)
                return@setOnClickListener
            }
            inputLayout.error = null
            busy = true
            btnOk.isEnabled = false
            activity.lifecycleScope.launch {
                val ok = try {
                    withContext(Dispatchers.IO) { settings.verifyPin(pin) }
                } catch (e: Exception) {
                    false
                }
                if (activity.isFinishing || activity.isDestroyed || settled) {
                    if (!settled) deliver(false)
                    return@launch
                }
                if (ok) {
                    settings.clearPinFailures()
                    if (settings.pinResetRequired) {
                        // اولین ورود با رمز پیش‌فرض: کاربر باید رمز جدید تعیین کند
                        deliveringReset = true
                        dialog.dismiss()
                        showSetPin(
                            activity,
                            settings,
                            R.string.pin_reset_required_message
                        ) { resetOk ->
                            if (resetOk) {
                                ParentalGate.unlock()
                                deliver(true)
                            } else {
                                deliver(false)
                            }
                        }
                    } else {
                        ParentalGate.unlock()
                        deliver(true)
                        dialog.dismiss()
                    }
                } else {
                    busy = false
                    btnOk.isEnabled = true
                    val lockMs = try {
                        settings.registerPinFailure()
                    } catch (e: Exception) {
                        0L
                    }
                    if (lockMs > 0) {
                        Ui.message(
                            activity,
                            activity.getString(
                                R.string.auth_too_many_attempts,
                                formatDuration(lockMs)
                            )
                        )
                        dialog.dismiss()
                        deliver(false)
                    } else {
                        inputLayout.error = activity.getString(R.string.auth_wrong)
                        input.setText("")
                        input.requestFocus()
                    }
                }
            }
        }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                btnOk.performClick()
                true
            } else false
        }
        // بسته شدن دیالوگ بدون دکمه (انصراف/کلید بازگشت/لمس بیرون) نیز باید نتیجه «انصراف» را بدهد
        dialog.setOnDismissListener {
            if (!deliveringReset && !settled) deliver(false)
        }
        dialog.setOnShowListener {
            input.requestFocus()
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        }
        dialog.show()
    }

    /** نمایش خوانا برای مدت قفل (ثانیه/دقیقه با ارقام فارسی) */
    private fun formatDuration(ms: Long): String {
        val totalSeconds = ((ms + 999) / 1000).coerceAtLeast(1)
        return if (totalSeconds >= 60) {
            val minutes = (totalSeconds + 59) / 60
            "${PersianDigits.of(minutes.toInt())} دقیقه"
        } else {
            "${PersianDigits.of(totalSeconds.toInt())} ثانیه"
        }
    }

    /** دیالوگ تعیین/تغییر رمز */
    fun showSetPin(
        activity: FragmentActivity,
        settings: SettingsStore,
        onResult: (Boolean) -> Unit
    ) = showSetPinDialog(activity, settings, R.string.pin_new_title, onResult)

    /** دیالوگ تعیین/تغییر رمز با پیام دلخواه (مثلاً تغییر اجباری رمز پیش‌فرض) */
    fun showSetPin(
        activity: FragmentActivity,
        settings: SettingsStore,
        messageRes: Int,
        onResult: (Boolean) -> Unit
    ) = showSetPinDialog(activity, settings, messageRes, onResult)

    private fun showSetPinDialog(
        activity: FragmentActivity,
        settings: SettingsStore,
        messageRes: Int,
        onResult: (Boolean) -> Unit
    ) {
        var settled = false
        fun deliver(ok: Boolean) {
            if (settled) return
            settled = true
            onResult(ok)
        }
        val dialogView = activity.layoutInflater.inflate(R.layout.dialog_pin_set, null)
        val title = dialogView.findViewById<TextView>(R.id.txtSetPinTitle)
        val message = dialogView.findViewById<TextView>(R.id.txtSetPinMessage)
        val firstLayout = dialogView.findViewById<TextInputLayout>(R.id.pinNewLayout)
        val secondLayout = dialogView.findViewById<TextInputLayout>(R.id.pinConfirmLayout)
        val first = dialogView.findViewById<TextInputEditText>(R.id.pinNewInput)
        val second = dialogView.findViewById<TextInputEditText>(R.id.pinConfirmInput)
        val btnOk = dialogView.findViewById<MaterialButton>(R.id.btnPinSetConfirm)
        val btnCancel = dialogView.findViewById<MaterialButton>(R.id.btnPinSetCancel)
        title.text = activity.displayAppName()
        message.text = activity.getString(messageRes)

        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(dialogView)
            .setCancelable(true)
            .create()
        var busy = false
        btnCancel.setOnClickListener { dialog.dismiss() }
        btnOk.setOnClickListener {
            if (busy) return@setOnClickListener
            val a = first.text?.toString().orEmpty()
            val b = second.text?.toString().orEmpty()
            firstLayout.error = null
            secondLayout.error = null
            when {
                a.length < 4 -> {
                    firstLayout.error = activity.getString(R.string.pin_too_short)
                    first.requestFocus()
                }
                a != b -> {
                    secondLayout.error = activity.getString(R.string.pin_mismatch)
                    second.requestFocus()
                }
                else -> {
                    busy = true
                    btnOk.isEnabled = false
                    activity.lifecycleScope.launch {
                        val ok = try {
                            withContext(Dispatchers.IO) { settings.setPin(a) }
                            true
                        } catch (e: Exception) {
                            false
                        }
                        if (activity.isFinishing || activity.isDestroyed || settled) {
                            if (!settled) deliver(false)
                            return@launch
                        }
                        if (ok) {
                            ParentalGate.unlock()
                            Ui.message(activity, R.string.pin_set)
                            deliver(true)
                            dialog.dismiss()
                        } else {
                            busy = false
                            btnOk.isEnabled = true
                            Ui.message(activity, R.string.pin_save_failed)
                        }
                    }
                }
            }
        }
        second.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                btnOk.performClick()
                true
            } else false
        }
        // همانند دیالوگ رمز: بسته شدن بدون دکمه نباید نتیجه را معلق بگذارد
        dialog.setOnDismissListener { if (!settled) deliver(false) }
        dialog.setOnShowListener {
            first.requestFocus()
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        }
        dialog.show()
    }
}

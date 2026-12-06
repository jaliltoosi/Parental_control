package ir.parentalcontrol.app.ui

import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import ir.parentalcontrol.app.R
import ir.parentalcontrol.core.store.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
        private var showing = false

        fun enforce(activity: FragmentActivity) {
            if (showing || activity.isFinishing || activity.isDestroyed) return
            val settings = SettingsStore(activity)
            if (!settings.onboardingDone || !settings.hasPin()) return
            if (ParentalGate.isUnlocked()) return

            showing = true
            authenticate(activity, settings) { ok ->
                showing = false
                if (!ok && !activity.isFinishing && !activity.isDestroyed) {
                    activity.finish()
                }
            }
        }
    }

    /** ورود والدین: بیومتریک (در صورت فعال بودن) یا رمز عبور */
    fun authenticate(activity: FragmentActivity, settings: SettingsStore, onResult: (Boolean) -> Unit) {
        if (!settings.hasPin()) {
            showSetPin(activity, settings, onResult)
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
                        onResult(true)
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        when (errorCode) {
                            BiometricPrompt.ERROR_USER_CANCELED,
                            BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                            BiometricPrompt.ERROR_CANCELED -> onResult(false)
                            else -> showPin(activity, settings, onResult)
                        }
                    }
                }
            )
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle(activity.getString(R.string.auth_title))
                .setSubtitle(activity.getString(R.string.auth_subtitle))
                .setAllowedAuthenticators(
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL
                )
                .build()
            try {
                prompt.authenticate(info)
            } catch (e: Exception) {
                showPin(activity, settings, onResult)
            }
        } else {
            showPin(activity, settings, onResult)
        }
    }

    /** دیالوگ رمز عبور */
    private fun showPin(activity: FragmentActivity, settings: SettingsStore, onResult: (Boolean) -> Unit) {
        val input = EditText(activity).apply {
            hint = activity.getString(R.string.auth_pin_hint)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            maxLines = 1
            setPadding(48, 24, 48, 24)
        }
        AlertDialog.Builder(activity)
            .setTitle(R.string.auth_title)
            .setView(input)
            .setCancelable(true)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val pin = input.text.toString()
                activity.lifecycleScope.launch {
                    val ok = withContext(Dispatchers.IO) { settings.verifyPin(pin) }
                    if (ok) {
                        ParentalGate.unlock()
                        onResult(true)
                    } else {
                        Toast.makeText(activity, R.string.auth_wrong, Toast.LENGTH_SHORT).show()
                        onResult(false)
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> onResult(false) }
            .show()
    }

    /** دیالوگ تعیین/تغییر رمز */
    fun showSetPin(activity: FragmentActivity, settings: SettingsStore, onResult: (Boolean) -> Unit) {
        val layout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val first = EditText(activity).apply {
            hint = activity.getString(R.string.pin_new_hint)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            maxLines = 1
        }
        val second = EditText(activity).apply {
            hint = activity.getString(R.string.pin_confirm_hint)
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            maxLines = 1
        }
        layout.addView(first)
        layout.addView(second)

        AlertDialog.Builder(activity)
            .setTitle(R.string.pin_new_title)
            .setView(layout)
            .setCancelable(true)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val a = first.text.toString()
                val b = second.text.toString()
                when {
                    a.length < 4 -> {
                        Toast.makeText(activity, R.string.pin_too_short, Toast.LENGTH_SHORT).show()
                        onResult(false)
                    }
                    a != b -> {
                        Toast.makeText(activity, R.string.pin_mismatch, Toast.LENGTH_SHORT).show()
                        onResult(false)
                    }
                    else -> {
                        activity.lifecycleScope.launch {
                            withContext(Dispatchers.IO) { settings.setPin(a) }
                            ParentalGate.unlock()
                            Toast.makeText(activity, R.string.pin_set, Toast.LENGTH_SHORT).show()
                            onResult(true)
                        }
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> onResult(false) }
            .show()
    }
}

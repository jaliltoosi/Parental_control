package ir.parentalcontrol.app.screen

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import ir.parentalcontrol.app.MainActivity
import ir.parentalcontrol.app.OnboardingActivity
import ir.parentalcontrol.app.R
import ir.parentalcontrol.app.ui.ParentalAuth
import ir.parentalcontrol.app.ui.Ui
import ir.parentalcontrol.app.util.applyDisplayNameToRecents
import ir.parentalcontrol.app.util.displayAppName
import ir.parentalcontrol.core.store.ChildProfile
import ir.parentalcontrol.core.store.SettingsStore
import ir.parentalcontrol.core.util.ShareUid
import ir.parentalcontrol.monitor.MonitorScheduler
import java.util.UUID

/**
 * صفحهٔ اصلی گوشی والدین: روی این گوشی هیچ پایشی انجام نمی‌شود.
 * فقط مدیریت فرزندان ذخیره‌شده، مشاهدهٔ زندهٔ صفحه (P2P روی Wi-Fi مشترک)،
 * گرفتن عکس/اسکرین‌شات و گالری خصوصی والدین در دسترس است.
 */
class ParentHomeActivity : AppCompatActivity() {

    private lateinit var settings: SettingsStore
    private lateinit var container: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // اطمینان از اینکه روی گوشی والدین هیچ سرویس پایشی اجرا نمی‌شود
        MonitorScheduler.stop(this)
        setContentView(R.layout.activity_parent_home)
        settings = SettingsStore(this)
        container = findViewById(R.id.containerParentChildren)
        findViewById<Button>(R.id.btnParentHomeBack).setOnClickListener { finish() }
        findViewById<Button>(R.id.btnParentHomeAddChild).setOnClickListener {
            editChildProfile(null)
        }
        findViewById<Button>(R.id.btnParentHomeReports).setOnClickListener {
            startActivity(Intent(this, ParentReportsActivity::class.java))
        }
        findViewById<Button>(R.id.btnParentHomeGallery).setOnClickListener {
            startActivity(Intent(this, PhotoGalleryActivity::class.java))
        }
        findViewById<Button>(R.id.btnParentChangeRole).setOnClickListener {
            requestRoleChange()
        }
        renderChildren()
    }

    /** تغییر نقش به فرزند فقط با رمز والدین (بدون بیومتریک) */
    private fun requestRoleChange() {
        ParentalAuth.authenticateWithPin(this, settings, R.string.auth_role_change_title) { ok ->
            if (!ok || isFinishing || isDestroyed) return@authenticateWithPin
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.change_role_title)
                .setMessage(R.string.role_change_confirm_child)
                .setPositiveButton(R.string.btn_change_role_child) { _, _ ->
                    switchToChildRole()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private fun switchToChildRole() {
        settings.deviceRole = SettingsStore.ROLE_CHILD
        val target = if (settings.onboardingDone) {
            MainActivity::class.java
        } else {
            OnboardingActivity::class.java
        }
        Ui.message(findViewById(R.id.parentHomeRoot), R.string.role_changed_child)
        startActivity(
            Intent(this, target)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }

    override fun onResume() {
        super.onResume()
        applyDisplayNameToRecents()
        findViewById<TextView>(R.id.txtParentHomeAppName).text = displayAppName()
        ParentalAuth.GateGuard.enforce(this)
        renderChildren()
    }

    private fun renderChildren() {
        container.removeAllViews()
        val children = settings.childProfiles()
        if (children.isEmpty()) {
            container.addView(TextView(this).apply {
                text = getString(R.string.children_empty)
                textSize = 12f
                setTextColor(ContextCompat.getColor(context, R.color.muted))
                setPadding(0, 8, 0, 8)
            })
            return
        }
        children.forEach { child ->
            val item = layoutInflater.inflate(R.layout.item_child_profile_parent, container, false)
            item.findViewById<TextView>(R.id.txtChildName).apply {
                text = child.name
                setOnClickListener { openChildViewer(child) }
            }
            item.findViewById<TextView>(R.id.txtChildInfo).text =
                getString(R.string.child_item_info, ShareUid.format(child.uid), child.username)
            item.findViewById<Button>(R.id.btnChildViewScreen).setOnClickListener {
                openChildViewer(child)
            }
            item.findViewById<Button>(R.id.btnChildReport).setOnClickListener {
                startActivity(
                    Intent(this, ParentReportsActivity::class.java)
                        .putExtra(ParentReportsActivity.EXTRA_CHILD_ID, child.id)
                )
            }
            item.findViewById<Button>(R.id.btnChildSettings).setOnClickListener {
                startActivity(
                    Intent(this, ChildConfigActivity::class.java)
                        .putExtra(ChildConfigActivity.EXTRA_CHILD_ID, child.id)
                )
            }
            item.findViewById<Button>(R.id.btnChildEdit).setOnClickListener { editChildProfile(child) }
            item.findViewById<Button>(R.id.btnChildDelete).setOnClickListener { confirmDeleteChild(child) }
            container.addView(item)
        }
    }

    private fun openChildViewer(child: ChildProfile) {
        startActivity(
            Intent(this, ParentViewerActivity::class.java)
                .putExtra(ParentViewerActivity.EXTRA_CHILD_ID, child.id)
        )
    }

    private fun editChildProfile(existing: ChildProfile?) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_child_profile, null)
        val nameLayout = dialogView.findViewById<TextInputLayout>(R.id.childNameLayout)
        val uidLayout = dialogView.findViewById<TextInputLayout>(R.id.childUidLayout)
        val userLayout = dialogView.findViewById<TextInputLayout>(R.id.childUserLayout)
        val passLayout = dialogView.findViewById<TextInputLayout>(R.id.childPassLayout)
        val nameInput = dialogView.findViewById<TextInputEditText>(R.id.childNameInput)
        val uidInput = dialogView.findViewById<TextInputEditText>(R.id.childUidInput)
        val userInput = dialogView.findViewById<TextInputEditText>(R.id.childUserInput)
        val passInput = dialogView.findViewById<TextInputEditText>(R.id.childPassInput)
        if (existing != null) {
            nameInput.setText(existing.name)
            uidInput.setText(ShareUid.format(existing.uid))
            userInput.setText(existing.username)
            passInput.setText(existing.password)
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(
                if (existing == null) R.string.child_dialog_add_title
                else R.string.child_dialog_edit_title
            )
            .setView(dialogView)
            .setPositiveButton(R.string.btn_save, null)
            .setNegativeButton(android.R.string.cancel, null)
            .show()

        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.setOnClickListener {
            val name = nameInput.text?.toString().orEmpty().trim()
            val uid = ShareUid.normalize(uidInput.text?.toString().orEmpty())
            val username = userInput.text?.toString().orEmpty().trim()
            val password = passInput.text?.toString().orEmpty()
            val nameOk = name.isNotEmpty()
            val uidOk = ShareUid.isValid(uid)
            val userOk = username.matches(Regex("^[A-Za-z0-9._-]{3,32}$"))
            val passOk = password.length >= 6
            nameLayout.error = if (nameOk) null else getString(R.string.child_name_required)
            uidLayout.error = if (uidOk) null else getString(R.string.viewer_invalid_address)
            userLayout.error = if (userOk) null else getString(R.string.parent_account_invalid_user)
            passLayout.error = if (passOk) null else getString(R.string.parent_account_invalid_pass)
            if (nameOk && uidOk && userOk && passOk) {
                settings.upsertChildProfile(
                    ChildProfile(
                        id = existing?.id ?: UUID.randomUUID().toString(),
                        name = name,
                        uid = uid,
                        username = username,
                        password = password
                    )
                )
                dialog.dismiss()
                renderChildren()
                Ui.message(findViewById(R.id.parentHomeRoot), R.string.child_profile_saved)
            }
        }
    }

    private fun confirmDeleteChild(child: ChildProfile) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.child_delete_title)
            .setMessage(getString(R.string.child_delete_confirm, child.name))
            .setPositiveButton(R.string.btn_child_delete) { _, _ ->
                settings.deleteChildProfile(child.id)
                renderChildren()
                Ui.message(findViewById(R.id.parentHomeRoot), R.string.child_deleted)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}

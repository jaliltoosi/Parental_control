package ir.parentalcontrol.app.ui

import android.content.Context
import android.view.View
import android.widget.TextView
import ir.parentalcontrol.app.R

/**
 * کارت «راهنمای این بخش» برای هر صفحهٔ اصلی (داشبورد، گزارش‌ها، هشدارها، تنظیمات).
 * توضیح کوتاه و قابل‌فهم از کاربرد بخش را نشان می‌دهد و با لمس سرِ کارت باز/بسته می‌شود.
 * وضعیت باز/بسته بودن هر بخش جداگانه در SharedPreferences عادی نگه داشته می‌شود.
 */
object SectionHelp {

    private const val PREFS = "ui_help_prefs"

    fun bind(
        root: View,
        key: String,
        titleRes: Int,
        bodyRes: Int,
        defaultExpanded: Boolean = true
    ) {
        val context = root.context
        val title = root.findViewById<TextView>(R.id.txtHelpTitle) ?: return
        val body = root.findViewById<TextView>(R.id.txtHelpBody) ?: return
        val toggle = root.findViewById<TextView>(R.id.txtHelpToggle) ?: return
        val header = root.findViewById<View>(R.id.helpHeader) ?: return

        title.text = context.getString(titleRes)
        body.text = context.getString(bodyRes)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        var expanded = prefs.getBoolean(key, defaultExpanded)

        fun apply() {
            body.visibility = if (expanded) View.VISIBLE else View.GONE
            toggle.text = context.getString(
                if (expanded) R.string.section_help_hide else R.string.section_help_show
            )
            header.contentDescription = context.getString(
                if (expanded) R.string.section_help_collapse else R.string.section_help_expand
            )
        }

        apply()
        header.setOnClickListener {
            expanded = !expanded
            prefs.edit().putBoolean(key, expanded).apply()
            apply()
        }
    }
}

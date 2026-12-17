package app.guard

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** Екран налаштувань на весь екран. Збирається кодом, бо пунктів буде багато й вони зміняться. */
class SettingsView(
    private val activity: Activity,
    private val look: Look,
    private val policy: Policy,
    private val actions: Actions,
) {
    interface Actions {
        fun close()
        fun lookChanged()
        fun pickWallpaper()
        fun changePassword()
        fun lockNow()
        fun deleteGuard()
        fun checkUpdates()
        fun pickLanguage()
        fun setBiometric(on: Boolean, done: () -> Unit)
    }

    private val density = activity.resources.displayMetrics.density
    private val muted = activity.getColor(R.color.muted)
    private val scroll = ScrollView(activity).apply { overScrollMode = View.OVER_SCROLL_NEVER }

    val view: View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        isClickable = true
        addView(header())
        addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    init {
        render()
    }

    fun render() {
        val y = scroll.scrollY
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(32))
        }

        body.addView(section(R.string.menu_settings))
        body.addView(card(Toggle.entries.map { toggle ->
            switchRow(activity.getString(toggle.label), null, policy.isOn(toggle)) { policy.set(toggle, it) }
        }))

        body.addView(section(R.string.menu_appearance))
        body.addView(card(listOf(
            paletteRow(R.string.pal_accent, look.accent) { look.accent = it },
            presetsRow(),
            paletteRow(R.string.pal_bg_top, look.bgTop) { look.bgTop = it },
            paletteRow(R.string.pal_bg_bottom, look.bgBottom) { look.bgBottom = it },
            paletteRow(R.string.pal_panel, look.panel) { look.panel = it },
        )))
        body.addView(spacer())
        body.addView(card(listOfNotNull(
            switchRow(activity.getString(R.string.glass_title), activity.getString(R.string.glass_desc), look.glass) {
                look.glass = it
                changed()
            },
            row(
                activity.getString(R.string.wallpaper_title),
                activity.getString(if (look.hasWallpaper) R.string.wallpaper_on else R.string.wallpaper_set),
            ) { actions.pickWallpaper() },
            if (look.hasWallpaper) {
                row(activity.getString(R.string.wallpaper_remove)) {
                    look.clearWallpaper()
                    changed()
                }
            } else {
                null
            },
            row(activity.getString(R.string.look_reset)) {
                look.reset()
                changed()
            },
        )))

        body.addView(section(R.string.sec_language))
        body.addView(card(listOf(
            row(activity.getString(R.string.language_title), Lang.name(activity)) { actions.pickLanguage() },
        )))

        body.addView(section(R.string.sec_updates))
        body.addView(card(listOf(
            switchRow(activity.getString(R.string.update_auto), null, Updater.isAuto(activity)) {
                Updater.setAuto(activity, it)
            },
            row(
                activity.getString(R.string.update_check),
                activity.getString(R.string.update_current, Updater.current(activity)),
            ) { actions.checkUpdates() },
        )))

        body.addView(section(R.string.sec_security))
        body.addView(card(listOf(
            row(activity.getString(R.string.menu_password)) { actions.changePassword() },
            switchRow(
                activity.getString(R.string.bio_setting_title),
                activity.getString(R.string.bio_setting_desc),
                FingerprintAuth.isEnabled(activity),
            ) { on -> actions.setBiometric(on) { render() } },
            row(activity.getString(R.string.menu_lock)) { actions.lockNow() },
            row(activity.getString(R.string.menu_delete), titleColor = activity.getColor(R.color.error)) { actions.deleteGuard() },
        )))

        scroll.removeAllViews()
        scroll.addView(body)
        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun changed() {
        actions.lookChanged()
        render()
    }

    private fun header(): View = LinearLayout(activity).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(56)
        setPadding(dp(8), 0, dp(8), 0)
        addView(
            ImageButton(activity).apply {
                setImageResource(R.drawable.ic_back)
                setBackgroundResource(attr(android.R.attr.selectableItemBackgroundBorderless))
                contentDescription = activity.getString(R.string.back)
                setOnClickListener { actions.close() }
            },
            LinearLayout.LayoutParams(dp(48), dp(48)),
        )
        addView(TextView(activity).apply {
            setText(R.string.settings_title)
            setTextColor(Color.WHITE)
            textSize = 20f
            setPadding(dp(8), 0, 0, 0)
        })
    }

    private fun section(title: Int): View = TextView(activity).apply {
        setText(title)
        isAllCaps = true
        setTextColor(look.accent)
        textSize = 13f
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(dp(28), dp(22), dp(16), dp(8))
    }

    private fun spacer(): View = View(activity).apply {
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(12))
    }

    private fun card(rows: List<View>): View = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        background = look.card()
        clipToOutline = true
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { setMargins(dp(16), 0, dp(16), 0) }
        rows.forEachIndexed { index, row ->
            if (index > 0) {
                addView(View(activity).apply { setBackgroundColor(0x14FFFFFF) }, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 1,
                ).apply { setMargins(dp(16), 0, 0, 0) })
            }
            addView(row)
        }
    }

    private fun row(
        title: String,
        subtitle: String? = null,
        trailing: View? = null,
        titleColor: Int = Color.WHITE,
        onClick: (() -> Unit)? = null,
    ): View {
        val row = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            if (onClick != null) {
                setBackgroundResource(attr(android.R.attr.selectableItemBackground))
                setOnClickListener { onClick() }
            }
        }
        val texts = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(activity).apply {
            text = title
            setTextColor(titleColor)
            textSize = 16f
        })
        if (subtitle != null) {
            texts.addView(TextView(activity).apply {
                text = subtitle
                setTextColor(muted)
                textSize = 13f
            })
        }
        row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        if (trailing != null) row.addView(trailing)
        return row
    }

    private fun switchRow(title: String, subtitle: String?, on: Boolean, onChange: (Boolean) -> Unit): View {
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        val toggle = Switch(activity).apply {
            isChecked = on
            thumbTintList = ColorStateList(states, intArrayOf(look.accent, 0xFFB0B4BE.toInt()))
            trackTintList = ColorStateList(states, intArrayOf(Look.alpha(look.accent, 0x80), 0x40FFFFFF))
            setOnCheckedChangeListener { _, checked -> onChange(checked) }
        }
        return row(title, subtitle, toggle) { toggle.toggle() }
    }

    private fun paletteRow(title: Int, color: Int, set: (Int) -> Unit): View =
        row(activity.getString(title), null, dot(color, 28)) {
            ColorPicker.show(activity, activity.getString(title), color) {
                set(it)
                changed()
            }
        }

    private fun presetsRow(): View {
        val line = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        Look.presets.forEach { color ->
            line.addView(dot(color, 34).apply {
                setOnClickListener {
                    look.accent = color
                    changed()
                }
            }, LinearLayout.LayoutParams(dp(34), dp(34)).apply { setMargins(dp(6), 0, dp(6), 0) })
        }
        return HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            addView(line)
        }
    }

    private fun dot(color: Int, size: Int): View = View(activity).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(dp(1).coerceAtLeast(1), 0x80FFFFFF.toInt())
        }
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }

    private fun attr(id: Int): Int {
        val value = TypedValue()
        activity.theme.resolveAttribute(id, value, true)
        return value.resourceId
    }

    private fun dp(value: Int) = (value * density).toInt()
}

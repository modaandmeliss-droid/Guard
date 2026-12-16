package app.guard

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView

/** Вибір довільного кольору трьома повзунками: відтінок, насиченість, яскравість. */
object ColorPicker {
    fun show(context: Context, title: String, initial: Int, onPick: (Int) -> Unit) {
        val density = context.resources.displayMetrics.density
        val hsv = FloatArray(3).also { Color.colorToHSV(initial, it) }

        val preview = View(context)
        fun paint() {
            preview.background = GradientDrawable().apply {
                setColor(Color.HSVToColor(hsv))
                cornerRadius = 16 * density
                setStroke(density.toInt().coerceAtLeast(1), 0x66FFFFFF)
            }
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (24 * density).toInt()
            setPadding(pad, (16 * density).toInt(), pad, 0)
        }
        root.addView(preview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (56 * density).toInt()))

        fun slider(label: Int, max: Int, value: Int, onChange: (Int) -> Unit) {
            root.addView(TextView(context).apply {
                setText(label)
                setPadding(0, (14 * density).toInt(), 0, 0)
            })
            root.addView(SeekBar(context).apply {
                this.max = max
                progress = value
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                        onChange(progress)
                        paint()
                    }

                    override fun onStartTrackingTouch(bar: SeekBar) = Unit
                    override fun onStopTrackingTouch(bar: SeekBar) = Unit
                })
            })
        }
        slider(R.string.color_hue, 360, hsv[0].toInt()) { hsv[0] = it.toFloat() }
        slider(R.string.color_saturation, 100, (hsv[1] * 100).toInt()) { hsv[1] = it / 100f }
        slider(R.string.color_brightness, 100, (hsv[2] * 100).toInt()) { hsv[2] = it / 100f }
        paint()

        AlertDialog.Builder(context)
            .setTitle(title)
            .setView(root)
            .setPositiveButton(android.R.string.ok) { _, _ -> onPick(Color.HSVToColor(hsv)) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}

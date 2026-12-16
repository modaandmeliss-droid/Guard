package app.guard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

/** Оформлення Guard: палітра, «скляний» режим і власний фон. */
class Look(private val context: Context) {
    private val prefs = context.getSharedPreferences("guard_settings", Context.MODE_PRIVATE)
    private val density = context.resources.displayMetrics.density
    private val wallpaperFile = File(context.filesDir, "wallpaper.jpg")

    var accent: Int
        get() = if (prefs.contains(ACCENT)) prefs.getInt(ACCENT, 0) else legacyAccent()
        set(value) = prefs.edit().putInt(ACCENT, value).apply()

    var bgTop: Int
        get() = prefs.getInt(BG_TOP, DEFAULT_TOP)
        set(value) = prefs.edit().putInt(BG_TOP, value).apply()

    var bgBottom: Int
        get() = prefs.getInt(BG_BOTTOM, DEFAULT_BOTTOM)
        set(value) = prefs.edit().putInt(BG_BOTTOM, value).apply()

    var panel: Int
        get() = prefs.getInt(PANEL, DEFAULT_PANEL)
        set(value) = prefs.edit().putInt(PANEL, value).apply()

    var glass: Boolean
        get() = prefs.getBoolean(GLASS, false)
        set(value) = prefs.edit().putBoolean(GLASS, value).apply()

    val hasWallpaper: Boolean
        get() = wallpaperFile.exists()

    fun reset() {
        prefs.edit().remove(ACCENT).remove("accent").remove(BG_TOP).remove(BG_BOTTOM).remove(PANEL).remove(GLASS).apply()
        clearWallpaper()
    }

    fun dp(value: Float): Float = value * density

    fun background() = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(bgTop, bgBottom))

    fun panel() = surface(28f, panel)

    fun pill() = surface(32f, mix(panel, Color.WHITE, 0.06f))

    fun card() = surface(20f, mix(panel, Color.WHITE, 0.05f))

    fun indicator() = accentSurface(26f)

    fun accentSurface(radiusDp: Float): GradientDrawable =
        if (glass) {
            GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(alpha(accent, 0xD0), alpha(accent, 0x80))).apply {
                cornerRadius = dp(radiusDp)
                setStroke(dp(1f).toInt().coerceAtLeast(1), 0x66FFFFFF)
            }
        } else {
            GradientDrawable().apply {
                setColor(accent)
                cornerRadius = dp(radiusDp)
            }
        }

    private fun surface(radiusDp: Float, color: Int): GradientDrawable =
        if (glass) {
            GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x3CFFFFFF, 0x14FFFFFF)).apply {
                cornerRadius = dp(radiusDp)
                setStroke(dp(1f).toInt().coerceAtLeast(1), 0x59FFFFFF)
            }
        } else {
            GradientDrawable().apply {
                setColor(color)
                cornerRadius = dp(radiusDp)
            }
        }

    fun saveWallpaper(uri: Uri): Boolean = try {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > MAX_SIDE) {
                val k = MAX_SIDE.toFloat() / longest
                decoder.setTargetSize(
                    (info.size.width * k).toInt().coerceAtLeast(1),
                    (info.size.height * k).toInt().coerceAtLeast(1),
                )
            }
        }
        FileOutputStream(wallpaperFile).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        true
    } catch (e: Exception) {
        false
    }

    fun loadWallpaper(): Bitmap? = if (hasWallpaper) BitmapFactory.decodeFile(wallpaperFile.path) else null

    fun clearWallpaper() {
        wallpaperFile.delete()
    }

    private fun legacyAccent(): Int = when (prefs.getString("accent", "purple")) {
        "blue" -> Color.rgb(65, 125, 220)
        "green" -> Color.rgb(55, 150, 105)
        "orange" -> Color.rgb(205, 120, 55)
        else -> Color.rgb(130, 95, 205)
    }

    companion object {
        private const val ACCENT = "accent_color"
        private const val BG_TOP = "bg_top"
        private const val BG_BOTTOM = "bg_bottom"
        private const val PANEL = "panel"
        private const val GLASS = "glass"
        private const val MAX_SIDE = 1920

        private val DEFAULT_TOP = Color.rgb(0x1D, 0x1E, 0x25)
        private val DEFAULT_BOTTOM = Color.rgb(0x0B, 0x0C, 0x0F)
        private val DEFAULT_PANEL = Color.rgb(0x16, 0x17, 0x1C)

        val presets = listOf(
            Color.rgb(130, 95, 205),
            Color.rgb(65, 125, 220),
            Color.rgb(40, 160, 170),
            Color.rgb(55, 150, 105),
            Color.rgb(205, 120, 55),
            Color.rgb(205, 70, 70),
            Color.rgb(214, 92, 150),
        )

        fun alpha(color: Int, a: Int): Int = (color and 0x00FFFFFF) or (a shl 24)

        private fun mix(from: Int, to: Int, t: Float): Int = Color.rgb(
            (Color.red(from) + (Color.red(to) - Color.red(from)) * t).toInt(),
            (Color.green(from) + (Color.green(to) - Color.green(from)) * t).toInt(),
            (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t).toInt(),
        )
    }
}

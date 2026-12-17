package app.guard

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View

/**
 * Матове скло: під панеллю малюється розмита копія фону (шматок, що лежить саме за нею),
 * зверху напівпрозорий відблиск і світла рамка.
 */
class GlassDrawable(
    private val look: Look,
    private val host: View,
    private val anchor: View,
    private val radius: Float,
) : Drawable() {
    private val clip = Path()
    private val rect = RectF()
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = 0x59FFFFFF
        strokeWidth = look.dp(1f).coerceAtLeast(1f)
    }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val hostPos = IntArray(2)
    private val anchorPos = IntArray(2)
    private val target = RectF()

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        rect.set(bounds)
        clip.reset()
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
        sheen.shader = LinearGradient(
            rect.left, rect.top, rect.left, rect.bottom,
            0x33FFFFFF, 0x0DFFFFFF, Shader.TileMode.CLAMP,
        )
    }

    override fun draw(canvas: Canvas) {
        val backdrop = look.backdrop
        if (backdrop != null && anchor.width > 0 && anchor.height > 0) {
            host.getLocationInWindow(hostPos)
            anchor.getLocationInWindow(anchorPos)
            target.set(0f, 0f, anchor.width.toFloat(), anchor.height.toFloat())
            canvas.save()
            canvas.clipPath(clip)
            canvas.translate((anchorPos[0] - hostPos[0]).toFloat(), (anchorPos[1] - hostPos[1]).toFloat())
            canvas.drawBitmap(backdrop, null, target, bitmapPaint)
            canvas.restore()
        }
        canvas.drawRoundRect(rect, radius, radius, sheen)
        val half = stroke.strokeWidth / 2
        canvas.drawRoundRect(rect.left + half, rect.top + half, rect.right - half, rect.bottom - half, radius, radius, stroke)
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

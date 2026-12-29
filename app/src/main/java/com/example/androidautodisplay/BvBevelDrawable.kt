package com.example.androidautodisplay

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/** Original BV dashboard surface: a solid rim, softly fading inner reflections. */
internal class BvBevelDrawable(
    private val face: Int,
    private val edge: Int,
    private val highlight: Int,
    private val radiusPx: Float,
    private val strokePx: Float
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val rim = RectF()
    private val clip = Path()
    private var gradients: List<LinearGradient> = emptyList()
    private var opacity = 255
    private var tintFilter: ColorFilter? = null

    private fun translucent(color: Int, alpha: Int) =
        Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        box.set(bounds)
        rim.set(box)
        rim.inset(strokePx / 2f, strokePx / 2f)
        clip.reset()
        clip.addRoundRect(box, radiusPx, radiusPx, Path.Direction.CW)
        val depth = (minOf(box.width(), box.height()) * 0.26f).coerceAtLeast(1f)
        gradients = listOf(
            LinearGradient(box.left, box.top, box.left, box.top + depth,
                intArrayOf(translucent(highlight, 120), translucent(highlight, 26), translucent(highlight, 0)),
                floatArrayOf(0f, 0.32f, 1f), Shader.TileMode.CLAMP),
            LinearGradient(box.left, box.top, box.left + depth, box.top,
                translucent(highlight, 52), translucent(highlight, 0), Shader.TileMode.CLAMP),
            LinearGradient(box.right, box.top, box.right - depth, box.top,
                translucent(highlight, 35), translucent(highlight, 0), Shader.TileMode.CLAMP),
            LinearGradient(box.left, box.bottom, box.left, box.bottom - depth,
                Color.argb(100, 0, 0, 0), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        )
    }

    override fun draw(canvas: Canvas) {
        if (box.isEmpty) return
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.color = face
        paint.alpha = opacity
        paint.colorFilter = tintFilter
        canvas.drawRoundRect(box, radiusPx, radiusPx, paint)
        val save = canvas.save()
        canvas.clipPath(clip)
        for (gradient in gradients) {
            paint.shader = gradient
            paint.alpha = opacity
            canvas.drawRect(box, paint)
        }
        canvas.restoreToCount(save)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = strokePx
        paint.color = edge
        paint.alpha = opacity
        canvas.drawRoundRect(rim, radiusPx, radiusPx, paint)
        paint.style = Paint.Style.FILL
    }

    override fun setAlpha(alpha: Int) { opacity = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { tintFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Android")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

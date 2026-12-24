package com.modosimples.launcher

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import kotlin.math.max

/**
 * "Aesthetic" backgrounds drawn in code (no images: the APK doesn't grow).
 * Everything is proportional to the size, so the same drawing works for the screen and the thumbnail.
 */
class ArtWallpaper(private val art: Art) : Drawable() {

    /** Blurred color blob: center (x, y) and radius as fractions of the size. */
    class Blob(val x: Float, val y: Float, val r: Float, val color: Int)

    sealed class Art {
        /** Base gradient with soft blobs on top ("mesh gradient"). */
        class Mesh(val top: Int, val bottom: Int, val blobs: List<Blob>) : Art()
        /** Minimalist "boho": sun and hills in earth tones. */
        class Boho(val sky: IntArray, val sun: Int, val hills: IntArray) : Art()
        /** Layers of dunes/waves, from the sky color to the closest one. */
        class Dunes(val sky: IntArray, val layers: IntArray) : Art()
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
    private val path = Path()

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        canvas.save()
        canvas.clipRect(b)
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        when (art) {
            is Art.Mesh -> drawMesh(canvas, art, w, h)
            is Art.Boho -> drawBoho(canvas, art, w, h)
            is Art.Dunes -> drawDunes(canvas, art, w, h)
        }
        canvas.restore()
    }

    private fun vertical(canvas: Canvas, colors: IntArray, w: Float, h: Float) {
        paint.shader = LinearGradient(0f, 0f, 0f, h, colors, null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
    }

    private fun drawMesh(canvas: Canvas, a: Art.Mesh, w: Float, h: Float) {
        vertical(canvas, intArrayOf(a.top, a.bottom), w, h)
        val big = max(w, h)
        for (blob in a.blobs) {
            val cx = blob.x * w
            val cy = blob.y * h
            val r = blob.r * big
            val clear = blob.color and 0x00FFFFFF
            // Three stops: the core stays solid and the edge fades out slowly, like a blur.
            paint.shader = RadialGradient(
                cx, cy, r, intArrayOf(blob.color, withAlpha(blob.color, 0.45f), clear),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, r, paint)
        }
        paint.shader = null
    }

    private fun drawBoho(canvas: Canvas, a: Art.Boho, w: Float, h: Float) {
        vertical(canvas, a.sky, w, h)
        paint.color = a.sun
        canvas.drawCircle(w * 0.62f, h * 0.56f, w * 0.26f, paint)
        // Hills: large arcs rising from the bottom edge, each one further in front.
        val hills = listOf(
            floatArrayOf(-0.25f, 0.70f, 0.95f),
            floatArrayOf(0.55f, 0.76f, 0.85f),
            floatArrayOf(0.05f, 0.86f, 1.05f),
        )
        hills.forEachIndexed { i, (x, y, r) ->
            paint.color = a.hills[i % a.hills.size]
            canvas.drawCircle(w * (x + r), h * y + w * r, w * r, paint)
        }
    }

    private fun drawDunes(canvas: Canvas, a: Art.Dunes, w: Float, h: Float) {
        vertical(canvas, a.sky, w, h)
        val n = a.layers.size
        for (i in 0 until n) {
            val base = h * (0.52f + 0.11f * i)
            val amp = h * (0.035f + 0.008f * i)
            val shift = if (i % 2 == 0) 0f else w * 0.5f
            path.reset()
            path.moveTo(0f, h)
            path.lineTo(0f, base)
            // Smooth curves from side to side.
            val step = w / 2f
            var x = 0f
            var up = (i % 2 == 0)
            while (x < w) {
                val cx = x + step / 2f + shift * 0.1f
                path.quadTo(cx, base + if (up) -amp * 2 else amp * 2, x + step, base)
                x += step
                up = !up
            }
            path.lineTo(w, h)
            path.close()
            paint.color = a.layers[i]
            canvas.drawPath(path, paint)
        }
    }

    private fun withAlpha(color: Int, f: Float) =
        Color.argb((Color.alpha(color) * f).toInt(), Color.red(color), Color.green(color), Color.blue(color))

    override fun onBoundsChange(bounds: Rect) = invalidateSelf()
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.OPAQUE
}

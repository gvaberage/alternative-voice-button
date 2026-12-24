package com.gvaberage.voicebutton

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The outline of a wobbling circle: calm and round in silence, bigger and more uneven with a louder voice. */
object Blob {
    const val POINTS = 72
    /** The outline never goes further than this many button radii from the center. */
    const val MAX_RADIUS = 2.3f

    /** Radius at [angle], in button radii. [layer] makes the two blobs differ. */
    fun radius(angle: Float, amp: Float, phase: Float, layer: Int): Float {
        val turn = if (layer == 0) 1f else -1f
        val wave = 0.50f * sin(2 * angle + turn * phase) +
            0.33f * sin(3 * angle - turn * phase * 1.3f + layer * 2f) +
            0.17f * sin(5 * angle + turn * phase * 1.9f + layer * 4f)
        val size = if (layer == 0) 1.12f + 0.75f * amp else 1.06f + 0.45f * amp
        return size * (1f + (0.03f + 0.17f * amp) * wave)
    }
}

/** Draws the blobs behind the button. Lives in its own window that takes no touches, so keys under it still work. */
class BlobView(context: Context, private val buttonRadius: Float) : View(context) {
    var active = false
        set(value) {
            field = value
            if (!value) target = 0f
            lastFrame = 0L
            invalidate()
        }
    private var target = 0f
    private var amp = 0f
    private var phase = 0f
    private var lastFrame = 0L
    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun setLevel(level: Float) { target = level.coerceIn(0f, 1f) }

    override fun onDraw(canvas: Canvas) {
        if (!active) return
        val now = System.nanoTime()
        val dt = if (lastFrame == 0L) 0.016f else ((now - lastFrame) / 1e9f).coerceAtMost(0.05f)
        lastFrame = now
        // Rises fast with the voice, falls back softly.
        amp += (target - amp) * (dt * if (target > amp) 14f else 5f).coerceAtMost(1f)
        phase += dt * (1.2f + 5f * amp)
        drawBlob(canvas, 0, 0x4DE53935)
        drawBlob(canvas, 1, 0x73E53935)
        postInvalidateOnAnimation()
    }

    private fun drawBlob(canvas: Canvas, layer: Int, color: Int) {
        val cx = width / 2f
        val cy = height / 2f
        path.rewind()
        for (i in 0 until Blob.POINTS) {
            val a = (2 * PI * i / Blob.POINTS).toFloat()
            val r = buttonRadius * Blob.radius(a, amp, phase, layer)
            val x = cx + r * cos(a)
            val y = cy + r * sin(a)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        paint.color = color
        canvas.drawPath(path, paint)
    }
}

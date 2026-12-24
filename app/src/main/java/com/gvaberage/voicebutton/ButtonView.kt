package com.gvaberage.voicebutton

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/** Round button: green mic = ready, red square = recording (see [BlobView] around it), spinner = recognizing. */
class ButtonView(context: Context) : View(context) {
    companion object { const val RADIUS = 0.40f } // of the view's width

    enum class State { IDLE, RECORDING, WORKING }

    var state = State.IDLE
        set(value) {
            field = value
            contentDescription = when (value) {
                State.IDLE -> "Диктовать"
                State.RECORDING -> "Закончить диктовку"
                State.WORKING -> "Распознаю"
            }
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mic = context.getDrawable(R.drawable.ic_mic)!!

    init { state = State.IDLE }

    override fun onDraw(canvas: Canvas) {
        val c = width / 2f
        val r = width * RADIUS
        paint.style = Paint.Style.FILL
        paint.color = when (state) {
            State.IDLE -> context.getColor(R.color.brand)
            State.RECORDING -> 0xFFE53935.toInt()
            State.WORKING -> 0xFF5F6368.toInt()
        }
        canvas.drawCircle(c, c, r, paint)
        when (state) {
            State.IDLE -> {
                val s = (r * 0.62f).toInt()
                mic.setBounds(c.toInt() - s, c.toInt() - s, c.toInt() + s, c.toInt() + s)
                mic.draw(canvas)
            }
            State.RECORDING -> {
                paint.color = -1
                val s = r * 0.36f
                canvas.drawRoundRect(c - s, c - s, c + s, c + s, s * 0.3f, s * 0.3f, paint)
            }
            State.WORKING -> {
                paint.color = -1
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = r * 0.16f
                val s = r * 0.5f
                val angle = (System.currentTimeMillis() % 900) * 0.4f
                canvas.drawArc(c - s, c - s, c + s, c + s, angle, 270f, false, paint)
                postInvalidateOnAnimation()
            }
        }
    }
}

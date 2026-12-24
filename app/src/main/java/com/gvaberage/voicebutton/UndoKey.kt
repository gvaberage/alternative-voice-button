package com.gvaberage.voicebutton

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import kotlin.math.abs

/**
 * Undo key to the left of the mic, over the last shortcut of Gboard's toolbar. Holding it opens Redo above,
 * the way a letter opens its variants: release to redo, slide away to change your mind. Can be dragged like the mic.
 */
class UndoKey(
    private val context: Context,
    private val wm: WindowManager,
    private val params: WindowManager.LayoutParams,
    private val popupParams: WindowManager.LayoutParams,
    private val onUndo: () -> Unit,
    private val onRedo: () -> Unit,
) {
    private val prefs = context.getSharedPreferences("undo", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val key = KeyView(context, R.drawable.ic_undo, "Отменить")
    private val popup = KeyView(context, R.drawable.ic_redo, "Вернуть")
    private var shown = false
    private var popupShown = false
    private var dragging = false
    private var keyboard = Rect()

    init { setUpTouch() }

    /** [mic] is where the mic button is now: by default the key lines up with it. */
    fun show(kb: Rect, mic: WindowManager.LayoutParams) {
        if (dragging || popupShown) return
        keyboard = Rect(kb)
        val oldX = params.x; val oldY = params.y
        if (prefs.contains("right")) {
            params.x = kb.right - prefs.getInt("right", 0)
            params.y = kb.top + prefs.getInt("top", 0)
        } else {
            params.x = mic.x - slotWidth(kb, mic)
            params.y = mic.y
        }
        val screen = wm.maximumWindowMetrics.bounds
        params.x = params.x.coerceIn(0, screen.width() - params.width)
        params.y = params.y.coerceIn(0, screen.height() - params.height)
        if (!shown) { wm.addView(key, params); shown = true }
        else if (params.x != oldX || params.y != oldY) wm.updateViewLayout(key, params)
    }

    fun hide() {
        hidePopup()
        if (shown) { wm.removeView(key); shown = false }
        dragging = false
    }

    /** Gboard's toolbar has 7 evenly spaced icons; the first and the last are equally far from the edges. */
    private fun slotWidth(kb: Rect, mic: WindowManager.LayoutParams): Int {
        val margin = (kb.right - mic.x - mic.width / 2).takeIf { it in 0..mic.width } ?: (mic.width / 2)
        return (kb.width() - 2 * margin) / 6
    }

    private fun showPopup() {
        popupParams.x = params.x + (params.width - popupParams.width) / 2
        popupParams.y = params.y - popupParams.height
        popup.lit = true
        wm.addView(popup, popupParams)
        popupShown = true
    }

    private fun hidePopup() {
        main.removeCallbacksAndMessages(null)
        if (popupShown) { wm.removeView(popup); popupShown = false }
    }

    private fun setUpTouch() {
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        key.setOnClickListener {
            key.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onUndo()
        }
        key.setOnTouchListener { v, e ->
            val dx = e.rawX - downX; val dy = e.rawY - downY
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y
                    key.lit = true
                    main.postDelayed({
                        key.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        showPopup()
                    }, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    if (popupShown) {
                        // Redo stays chosen on the key, on the popup and a little around them.
                        popup.lit = abs(dx) < params.width && dy < params.height && dy > -2.2f * params.height
                    } else {
                        if (!dragging && (abs(dx) > slop || abs(dy) > slop)) {
                            dragging = true
                            main.removeCallbacksAndMessages(null)
                        }
                        if (dragging && shown) {
                            params.x = startX + dx.toInt()
                            params.y = startY + dy.toInt()
                            wm.updateViewLayout(key, params)
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val up = e.actionMasked == MotionEvent.ACTION_UP
                    val redo = popupShown && popup.lit && up
                    val tap = !popupShown && !dragging && up
                    if (dragging) {
                        prefs.edit().putInt("right", keyboard.right - params.x).putInt("top", params.y - keyboard.top).apply()
                    }
                    key.lit = false
                    dragging = false
                    hidePopup()
                    if (redo) onRedo() else if (tap) v.performClick()
                }
            }
            true
        }
    }
}

/** A round key in the keyboard's neutral colors; opaque, because it covers an icon of the keyboard. */
private class KeyView(context: Context, icon: Int, label: String) : View(context) {
    var lit = false
        set(value) { if (field != value) { field = value; invalidate() } }
    private val drawable = context.getDrawable(icon)!!.mutate()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init { contentDescription = label }

    override fun onDraw(canvas: Canvas) {
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val c = width / 2f
        val r = width * ButtonView.RADIUS
        paint.color = when {
            lit -> context.getColor(R.color.brand)
            night -> 0xFF303134.toInt()
            else -> 0xFFE3E5E8.toInt()
        }
        canvas.drawCircle(c, c, r, paint)
        drawable.setTint(if (lit || night) 0xFFF1F3F4.toInt() else 0xFF3C4043.toInt())
        val s = (r * 0.58f).toInt()
        drawable.setBounds(c.toInt() - s, c.toInt() - s, c.toInt() + s, c.toInt() + s)
        drawable.draw(canvas)
    }
}

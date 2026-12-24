package com.gvaberage.voicebutton

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.widget.TextView

/** The bubble above the keyboard with the text heard so far. Shows the last few lines when the text is long. */
class CaptionView(context: Context) : TextView(context) {
    init {
        val d = resources.displayMetrics.density
        setPadding((14 * d).toInt(), (10 * d).toInt(), (14 * d).toInt(), (10 * d).toInt())
        textSize = 16f
        maxLines = 4
        setTextColor(-1)
        background = GradientDrawable().apply {
            setColor(0xF0202124.toInt())
            cornerRadius = 16 * d
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val visible = height - paddingTop - paddingBottom
        scrollTo(0, ((layout?.height ?: 0) - visible).coerceAtLeast(0))
    }
}

package com.gvaberage.voicebutton

import android.content.Context

/** What the user chooses on the app's screen. */
object Settings {
    const val UNDO_KEY = "undoKey"
    const val LOWERCASE = "lowercase"

    fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)!!
    fun undoKey(context: Context) = prefs(context).getBoolean(UNDO_KEY, true)
    fun lowercase(context: Context) = prefs(context).getBoolean(LOWERCASE, false)
}

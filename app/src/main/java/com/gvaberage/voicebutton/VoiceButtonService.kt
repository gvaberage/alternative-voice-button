package com.gvaberage.voicebutton

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import kotlin.math.abs

/**
 * Shows the mic button while any keyboard is open and types the recognized text into the focused field.
 * It is an accessibility service because only those may draw over the keyboard and type into other apps.
 */
class VoiceButtonService : AccessibilityService(), Dictation.Listener {
    private val main = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("button", MODE_PRIVATE) }
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private lateinit var recognizer: Recognizer
    private lateinit var button: ButtonView
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var blob: BlobView
    private lateinit var blobParams: WindowManager.LayoutParams
    private lateinit var caption: CaptionView
    private lateinit var captionParams: WindowManager.LayoutParams
    private var attached = false
    private var captionShown = false
    private var keyboard: Rect? = null
    private var dictation: Dictation? = null
    private var target: String? = null
    private var dragging = false
    private val refresh = Runnable { update() }

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (button.state == ButtonView.State.RECORDING) finishRecording()
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onServiceConnected() {
        recognizer = Recognizer(this)
        button = ButtonView(this)
        val size = dp(52)
        params = overlay(size, size, touchable = true)
        val radius = size * ButtonView.RADIUS
        val blobSize = (radius * Blob.MAX_RADIUS * 2).toInt()
        blob = BlobView(this, radius)
        blobParams = overlay(blobSize, blobSize, touchable = false)
        caption = CaptionView(this)
        captionParams = overlay(0, WindowManager.LayoutParams.WRAP_CONTENT, touchable = false)
            .apply { gravity = Gravity.BOTTOM or Gravity.LEFT }
        setUpTouch()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("rec", "Запись голоса", NotificationManager.IMPORTANCE_LOW)
        )
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
        update()
    }

    private fun overlay(width: Int, height: Int, touchable: Boolean) = WindowManager.LayoutParams(
        width, height,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            (if (touchable) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE),
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
    }

    override fun onDestroy() {
        if (::recognizer.isInitialized) {
            runCatching { unregisterReceiver(screenOff) }
            dictation?.cancel()
            hideLive()
            if (attached) { wm.removeView(button); wm.removeView(blob) }
            recognizer.shutdown()
        }
        super.onDestroy()
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent) = scheduleUpdate()

    private fun scheduleUpdate() {
        main.removeCallbacks(refresh)
        main.postDelayed(refresh, 60)
    }

    // --- Showing and placing the button ---

    private fun update() {
        if (dragging) return // moving the button itself triggers window events
        val ime = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        keyboard = ime?.let { w -> Rect().also { w.getBoundsInScreen(it) } }?.takeIf { it.height() > dp(80) }
        val busy = button.state != ButtonView.State.IDLE
        val show = busy || (keyboard != null && !isPasswordField())
        if (show) {
            // While busy the button stays put even if the keyboard goes away.
            val oldX = params.x; val oldY = params.y
            keyboard?.let { place(it) }
            if (!attached) {
                placeLive()
                wm.addView(blob, blobParams) // first, so that the button is on top of it
                wm.addView(button, params)
                attached = true
            }
            else if (params.x != oldX || params.y != oldY) wm.updateViewLayout(button, params)
            moveLive()
        } else if (attached) {
            wm.removeView(button)
            wm.removeView(blob)
            attached = false
        }
    }

    /** The place is kept relative to the keyboard's top right corner. By default it covers Gboard's own mic. */
    private fun place(kb: Rect) {
        val screen = wm.maximumWindowMetrics.bounds
        params.x = (kb.right - prefs.getInt("right", dp(52))).coerceIn(0, screen.width() - params.width)
        params.y = (kb.top + prefs.getInt("top", -dp(2))).coerceIn(0, screen.height() - params.height)
    }

    // --- Live feedback: the blob around the button and the caption above the keyboard ---

    private fun showLive() {
        caption.text = "Говори…"
        placeLive()
        if (!captionShown) { wm.addView(caption, captionParams); captionShown = true }
        blob.active = true
    }

    private fun hideLive() {
        blob.active = false
        if (captionShown) { wm.removeView(caption); captionShown = false }
    }

    private fun moveLive() {
        val before = listOf(blobParams.x, blobParams.y, captionParams.x, captionParams.y, captionParams.width)
        placeLive()
        if (before == listOf(blobParams.x, blobParams.y, captionParams.x, captionParams.y, captionParams.width)) return
        if (attached) wm.updateViewLayout(blob, blobParams)
        if (captionShown) wm.updateViewLayout(caption, captionParams)
    }

    private fun placeLive() {
        blobParams.x = params.x + (params.width - blobParams.width) / 2
        blobParams.y = params.y + (params.height - blobParams.height) / 2
        val screen = wm.maximumWindowMetrics.bounds
        val left = keyboard?.left ?: 0
        val width = keyboard?.width() ?: screen.width()
        captionParams.x = left + dp(8)
        captionParams.width = width - dp(16)
        // Above the keyboard, and above the blob if it sticks out over the keyboard's edge.
        val top = keyboard?.top ?: blobParams.y
        val blobInTheWay = blobParams.y < top && blobParams.y + blobParams.height > top - dp(60)
        captionParams.y = screen.height() - (if (blobInTheWay) blobParams.y else top) + dp(4)
    }

    private fun setUpTouch() {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        var moved = false; var held = false
        val hold = Runnable {
            if (button.state == ButtonView.State.RECORDING) {
                held = true
                button.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                cancelRecording()
            }
        }
        button.setOnClickListener { onTap() }
        button.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y
                    moved = false; held = false
                    main.postDelayed(hold, 700)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (!moved && !held && (abs(dx) > slop || abs(dy) > slop)) {
                        moved = true
                        dragging = true
                        main.removeCallbacks(hold)
                    }
                    if (moved) {
                        params.x = startX + dx.toInt()
                        params.y = startY + dy.toInt()
                        if (attached) wm.updateViewLayout(button, params)
                        moveLive()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(hold)
                    dragging = false
                    if (moved) {
                        keyboard?.let {
                            prefs.edit().putInt("right", it.right - params.x).putInt("top", params.y - it.top).apply()
                        }
                        scheduleUpdate()
                    } else if (!held && e.actionMasked == MotionEvent.ACTION_UP) v.performClick()
                }
            }
            true
        }
    }

    // --- Dictation ---

    private fun onTap() {
        when (button.state) {
            ButtonView.State.IDLE -> startRecording()
            ButtonView.State.RECORDING -> finishRecording()
            ButtonView.State.WORKING -> {}
        }
    }

    private fun startRecording() {
        val micOk = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!micOk || SpeechModel.state(this) != SpeechModel.State.READY) {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        try {
            // Android mutes the microphone for apps that aren't on screen unless they say openly that they record.
            startForeground(
                1,
                Notification.Builder(this, "rec").setSmallIcon(R.drawable.ic_mic)
                    .setContentTitle("Идёт диктовка").build(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } catch (e: Exception) {
            Log.w("VoiceButton", "startForeground refused", e) // recording may still work; silence is detected
        }
        target = fieldId()
        button.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        button.state = ButtonView.State.RECORDING
        showLive()
        dictation = Dictation(this, recognizer, this).also { it.start() }
    }

    private fun finishRecording() {
        button.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        button.state = ButtonView.State.WORKING
        blob.active = false
        dictation?.stop()
    }

    private fun cancelRecording() {
        dictation?.cancel()
        toast("Диктовка отменена")
        idle()
    }

    private fun idle() {
        dictation = null
        hideLive()
        stopForeground(STOP_FOREGROUND_REMOVE)
        button.state = ButtonView.State.IDLE
        scheduleUpdate()
    }

    override fun onLevel(level: Float) = blob.setLevel(level)

    override fun onPreview(text: String) { caption.text = text }

    override fun onDone(text: String, error: String?) {
        idle()
        if (text.isBlank()) {
            toast(error ?: "Ничего не расслышал")
            return
        }
        if (error != null) toast("$error, вставляю то, что есть")
        // Never type into a field other than the one the dictation was started in.
        if (fieldId() != target || !insert(text)) {
            copy(text)
            toast("Текст в буфере обмена")
        }
    }

    // --- The text field ---

    private fun editor(): EditorInfo? =
        if (Build.VERSION.SDK_INT >= 33) inputMethod?.currentInputEditorInfo else null

    private fun focusedNode(): AccessibilityNodeInfo? = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)

    private fun fieldId(): String? =
        editor()?.let { "${it.packageName}/${it.fieldId}" }
            ?: focusedNode()?.let { "${it.packageName}/${it.viewIdResourceName}" }

    private fun isPasswordField(): Boolean {
        val type = editor()?.inputType ?: return focusedNode()?.isPassword == true
        val variation = type and InputType.TYPE_MASK_VARIATION
        return when (type and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    private fun insert(text: String): Boolean {
        if (Build.VERSION.SDK_INT >= 33) {
            val connection = inputMethod?.currentInputConnection
            if (connection != null) {
                val around = connection.getSurroundingText(1, 0, 0)
                val before = around?.let { it.text.getOrNull(it.selectionStart - 1) }
                connection.commitText(spaced(before, text), 1, null)
                return true
            }
        }
        // Older Android or an app without a proper connection: paste. The text also stays in the clipboard.
        copy(text)
        return focusedNode()?.performAction(AccessibilityNodeInfo.ACTION_PASTE) == true
    }

    private fun spaced(before: Char?, text: String) =
        if (before == null || before.isWhitespace() || before in "([{«\"") text else " $text"

    private fun copy(text: String) =
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Диктовка", text))

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    @android.annotation.TargetApi(33)
    override fun onCreateInputMethod(): InputMethod = object : InputMethod(this) {
        override fun onStartInput(attribute: EditorInfo, restarting: Boolean) = scheduleUpdate()
        override fun onFinishInput() = scheduleUpdate()
    }
}

package com.gvaberage.voicebutton

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings as SystemSettings
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** Three setup steps, the settings and a field to try the button in. */
class MainActivity : Activity() {
    private lateinit var mic: Button
    private lateinit var model: Button
    private lateinit var service: Button
    private val main = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { refresh(); main.postDelayed(this, 1000) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (20 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        fun text(s: String) = column.addView(TextView(this).apply { text = s; textSize = 15f; setPadding(0, pad / 2, 0, pad / 2) })
        fun button(onClick: () -> Unit) = Button(this).apply {
            isAllCaps = false
            setOnClickListener { onClick() }
            column.addView(this)
        }
        text("Кнопка микрофона появляется вместе с клавиатурой. Нажми, говори, нажми ещё раз: текст со знаками препинания встанет туда, где курсор.")
        mic = button { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1) }
        model = button { SpeechModel.download(this); refresh() }
        service = button { startActivity(Intent(SystemSettings.ACTION_ACCESSIBILITY_SETTINGS)) }
        text("Если Android пишет «Настройка ограничена»: открой сведения о приложении, меню ⋮ вверху справа, «Разрешить ограниченные настройки», потом вернись к шагу 3.")
        button {
            startActivity(Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }.text = "Сведения о приложении"
        fun switch(label: String, key: String, on: Boolean) = Switch(this).apply {
            text = label
            textSize = 15f
            isChecked = on
            setPadding(0, pad / 2, 0, pad / 2)
            setOnCheckedChangeListener { _, checked -> Settings.prefs(this@MainActivity).edit().putBoolean(key, checked).apply() }
            column.addView(this)
        }
        text("Настройки")
        if (Build.VERSION.SDK_INT >= 33) { // the key doesn't work on older Android
            switch("Кнопка «Отменить» рядом с микрофоном", Settings.UNDO_KEY, Settings.undoKey(this))
        }
        switch("Начинать предложения с маленькой буквы", Settings.LOWERCASE, Settings.lowercase(this))
        text("Имена, фамилии и названия останутся с большой. Редкие телефон может не узнать.")
        text("Проверить здесь:")
        column.addView(EditText(this).apply { hint = "Нажми сюда"; minLines = 3 })
        text("Перетащить кнопку можно пальцем, место запомнится. Долгое нажатие во время записи отменяет диктовку. В полях паролей кнопки нет.")
        val scroll = ScrollView(this).apply { addView(column) }
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
            v.setPadding(i.left, i.top, i.right, i.bottom)
            WindowInsets.CONSUMED
        }
        setContentView(scroll)
    }

    override fun onResume() { super.onResume(); tick.run() }
    override fun onPause() { super.onPause(); main.removeCallbacks(tick) }

    private fun refresh() {
        val micOk = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        mic.text = if (micOk) "✓ 1. Микрофон разрешён" else "1. Разрешить микрофон"
        mic.isEnabled = !micOk
        val state = SpeechModel.state(this)
        model.text = when (state) {
            SpeechModel.State.READY -> "✓ 2. Модель скачана"
            SpeechModel.State.DOWNLOADING -> "2. Скачиваю модель: ${(SpeechModel.progress(this) * 100).toInt()}%"
            SpeechModel.State.MISSING -> "2. Скачать модель (215 МБ)"
        }
        model.isEnabled = state == SpeechModel.State.MISSING
        val enabled = SystemSettings.Secure.getString(contentResolver, SystemSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            .split(':').any { ComponentName.unflattenFromString(it) == ComponentName(this, VoiceButtonService::class.java) }
        service.text = if (enabled) "✓ 3. Кнопка включена" else "3. Включить кнопку в спец. возможностях"
    }
}

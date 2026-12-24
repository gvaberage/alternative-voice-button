package com.gvaberage.voicebutton

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import java.io.File

/**
 * The speech recognition model lives outside the APK: it is downloaded once (~215 MB)
 * into the app's storage and survives app updates, so updates stay small.
 *
 * Model: GigaAM v3 CTC with punctuation (Russian, by Sber, MIT license), converted for sherpa-onnx.
 */
object SpeechModel {
    private const val BASE =
        "https://huggingface.co/csukuangfj/sherpa-onnx-nemo-ctc-punct-giga-am-v3-russian-2025-12-16/resolve/main/"
    private const val DIR = "gigaam-v3-ctc-punct"

    /** Remote name to expected size in bytes; a wrong size means an unfinished or broken download. */
    private val FILES = mapOf(
        "model.int8.onnx" to 224_893_661L,
        "tokens.txt" to 2_007L,
    )

    enum class State { MISSING, DOWNLOADING, READY }

    private fun dir(context: Context) = File(context.getExternalFilesDir(null), "models/$DIR")
    fun modelFile(context: Context) = File(dir(context), "model.int8.onnx")
    fun tokensFile(context: Context) = File(dir(context), "tokens.txt")

    private fun prefs(context: Context) = context.getSharedPreferences("model", Context.MODE_PRIVATE)

    fun state(context: Context): State {
        if (FILES.all { (name, size) -> File(dir(context), name).length() == size }) return State.READY
        val dm = context.getSystemService(DownloadManager::class.java)
        val ids = prefs(context).getStringSet("downloads", emptySet())!!.map { it.toLong() }
        if (ids.isEmpty()) return State.MISSING
        dm.query(DownloadManager.Query().setFilterById(*ids.toLongArray())).use { c ->
            while (c.moveToNext()) {
                val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                if (status == DownloadManager.STATUS_FAILED) return State.MISSING
                if (status != DownloadManager.STATUS_SUCCESSFUL) return State.DOWNLOADING
            }
        }
        return State.MISSING
    }

    /** Progress 0..1 while downloading. */
    fun progress(context: Context): Float {
        val dm = context.getSystemService(DownloadManager::class.java)
        val ids = prefs(context).getStringSet("downloads", emptySet())!!.map { it.toLong() }
        if (ids.isEmpty()) return 0f
        var done = 0L
        dm.query(DownloadManager.Query().setFilterById(*ids.toLongArray())).use { c ->
            while (c.moveToNext()) {
                done += c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            }
        }
        return (done.toFloat() / FILES.values.sum()).coerceIn(0f, 1f)
    }

    /**
     * Android's DownloadManager does the download: it survives the app being closed,
     * resumes after network drops and shows its own progress notification.
     */
    fun download(context: Context) {
        val dm = context.getSystemService(DownloadManager::class.java)
        dir(context).mkdirs()
        val ids = FILES.keys.map { name ->
            File(dir(context), name).delete()
            dm.enqueue(
                DownloadManager.Request(Uri.parse(BASE + name))
                    .setTitle("Alternative Voice Button: модель распознавания речи")
                    .setDestinationInExternalFilesDir(context, null, "models/$DIR/$name")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            ).toString()
        }.toSet()
        prefs(context).edit().putStringSet("downloads", ids).apply()
    }
}

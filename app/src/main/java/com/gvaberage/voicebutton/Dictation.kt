package com.gvaberage.voicebutton

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.math.log10
import kotlin.math.sqrt

/** Keeps the model in memory between dictations and frees it after a few idle minutes. */
class Recognizer(private val context: Context) {
    companion object {
        const val SAMPLE_RATE = 16_000
        private const val KEEP_MS = 3 * 60_000L
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var engine: OfflineRecognizer? = null // touched only on the worker
    private val unload = Runnable { worker.execute { engine?.release(); engine = null } }

    /**
     * Everything runs on one thread, in order: load, then chunks, then the final callback.
     * After [shutdown] it does nothing: a dictation may still be winding down when the service is turned off.
     */
    fun post(block: () -> Unit) {
        main.removeCallbacks(unload)
        try { worker.execute(block) } catch (e: RejectedExecutionException) { Log.w("VoiceButton", "already shut down") }
    }

    fun releaseLater() {
        main.removeCallbacks(unload)
        if (!worker.isShutdown) main.postDelayed(unload, KEEP_MS)
    }

    fun shutdown() {
        main.removeCallbacks(unload)
        unload.run()
        worker.shutdown()
    }

    fun load(): OfflineRecognizer = engine ?: OfflineRecognizer(
        config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 64, dither = 0f),
            modelConfig = OfflineModelConfig(
                nemo = OfflineNemoEncDecCtcModelConfig(model = SpeechModel.modelFile(context).path),
                tokens = SpeechModel.tokensFile(context).path,
                numThreads = 4,
            ),
        )
    ).also { engine = it }

    fun recognize(samples: FloatArray): String {
        val e = load()
        val stream = e.createStream()
        try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            e.decode(stream)
            return e.getResult(stream).text.trim()
        } finally {
            stream.release()
        }
    }
}

/**
 * One dictation. The microphone is read on its own thread; speech is cut at pauses and the pieces
 * are recognized while the user is still talking, so the wait at the end doesn't grow with length.
 */
class Dictation(private val context: Context, private val recognizer: Recognizer, private val listener: Listener) {
    /** All calls arrive on the main thread. */
    interface Listener {
        fun onLevel(level: Float)
        /** Everything heard so far, updated while the user is talking. The latest words may still change. */
        fun onPreview(text: String)
        /** [text] is what was recognized, possibly empty; [error] is set if part of it was lost. */
        fun onDone(text: String, error: String?)
    }

    private companion object {
        const val FRAME = Recognizer.SAMPLE_RATE / 20 // 50 ms
        const val SOFT_FRAMES = 240  // from 12 s on, cut at the first pause
        const val HARD_FRAMES = 480  // at 24 s, cut at the quietest spot of the last 10 s
        const val PAUSE_FRAMES = 8
        const val MIN_PREVIEW_GAP_MS = 400L
    }

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = true
    @Volatile private var cancelled = false

    // Live preview: the unfinished piece is recognized again and again, one run at a time.
    @Volatile private var previewBusy = false
    @Volatile private var nextPreviewAt = 0L
    private var heardSincePreview = false // mic thread only

    // Touched only on the recognizer's worker thread.
    private val parts = ArrayList<Part>()
    private var error: String? = null
    private var names: Names? = null

    fun start() {
        val lowercase = Settings.lowercase(context)
        recognizer.post {
            if (lowercase) guarded { names = Names.get(context) }
            guarded { recognizer.load() }
        }
        Thread({ record() }, "mic").start()
    }

    fun stop() { running = false }

    fun cancel() { cancelled = true; running = false }

    private fun record() {
        try {
            val source = openSource()
            try { readLoop(source) } finally { source.close() }
        } catch (t: Throwable) {
            Log.e("VoiceButton", "recording failed", t)
            recognizer.post { error = error ?: "Микрофон недоступен" }
        }
        recognizer.post {
            val text = Joiner.join(parts, names = names)
            val err = error
            main.post {
                recognizer.releaseLater()
                if (!cancelled) listener.onDone(text, err)
            }
        }
    }

    private fun readLoop(source: Source) {
        val pcm = ShortArray(FRAME)
        val frames = ArrayList<FloatArray>()
        val levels = ArrayList<Float>()
        var loudest = 0f
        var heardAnything = false
        while (running) {
            val n = source.read(pcm)
            if (n < 0) throw IllegalStateException("read error $n")
            if (n == 0) continue
            val frame = FloatArray(n) { pcm[it] / 32768f }
            if (!heardAnything) heardAnything = frame.any { it != 0f }
            var sum = 0f
            for (v in frame) sum += v * v
            val rms = sqrt(sum / n)
            loudest = maxOf(loudest * 0.999f, rms)
            frames += frame
            levels += rms
            main.post { if (running) listener.onLevel(loudness(rms)) }

            if (rms > loudest * 0.12f) heardSincePreview = true

            val quiet = levels.size >= PAUSE_FRAMES && levels.takeLast(PAUSE_FRAMES).all { it < loudest * 0.12f }
            if (frames.size >= SOFT_FRAMES && quiet) {
                flush(frames, levels, frames.size, true)
            } else if (frames.size >= HARD_FRAMES) {
                val from = frames.size - 200
                val cut = (from until frames.size).minByOrNull { levels[it] }!! + 1
                flush(frames, levels, cut, levels[cut - 1] < loudest * 0.12f)
            } else {
                maybePreview(frames)
            }
        }
        if (cancelled) return
        flush(frames, levels, frames.size, true)
        // Android gives pure zeros, not an error, when it blocks the microphone.
        if (!heardAnything) recognizer.post { error = "Android не дал звук с микрофона" }
    }

    private fun flush(frames: ArrayList<FloatArray>, levels: ArrayList<Float>, count: Int, atPause: Boolean) {
        if (count == 0) return
        val chunk = frames.subList(0, count)
        val samples = merge(chunk)
        chunk.clear()
        levels.subList(0, count).clear()
        recognizer.post {
            if (!cancelled) guarded {
                parts += Part(recognizer.recognize(samples), atPause)
                if (running) showPreview(parts) // otherwise the final text is about to come
            }
        }
    }

    private fun maybePreview(frames: List<FloatArray>) {
        if (previewBusy || !heardSincePreview || SystemClock.uptimeMillis() < nextPreviewAt) return
        previewBusy = true
        heardSincePreview = false
        val samples = merge(frames)
        recognizer.post {
            val started = SystemClock.uptimeMillis()
            try {
                // Once the user has stopped, only the final text matters.
                if (running) showPreview(parts + Part(recognizer.recognize(samples), true))
            } catch (t: Throwable) {
                Log.w("VoiceButton", "preview failed", t) // the final pass will report real problems
            } finally {
                // Rest at least as long as the run took: a slow phone gets fewer updates, not a hot battery.
                val now = SystemClock.uptimeMillis()
                nextPreviewAt = now + maxOf(MIN_PREVIEW_GAP_MS, now - started)
                previewBusy = false
            }
        }
    }

    private fun showPreview(heard: List<Part>) {
        val text = Joiner.join(heard, finished = false, names = names)
        if (text.isNotEmpty()) main.post { if (!cancelled) listener.onPreview(text) }
    }

    /** Joins the frames; a little silence at the end keeps the last word from being clipped. */
    private fun merge(chunk: List<FloatArray>): FloatArray {
        val samples = FloatArray(chunk.sumOf { it.size } + 6 * FRAME)
        var pos = 0
        for (f in chunk) { f.copyInto(samples, pos); pos += f.size }
        return samples
    }

    /** Loudness as the ear hears it: about -48 dB is silence (0), -14 dB is a loud voice (1). */
    private fun loudness(rms: Float) = ((20 * log10(rms + 1e-6f) + 48) / 34).coerceIn(0f, 1f)

    private fun guarded(block: () -> Unit) {
        try { block() } catch (t: Throwable) {
            Log.e("VoiceButton", "recognition failed", t)
            error = "Ошибка распознавания"
        }
    }

    private interface Source { fun read(buf: ShortArray): Int; fun close() }

    @SuppressLint("MissingPermission") // the service checks it before starting
    private fun openSource(): Source {
        // Debug builds can "hear" a file: the emulator has no usable microphone.
        val fake = File(context.getExternalFilesDir(null), "debug.wav")
        if (BuildConfig.DEBUG && fake.exists()) return object : Source {
            val input = fake.inputStream().buffered().apply { skip(44) }
            override fun read(buf: ShortArray): Int {
                Thread.sleep(50)
                for (i in buf.indices) {
                    val lo = input.read(); val hi = input.read()
                    buf[i] = if (hi < 0) 0 else ((hi shl 8) or lo).toShort()
                }
                return buf.size
            }
            override fun close() = input.close()
        }
        val min = AudioRecord.getMinBufferSize(
            Recognizer.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, Recognizer.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, Recognizer.SAMPLE_RATE * 2)
        )
        try {
            check(record.state == AudioRecord.STATE_INITIALIZED) { "AudioRecord not initialized" }
            record.startRecording()
        } catch (t: Throwable) {
            record.release()
            throw t
        }
        return object : Source {
            override fun read(buf: ShortArray) = record.read(buf, 0, buf.size)
            override fun close() { runCatching { record.stop() }; record.release() }
        }
    }
}

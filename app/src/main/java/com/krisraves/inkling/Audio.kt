package com.krisraves.inkling

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

const val RATE = 16000

/** Records plain 16 kHz mono WAV, which the phone's speech engine can read back later. */
class WavRecorder(private val file: File) {
    @Volatile private var running = false
    @Volatile var level = 0f
        private set
    private var thread: Thread? = null

    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(min, 8192))
        } catch (e: Exception) { return false }
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); return false }
        running = true
        thread = Thread {
            var bytes = 0L
            try {
                RandomAccessFile(file, "rw").use { raf ->
                    raf.setLength(0)
                    raf.write(ByteArray(44))
                    val buf = ShortArray(2048)
                    val out = ByteArray(4096)
                    rec.startRecording()
                    while (running) {
                        val n = rec.read(buf, 0, buf.size)
                        if (n <= 0) continue
                        var peak = 0
                        for (i in 0 until n) {
                            val v = buf[i].toInt()
                            out[i * 2] = (v and 0xff).toByte()
                            out[i * 2 + 1] = ((v shr 8) and 0xff).toByte()
                            peak = max(peak, abs(v))
                        }
                        raf.write(out, 0, n * 2)
                        bytes += n * 2
                        level = peak / 32768f
                    }
                    runCatching { rec.stop() }
                    raf.seek(0)
                    raf.write(wavHeader(bytes))
                }
            } catch (_: Exception) {
            } finally {
                rec.release()
            }
        }.also { it.start() }
        return true
    }

    fun stop() {
        running = false
        thread?.join(3000)
    }

    private fun wavHeader(dataLen: Long): ByteArray = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()); putInt((36 + dataLen).toInt()); put("WAVE".toByteArray())
        put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(RATE); putInt(RATE * 2)
        putShort(2); putShort(16); put("data".toByteArray()); putInt(dataLen.toInt())
    }.array()
}

object Player {
    var playingId by mutableStateOf<String?>(null)
        private set
    var pos by mutableIntStateOf(0)
    var dur by mutableIntStateOf(1)
        private set
    private var mp: MediaPlayer? = null

    fun toggle(id: String, file: File) {
        if (playingId == id) { stop(); return }
        stop()
        runCatching {
            mp = MediaPlayer().apply {
                setDataSource(file.path)
                prepare()
                setOnCompletionListener { Player.stop() }
                start()
            }
            dur = max(1, mp?.duration ?: 1)
            playingId = id
        }
    }

    fun tick() { pos = runCatching { mp?.currentPosition ?: 0 }.getOrDefault(0) }

    fun stop() {
        runCatching { mp?.release() }
        mp = null; playingId = null; pos = 0
    }
}

private fun firstResult(b: Bundle?): String =
    b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()

/** Live dictation for typed notes, using the phone's built-in speech recognition. */
class LiveDictation(
    private val ctx: Context,
    private val onText: (final: String, partial: String) -> Unit,
    private val onFail: (String) -> Unit,
) {
    private var sr: SpeechRecognizer? = null
    private var active = false
    private var finalText = ""
    private val handler = Handler(Looper.getMainLooper())

    fun start(): Boolean {
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            onFail("Speech recognition isn't available on this phone. Use the mic on your keyboard instead.")
            return false
        }
        active = true
        sr = SpeechRecognizer.createSpeechRecognizer(ctx).also { it.setRecognitionListener(listener) }
        listen()
        return true
    }

    private fun listen() {
        if (!active) return
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
        runCatching { sr?.startListening(i) }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
        override fun onPartialResults(partialResults: Bundle?) {
            if (active) onText(finalText, firstResult(partialResults))
        }
        override fun onResults(results: Bundle?) {
            val t = firstResult(results)
            if (t.isNotEmpty()) finalText += "$t "
            onText(finalText, "")
            handler.postDelayed({ listen() }, 150)
        }
        override fun onError(error: Int) {
            if (!active) return
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> handler.postDelayed({ listen() }, 150)
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> handler.postDelayed({ listen() }, 400)
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> { stop(); onFail("Microphone permission is needed.") }
                else -> { stop(); onFail("Dictation stopped. Tap Dictate to keep going.") }
            }
        }
    }

    fun stop() {
        active = false
        handler.removeCallbacksAndMessages(null)
        runCatching { sr?.destroy() }
        sr = null
    }
}

/**
 * Transcribes a saved WAV memo by feeding it to the phone's own speech engine
 * (on-device when the phone has it). Needs Android 13 or newer.
 */
object FileTranscriber {
    val busy = mutableStateListOf<String>()

    fun run(ctx: Context, memoId: String, file: File, done: (String?, String?) -> Unit) {
        if (Build.VERSION.SDK_INT < 33) { done(null, "Transcribing saved memos needs Android 13 or newer."); return }
        if (!file.exists()) { done(null, "Audio file is missing."); return }
        if (memoId in busy) return
        busy.add(memoId)
        val finish: (String?, String?) -> Unit = { t, e -> busy.remove(memoId); done(t, e) }
        val onDevice = runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx) }.getOrDefault(false)
        if (onDevice) attempt(ctx, file, true) { t, e ->
            if (t != null) finish(t, null)
            else attempt(ctx, file, false, finish) // fall back to the phone's regular speech service
        } else attempt(ctx, file, false, finish)
    }

    private fun attempt(ctx: Context, file: File, onDevice: Boolean, done: (String?, String?) -> Unit) {
        if (Build.VERSION.SDK_INT < 33) { done(null, "Needs Android 13"); return }
        if (!onDevice && !SpeechRecognizer.isRecognitionAvailable(ctx)) {
            done(null, "Speech recognition isn't available on this phone."); return
        }
        val sr = runCatching {
            if (onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx) else SpeechRecognizer.createSpeechRecognizer(ctx)
        }.getOrElse { done(null, "Couldn't start speech recognition."); return }
        val pipe = ParcelFileDescriptor.createPipe()
        Thread {
            runCatching {
                FileInputStream(file).use { input ->
                    input.skip(44)
                    ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { out -> input.copyTo(out) }
                }
            }
        }.start()

        val handler = Handler(Looper.getMainLooper())
        val text = StringBuilder()
        var over = false
        fun complete(err: String?) {
            if (over) return
            over = true
            handler.removeCallbacksAndMessages(null)
            runCatching { sr.destroy() }
            runCatching { pipe[0].close() }
            val t = text.toString().trim()
            if (t.isNotEmpty()) done(t, null) else done(null, err ?: "No speech was recognized in that memo.")
        }
        // Safety net in case the engine never reports back.
        val durMs = max(0L, (file.length() - 44) / (RATE * 2) * 1000)
        handler.postDelayed({ complete("Transcription timed out.") }, durMs + 30_000)

        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onSegmentResults(segmentResults: Bundle) {
                val t = firstResult(segmentResults)
                if (t.isNotEmpty()) text.append(t).append(' ')
            }
            override fun onEndOfSegmentedSession() { complete(null) }
            override fun onResults(results: Bundle?) {
                val t = firstResult(results)
                if (t.isNotEmpty()) text.append(t).append(' ')
                complete(null)
            }
            override fun onError(error: Int) {
                complete(if (error == SpeechRecognizer.ERROR_NO_MATCH) null else "Transcription failed (code $error).")
            }
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0])
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE)
            putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        runCatching { sr.startListening(intent) }.onFailure { complete("Couldn't start transcription.") }
    }
}

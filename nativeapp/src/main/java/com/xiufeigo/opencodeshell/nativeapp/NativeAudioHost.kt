package com.xiufeigo.opencodeshell.nativeapp

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Android native host audio engine for composer voice dictation (`SpeechRecognizer`) and
 * plugin audio services (`AudioRecord` PCM16 capture, `AudioManager` device enumeration,
 * `TextToSpeech` synthesis, and `MediaPlayer` playback).
 */
class NativeAudioHost(
    private val context: Context,
    private val requestMicPermission: () -> Unit,
    private val onDictationEvent: (kind: String, payload: String) -> Unit,
    private val onAudioPcm: (sessionId: Long, samples: ShortArray) -> Unit,
    private val onAudioEnded: (sessionId: Long) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    // --- Dictation (SpeechRecognizer, main thread) ---
    private var recognizer: SpeechRecognizer? = null
    private var dictationStopping = false
    private var lastPartialText = ""
    @Volatile
    private var pendingDictationAfterMicPermission = false

    // --- Plugin AudioRecord sessions ---
    private class CaptureTask(
        val record: AudioRecord,
        val stopFlag: AtomicBoolean,
        val thread: Thread,
    )

    private val activeCaptures = ConcurrentHashMap<Long, CaptureTask>()

    // --- Plugin TextToSpeech ---
    private val ttsLock = Any()
    private var tts: TextToSpeech? = null
    private val ttsInitLatch = CountDownLatch(1)
    private var ttsReady = false
    private val utteranceCounter = AtomicLong(1L)
    private val speechLatches = ConcurrentHashMap<String, Pair<CountDownLatch, AtomicBoolean>>()

    // --- Plugin clip player ---
    private val clipLock = Any()
    private var clipPlayer: MediaPlayer? = null
    private var clipLatch: CountDownLatch? = null
    private var clipOk: AtomicBoolean? = null

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    // ======================== Dictation ========================

    fun onMicPermissionResult(granted: Boolean) {
        val shouldStart = pendingDictationAfterMicPermission
        pendingDictationAfterMicPermission = false
        if (!shouldStart) return
        if (granted) {
            startDictation()
        } else {
            onDictationEvent("error", "Microphone permission required")
        }
    }

    fun startDictation(): Boolean {
        if (!hasMicPermission()) {
            pendingDictationAfterMicPermission = true
            if (Looper.myLooper() === Looper.getMainLooper()) {
                requestMicPermission()
            } else {
                mainHandler.post { requestMicPermission() }
            }
            return false
        }
        val startOnMain = {
            try {
                if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                    false
                } else {
                    recognizer?.destroy()
                    lastPartialText = ""
                    dictationStopping = false
                    val sr = SpeechRecognizer.createSpeechRecognizer(context)
                    sr.setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) {
                            onDictationEvent("listening", "")
                        }

                        override fun onBeginningOfSpeech() {}
                        override fun onRmsChanged(rmsdB: Float) {}
                        override fun onBufferReceived(buffer: ByteArray?) {}
                        override fun onEndOfSpeech() {}

                        override fun onError(error: Int) {
                            val fallback = lastPartialText.trim()
                            val current = recognizer
                            recognizer = null
                            current?.destroy()
                            if (dictationStopping && fallback.isNotEmpty()) {
                                onDictationEvent("result", fallback)
                                return
                            }
                            val msg = when (error) {
                                SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
                                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                                    "Speech recognition network error"
                                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> ""
                                else -> "Speech recognition failed ($error)"
                            }
                            onDictationEvent("error", msg)
                        }

                        override fun onResults(results: Bundle?) {
                            val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            val text = list?.firstOrNull()?.trim().orEmpty().ifEmpty { lastPartialText.trim() }
                            val current = recognizer
                            recognizer = null
                            current?.destroy()
                            onDictationEvent("result", text)
                        }

                        override fun onPartialResults(partialResults: Bundle?) {
                            val list = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            val text = list?.firstOrNull()?.trim().orEmpty()
                            if (text.isNotEmpty()) {
                                lastPartialText = text
                                onDictationEvent("partial", text)
                            }
                        }

                        override fun onEvent(eventType: Int, params: Bundle?) {}
                    })
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(
                            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                        )
                        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    }
                    recognizer = sr
                    sr.startListening(intent)
                    true
                }
            } catch (_: Throwable) {
                false
            }
        }
        if (Looper.myLooper() === Looper.getMainLooper()) {
            return startOnMain()
        }
        val ready = AtomicBoolean(false)
        val latch = CountDownLatch(1)
        mainHandler.post {
            try {
                ready.set(startOnMain())
            } finally {
                latch.countDown()
            }
        }
        latch.await(2, TimeUnit.SECONDS)
        return ready.get()
    }

    fun stopDictation() {
        mainHandler.post {
            dictationStopping = true
            recognizer?.stopListening() ?: run {
                onDictationEvent("result", lastPartialText.trim())
            }
        }
    }

    fun cancelDictation() {
        mainHandler.post {
            dictationStopping = false
            lastPartialText = ""
            recognizer?.cancel()
            recognizer?.destroy()
            recognizer = null
        }
    }

    // ======================== AudioRecord Capture ========================

    fun listAudioInputsJson(): String {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return "[]"
        val devices = am.getDevices(AudioManager.GET_DEVICES_INPUTS)
        val arr = JSONArray()
        var first = true
        for (dev in devices) {
            if (!dev.isSource) continue
            val label = buildDeviceLabel(dev)
            arr.put(
                JSONObject()
                    .put("id", dev.id.toString())
                    .put("name", label)
                    .put("isDefault", first),
            )
            first = false
        }
        return arr.toString()
    }

    private fun buildDeviceLabel(dev: AudioDeviceInfo): String {
        val product = dev.productName?.toString()?.trim().orEmpty()
        val kind = when (dev.type) {
            AudioDeviceInfo.TYPE_BUILTIN_MIC -> "Built-in Microphone"
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired Headset Mic"
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth Mic"
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB Microphone"
            else -> "Audio Input ${dev.id}"
        }
        return if (product.isNotEmpty() && !product.equals(Build.MODEL, ignoreCase = true)) {
            "$kind ($product)"
        } else {
            kind
        }
    }

    fun startAudioCapture(
        sessionId: Long,
        deviceId: String,
        sampleRate: Int,
        channels: Int,
    ): String {
        if (!hasMicPermission()) {
            mainHandler.post { requestMicPermission() }
            return "microphone permission required"
        }
        val rate = sampleRate.coerceIn(8_000, 48_000)
        val channelMask =
            if (channels >= 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
        val minBuf = AudioRecord.getMinBufferSize(rate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) {
            return "unsupported audio capture configuration"
        }
        val bufBytes = (minBuf * 2).coerceAtLeast(4096)
        val record = try {
            @Suppress("MissingPermission")
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                rate,
                channelMask,
                AudioFormat.ENCODING_PCM_16BIT,
                bufBytes,
            )
        } catch (t: Throwable) {
            return t.message ?: "failed to open AudioRecord"
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { record.release() }
            return "AudioRecord failed to initialize"
        }

        if (deviceId.isNotBlank()) {
            val wantedId = deviceId.toIntOrNull()
            if (wantedId != null) {
                val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                val preferred = am?.getDevices(AudioManager.GET_DEVICES_INPUTS)
                    ?.firstOrNull { it.id == wantedId }
                if (preferred != null) {
                    record.preferredDevice = preferred
                }
            }
        }

        val stopFlag = AtomicBoolean(false)
        val thread = Thread(
            {
                val chunk = ShortArray(1024)
                try {
                    record.startRecording()
                    while (!stopFlag.get()) {
                        val read = record.read(chunk, 0, chunk.size)
                        if (read > 0) {
                            val slice = if (read == chunk.size) chunk.clone() else chunk.copyOf(read)
                            onAudioPcm(sessionId, slice)
                        } else if (read < 0) {
                            break
                        }
                    }
                } catch (_: Throwable) {
                } finally {
                    runCatching {
                        if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                            record.stop()
                        }
                        record.release()
                    }
                    activeCaptures.remove(sessionId)
                    onAudioEnded(sessionId)
                }
            },
            "oc-audio-cap-$sessionId",
        )
        activeCaptures[sessionId] = CaptureTask(record, stopFlag, thread)
        thread.start()
        return ""
    }

    fun stopAudioCapture(sessionId: Long) {
        val task = activeCaptures.remove(sessionId) ?: return
        task.stopFlag.set(true)
        runCatching { task.record.stop() }
    }

    // ======================== TextToSpeech ========================

    private fun ensureTts(): TextToSpeech? {
        synchronized(ttsLock) {
            if (tts == null) {
                val engine = TextToSpeech(context.applicationContext) { status ->
                    ttsReady = status == TextToSpeech.SUCCESS
                    ttsInitLatch.countDown()
                }
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) {
                        completeUtterance(utteranceId, ok = true)
                    }

                    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
                    override fun onError(utteranceId: String?) {
                        completeUtterance(utteranceId, ok = false)
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        completeUtterance(utteranceId, ok = false)
                    }

                    override fun onStop(utteranceId: String?, interrupted: Boolean) {
                        completeUtterance(utteranceId, ok = false)
                    }
                })
                tts = engine
            }
        }
        ttsInitLatch.await(4, TimeUnit.SECONDS)
        return if (ttsReady) tts else null
    }

    private fun completeUtterance(id: String?, ok: Boolean) {
        if (id == null) return
        val entry = speechLatches.remove(id) ?: return
        entry.second.set(ok)
        entry.first.countDown()
    }

    fun listTtsVoicesJson(): String {
        val engine = ensureTts() ?: return "[]"
        val voices = runCatching { engine.voices }.getOrNull().orEmpty()
        val arr = JSONArray()
        for (v in voices) {
            val locale = v.locale?.toLanguageTag().orEmpty()
            arr.put(
                JSONObject()
                    .put("id", v.name)
                    .put("name", v.name)
                    .put("locale", locale),
            )
        }
        return arr.toString()
    }

    fun speakTts(text: String, voice: String, rate: Float): Boolean {
        val engine = ensureTts() ?: return false
        if (voice.isNotBlank()) {
            val match = runCatching { engine.voices }.getOrNull()
                ?.firstOrNull { it.name == voice || it.locale?.toLanguageTag() == voice }
            if (match != null) {
                engine.voice = match
            }
        }
        if (rate.isFinite() && rate > 0f) {
            engine.setSpeechRate(rate.coerceIn(0.25f, 3.0f))
        } else {
            engine.setSpeechRate(1.0f)
        }

        val uid = "oc-tts-${utteranceCounter.getAndIncrement()}"
        val latch = CountDownLatch(1)
        val okFlag = AtomicBoolean(false)
        speechLatches[uid] = latch to okFlag

        val rc = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, uid)
        if (rc != TextToSpeech.SUCCESS) {
            speechLatches.remove(uid)
            return false
        }
        latch.await(180, TimeUnit.SECONDS)
        return okFlag.get()
    }

    fun stopTts() {
        runCatching { tts?.stop() }
        for ((uid, entry) in speechLatches.entries) {
            if (speechLatches.remove(uid) != null) {
                entry.second.set(false)
                entry.first.countDown()
            }
        }
    }

    // ======================== Plugin Clip Playback ========================

    fun playAudioSource(target: String, volume: Float): Boolean {
        stopAudioSource()
        val latch = CountDownLatch(1)
        val okFlag = AtomicBoolean(false)
        val mp = MediaPlayer()
        return try {
            mp.setDataSource(target)
            val vol = volume.coerceIn(0f, 1f)
            mp.setVolume(vol, vol)
            mp.setOnCompletionListener { player ->
                synchronized(clipLock) {
                    if (clipPlayer === player) {
                        clipPlayer = null
                        clipLatch = null
                        clipOk = null
                    }
                }
                okFlag.set(true)
                latch.countDown()
                runCatching { player.release() }
            }
            mp.setOnErrorListener { player, _, _ ->
                synchronized(clipLock) {
                    if (clipPlayer === player) {
                        clipPlayer = null
                        clipLatch = null
                        clipOk = null
                    }
                }
                okFlag.set(false)
                latch.countDown()
                runCatching { player.release() }
                true
            }
            synchronized(clipLock) {
                clipPlayer = mp
                clipLatch = latch
                clipOk = okFlag
            }
            mp.prepare()
            mp.start()
            latch.await(10, TimeUnit.MINUTES)
            okFlag.get()
        } catch (_: Throwable) {
            synchronized(clipLock) {
                if (clipPlayer === mp) {
                    clipPlayer = null
                    clipLatch = null
                    clipOk = null
                }
            }
            runCatching { mp.release() }
            false
        }
    }

    fun stopAudioSource() {
        val prevPlayer: MediaPlayer?
        val prevLatch: CountDownLatch?
        val prevOk: AtomicBoolean?
        synchronized(clipLock) {
            prevPlayer = clipPlayer
            prevLatch = clipLatch
            prevOk = clipOk
            clipPlayer = null
            clipLatch = null
            clipOk = null
        }
        prevOk?.set(false)
        prevLatch?.countDown()
        prevPlayer?.let { player ->
            runCatching {
                if (player.isPlaying) player.stop()
                player.release()
            }
        }
    }

    fun release() {
        for (id in activeCaptures.keys.toList()) {
            stopAudioCapture(id)
        }
        cancelDictation()
        stopAudioSource()
        stopTts()
        runCatching { tts?.shutdown() }
        synchronized(ttsLock) {
            tts = null
        }
    }
}

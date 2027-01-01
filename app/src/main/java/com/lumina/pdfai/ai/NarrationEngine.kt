package com.lumina.pdfai.ai

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.lumina.pdfai.ai.cloud.AiConfig
import com.lumina.pdfai.ai.cloud.CloudSpeaker
import com.lumina.pdfai.data.SettingsRepository
import com.lumina.pdfai.di.Services
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The "AI reads it to you" core.
 *
 * Walks a [SpeechScript] sentence by sentence and speaks it either with the
 * phone's own engine (offline, free) or with an online AI voice. All state is
 * confined to the main thread.
 */
class NarrationEngine(
    private val context: Context,
    private val tts: TtsEngine
) {

    data class State(
        val isPlaying: Boolean = false,
        val isPreparing: Boolean = false,
        val chunkIndex: Int = -1,
        val pageIndex: Int = 0,
        val charOffsetInChunk: Int = 0,
        val wordRange: IntRange? = null,
        val progress: Float = 0f,
        val spokenChars: Int = 0,
        val speed: Float = 1f,
        val language: String = "id",
        val voiceLabel: String = "",
        val error: String? = null,
        val sleepRemainingMs: Long = 0L,
        val finished: Boolean = false
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    /** Separate from [main] so pausing never cancels the sleep timer. */
    private val timer = Handler(Looper.getMainLooper())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val cloud = CloudSpeaker(context)
    private var cloudJob: Job? = null
    private var prefetchJob: Job? = null
    /** Set after an online voice failure; the phone voice takes over. */
    private var cloudBroken = false

    private var script: SpeechScript = SpeechScript.EMPTY
    private var charsBefore = IntArray(0)
    private var speedFactor = 1f
    private var pitchFactor = 1f
    private var sleepDeadline = 0L
    private var failures = 0
    private val warnedLanguages = mutableSetOf<String>()

    /** Called when the engine needs to move the visible page. */
    var onPageRequested: ((Int) -> Unit)? = null
    /** Called once when the script finishes. */
    var onFinished: (() -> Unit)? = null

    private var activeUtterance: String? = null

    private val useCloud: Boolean
        get() = !cloudBroken &&
            Services.settings.voiceEngine == SettingsRepository.VOICE_CLOUD &&
            AiConfig.from(Services.settings).canSpeak

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            main.post { if (_state.value.isPlaying) pause() }
        }
    }
    private val focusRequest: AudioFocusRequest? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setOnAudioFocusChangeListener(focusListener)
                .build()
        } else null

    init {
        tts.preferredVoice = { Services.settings.voiceFor(it) }
        tts.attach(object : TtsEngine.Callback {
            // The platform reports progress on binder threads: hop to main.
            override fun onReady(ok: Boolean, message: String?) {
                if (!ok) main.post {
                    _state.value = _state.value.copy(error = message, isPreparing = false, isPlaying = false)
                }
            }

            override fun onStart(utteranceId: String) {
                main.post {
                    if (utteranceId == activeUtterance) {
                        _state.value = _state.value.copy(isPreparing = false)
                    }
                }
            }

            override fun onDone(utteranceId: String) {
                main.post {
                    if (utteranceId == activeUtterance) {
                        failures = 0
                        main.postDelayed({ advance() }, tailDelay())
                    }
                }
            }

            override fun onError(utteranceId: String, message: String?) {
                main.post {
                    if (utteranceId == activeUtterance) {
                        Log.w(TAG, "utterance failed: $message")
                        skipAfterFailure(message ?: "Suara terhenti")
                    }
                }
            }

            override fun onRange(utteranceId: String, start: Int, end: Int) {
                main.post {
                    if (utteranceId == activeUtterance) {
                        _state.value = _state.value.copy(
                            wordRange = start.coerceAtLeast(0)..end.coerceAtLeast(start),
                            charOffsetInChunk = start.coerceAtLeast(0)
                        )
                    }
                }
            }
        })
    }

    fun load(script: SpeechScript, startChunk: Int = 0, speed: Float = 1f, pitch: Float = 1f) {
        stopInternal()
        this.script = script
        speedFactor = speed
        pitchFactor = pitch.coerceIn(0.5f, 1.6f)
        cloudBroken = false
        failures = 0
        warnedLanguages.clear()
        var total = 0
        charsBefore = IntArray(script.chunks.size) { i ->
            total.also { total += script.chunks[i].charCount }
        }
        tts.preferMale = Services.settings.preferMaleVoice
        tts.resetVoice()
        tts.init { }
        val safeStart = startChunk.coerceIn(0, (script.chunks.size - 1).coerceAtLeast(0))
        _state.value = State(
            chunkIndex = if (script.isEmpty) -1 else safeStart,
            pageIndex = script.chunkAt(safeStart)?.pageIndex ?: 0,
            speed = speed,
            language = script.language,
            voiceLabel = voiceLabel(),
            progress = progressFor(safeStart)
        )
    }

    fun play(fromStart: Boolean = false) {
        if (script.isEmpty) {
            _state.value = _state.value.copy(error = "Belum ada teks yang bisa dibaca.")
            return
        }
        requestFocus()
        failures = 0
        stopSpeaking()
        val start = if (fromStart || _state.value.finished) 0 else _state.value.chunkIndex.coerceAtLeast(0)
        _state.value = _state.value.copy(
            isPlaying = true,
            isPreparing = true,
            finished = false,
            error = null,
            chunkIndex = start,
            pageIndex = script.chunkAt(start)?.pageIndex ?: 0,
            progress = progressFor(start)
        )
        speakCurrent()
    }

    fun pause() {
        stopSpeaking()
        abandonFocus()
        _state.value = _state.value.copy(isPlaying = false, isPreparing = false, wordRange = null)
    }

    fun toggle() {
        if (_state.value.isPlaying) pause() else play()
    }

    fun next() = seekToChunk(_state.value.chunkIndex + 1)

    fun previous() {
        val current = _state.value.chunkIndex
        // Restart the sentence unless we are near its start.
        seekToChunk(if (_state.value.charOffsetInChunk > 30) current else current - 1)
    }

    fun seekToChunk(index: Int, resume: Boolean? = null) {
        if (script.isEmpty) return
        val shouldResume = resume ?: _state.value.isPlaying
        stopSpeaking()
        val target = index.coerceIn(0, script.chunks.lastIndex)
        val page = script.chunks[target].pageIndex
        _state.value = _state.value.copy(
            chunkIndex = target,
            pageIndex = page,
            progress = progressFor(target),
            wordRange = null,
            charOffsetInChunk = 0,
            error = null,
            finished = false,
            isPlaying = shouldResume
        )
        onPageRequested?.invoke(page)
        if (shouldResume) speakCurrent()
    }

    fun seekToPage(page: Int) {
        if (!script.isEmpty) seekToChunk(script.firstChunkOfPage(page))
    }

    fun setSpeed(value: Float) {
        speedFactor = value.coerceIn(0.5f, 2.0f)
        _state.value = _state.value.copy(speed = speedFactor)
        restartSentence()
    }

    fun setPitch(pitch: Float) {
        pitchFactor = pitch.coerceIn(0.5f, 1.6f)
        restartSentence()
    }

    /** Re-reads voice settings (engine, voice id, male preference). */
    fun refreshVoice() {
        cloudBroken = false
        tts.preferMale = Services.settings.preferMaleVoice
        tts.resetVoice()
        restartSentence()
        _state.value = _state.value.copy(voiceLabel = voiceLabel())
    }

    private fun restartSentence() {
        if (!_state.value.isPlaying) return
        stopSpeaking()
        speakCurrent()
    }

    fun startSleepTimer(minutes: Int) {
        cancelSleepTimer()
        if (minutes <= 0) return
        sleepDeadline = SystemClock.elapsedRealtime() + minutes * 60_000L
        val tick = object : Runnable {
            override fun run() {
                val left = sleepDeadline - SystemClock.elapsedRealtime()
                if (left <= 0) {
                    _state.value = _state.value.copy(sleepRemainingMs = 0)
                    pause()
                    return
                }
                _state.value = _state.value.copy(sleepRemainingMs = left)
                timer.postDelayed(this, 1000)
            }
        }
        timer.post(tick)
    }

    fun cancelSleepTimer() {
        timer.removeCallbacksAndMessages(null)
        sleepDeadline = 0
        _state.value = _state.value.copy(sleepRemainingMs = 0)
    }

    fun shutdown() {
        stopInternal()
        cancelSleepTimer()
        abandonFocus()
        tts.shutdown()
    }

    /** Call once when the owner is destroyed for good. */
    fun release() {
        shutdown()
        scope.cancel()
    }

    val currentScript: SpeechScript get() = script

    private fun speakCurrent() {
        val chunk = script.chunkAt(_state.value.chunkIndex)
        if (chunk == null) {
            finish()
            return
        }
        val id = "lumina-${chunk.index}-${SystemClock.elapsedRealtime()}"
        activeUtterance = id
        _state.value = _state.value.copy(
            pageIndex = chunk.pageIndex,
            isPlaying = true,
            isPreparing = true,
            wordRange = null,
            charOffsetInChunk = 0,
            language = chunk.language
        )
        onPageRequested?.invoke(chunk.pageIndex)

        main.postDelayed({
            if (id != activeUtterance) return@postDelayed
            if (useCloud) speakCloud(id, chunk) else speakDevice(id, chunk)
        }, chunk.leadInMs.toLong())
    }

    private fun speakDevice(id: String, chunk: SpeechChunk) {
        tts.init { ok ->
            if (id != activeUtterance) return@init
            if (!ok) {
                activeUtterance = null
                _state.value = _state.value.copy(
                    isPlaying = false,
                    isPreparing = false,
                    error = "Mesin suara belum siap. Pasang Google Text-to-Speech lalu coba lagi."
                )
                return@init
            }
            if (!tts.supports(chunk.language) && warnedLanguages.add(chunk.language)) {
                _state.value = _state.value.copy(
                    error = "Suara ${LanguageDetector.label(chunk.language)} belum terpasang. " +
                        "Pasang di pengaturan mesin suara, atau pakai Suara AI online."
                )
            }
            val accepted = tts.speak(
                utteranceId = id,
                text = chunk.text,
                rate = speedFactor.coerceIn(0.45f, 2.1f),
                pitch = pitchFactor,
                language = chunk.language
            )
            if (accepted) {
                _state.value = _state.value.copy(voiceLabel = voiceLabel())
            } else {
                skipAfterFailure("Mesin suara menolak permintaan. Coba pilih suara lain.")
            }
        }
    }

    private fun speakCloud(id: String, chunk: SpeechChunk) {
        val config = AiConfig.from(Services.settings)
        cloudJob?.cancel()
        cloudJob = scope.launch {
            try {
                val file = cloud.synthesize(config, chunk.text)
                if (id != activeUtterance) return@launch
                cloud.play(
                    file = file,
                    speed = speedFactor,
                    pitch = pitchFactor,
                    onDone = {
                        if (id == activeUtterance) main.postDelayed({ advance() }, tailDelay() / 2)
                    },
                    onError = {
                        if (id == activeUtterance) fallBack(id, chunk, "Audio tidak bisa diputar")
                    }
                )
                _state.value = _state.value.copy(isPreparing = false, voiceLabel = voiceLabel())
                prefetch(config, chunk.index)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (id == activeUtterance) fallBack(id, chunk, e.message ?: "Suara AI gagal")
            }
        }
    }

    private fun fallBack(id: String, chunk: SpeechChunk, reason: String) {
        cloudBroken = true
        _state.value = _state.value.copy(error = "$reason. Beralih ke suara perangkat.")
        speakDevice(id, chunk)
    }

    /** Downloads the next sentences while the current one plays: no gaps. */
    private fun prefetch(config: AiConfig, index: Int) {
        prefetchJob?.cancel()
        prefetchJob = scope.launch {
            for (next in index + 1..index + 2) {
                val chunk = script.chunkAt(next) ?: break
                runCatching { cloud.synthesize(config, chunk.text) }
            }
        }
    }

    private fun skipAfterFailure(message: String) {
        failures++
        if (failures >= 3) {
            // Never race silently through a whole book on a broken engine.
            pause()
            _state.value = _state.value.copy(error = message)
            return
        }
        _state.value = _state.value.copy(error = message)
        main.postDelayed({ advance() }, 400)
    }

    private fun advance() {
        if (!_state.value.isPlaying) return
        val nextIndex = _state.value.chunkIndex + 1
        if (nextIndex >= script.chunks.size) {
            finish()
            return
        }
        _state.value = _state.value.copy(
            chunkIndex = nextIndex,
            pageIndex = script.chunks[nextIndex].pageIndex,
            progress = progressFor(nextIndex),
            spokenChars = charsBefore.getOrElse(nextIndex) { 0 },
            wordRange = null,
            charOffsetInChunk = 0
        )
        speakCurrent()
    }

    private fun finish() {
        activeUtterance = null
        abandonFocus()
        _state.value = _state.value.copy(
            isPlaying = false,
            isPreparing = false,
            wordRange = null,
            finished = true,
            progress = 1f
        )
        onFinished?.invoke()
    }

    private fun stopSpeaking() {
        main.removeCallbacksAndMessages(null)
        activeUtterance = null
        cloudJob?.cancel()
        prefetchJob?.cancel()
        cloud.stop()
        tts.stop()
    }

    private fun stopInternal() {
        stopSpeaking()
        _state.value = _state.value.copy(
            isPlaying = false, isPreparing = false, chunkIndex = -1, wordRange = null
        )
    }

    private fun voiceLabel(): String =
        if (useCloud) "AI · " + AiConfig.from(Services.settings).ttsVoice
        else tts.currentVoice?.name.orEmpty()

    private fun requestFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.requestAudioFocus(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
    }

    private fun abandonFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(focusListener)
        }
    }

    private fun tailDelay(): Long {
        val tail = script.chunkAt(_state.value.chunkIndex)?.tailMs ?: 220
        // Faster playback should also shorten the silence, but never cut it out.
        return (tail / speedFactor).toLong().coerceIn(80L, 900L)
    }

    private fun progressFor(index: Int): Float {
        val spoken = charsBefore.getOrElse(index) { 0 }
        return (spoken.toFloat() / script.totalChars.coerceAtLeast(1)).coerceIn(0f, 1f)
    }

    private companion object {
        const val TAG = "NarrationEngine"
    }
}

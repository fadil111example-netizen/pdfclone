package com.lumina.pdfai.ai.cloud

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Turns sentences into audio files through [AiClient] and plays them.
 *
 * Every sentence is cached on disk, so replaying or seeking back costs nothing.
 * Playback methods must be called on the main thread.
 */
class CloudSpeaker(private val context: Context) {

    private var player: MediaPlayer? = null
    private val locks = HashMap<String, Mutex>()

    private val directory: File
        get() = File(context.cacheDir, "tts").apply { mkdirs() }

    /** Returns the cached audio file for [text], downloading it when needed. */
    suspend fun synthesize(config: AiConfig, text: String): File {
        val key = hash("${config.baseUrl}|${config.ttsModel}|${config.ttsVoice}|$text")
        // One download per sentence, even when prefetch and playback race.
        val lock = synchronized(locks) { locks.getOrPut(key) { Mutex() } }
        return lock.withLock {
            withContext(Dispatchers.IO) {
                listOf("wav", "mp3").map { File(directory, "$key.$it") }
                    .firstOrNull { it.length() > 0 }
                    ?.let { return@withContext it }

                val (bytes, extension) = AiClient.speech(config, text)
                val target = File(directory, "$key.$extension")
                val part = File(directory, "$key.part")
                part.writeBytes(bytes)
                part.renameTo(target)
                prune()
                target
            }
        }
    }

    fun play(file: File, speed: Float, pitch: Float, onDone: () -> Unit, onError: () -> Unit) {
        stop()
        val next = MediaPlayer()
        try {
            next.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            next.setDataSource(file.absolutePath)
            next.setOnCompletionListener { onDone() }
            next.setOnErrorListener { _, _, _ ->
                file.delete()
                onError()
                true
            }
            next.prepare()
            runCatching {
                next.playbackParams = next.playbackParams
                    .setSpeed(speed.coerceIn(0.5f, 2f))
                    .setPitch(pitch.coerceIn(0.7f, 1.4f))
            }
            next.start()
            player = next
        } catch (t: Throwable) {
            next.release()
            file.delete()
            onError()
        }
    }

    fun stop() {
        player?.let {
            it.setOnCompletionListener(null)
            it.setOnErrorListener(null)
            runCatching { it.release() }
        }
        player = null
    }

    private fun prune() {
        val files = directory.listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total < MAX_CACHE) return
        files.sortedBy { it.lastModified() }.forEach {
            if (total < MAX_CACHE / 2) return
            total -= it.length()
            it.delete()
        }
    }

    private fun hash(value: String): String =
        MessageDigest.getInstance("SHA-1").digest(value.toByteArray())
            .joinToString("") { "%02x".format(it) }

    private companion object {
        const val MAX_CACHE = 80L * 1024 * 1024
    }
}

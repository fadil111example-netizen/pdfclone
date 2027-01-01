package com.lumina.pdfai.ai.cloud

import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class AiException(message: String) : Exception(message)

/** One chat turn. [imageJpeg] turns the message into a multimodal one. */
class ChatMessage(val role: String, val content: String, val imageJpeg: ByteArray? = null)

/**
 * Minimal client for OpenAI-compatible APIs: streaming chat and speech.
 * Plain [HttpURLConnection] keeps the APK small and dependency free.
 */
object AiClient {

    /**
     * Sends [messages] and reports the growing answer through [onPartial].
     * Returns the complete answer. Cancelling the coroutine drops the socket.
     */
    suspend fun chat(
        config: AiConfig,
        messages: List<ChatMessage>,
        onPartial: (String) -> Unit = {}
    ): String = withContext(Dispatchers.IO) {
        if (!config.canChat) throw AiException("Isi API key AI dulu di Pengaturan → AI.")

        val body = JSONObject().apply {
            put("model", config.chatModel)
            put("stream", true)
            put("temperature", 0.3)
            put("max_tokens", 4000)
            put("messages", JSONArray().apply { messages.forEach { put(encode(it)) } })
            // Thinking mode costs time and money and is not needed for reading help.
            if (config.provider == AiProvider.OPENROUTER && config.chatModel.startsWith("deepseek/")) {
                put("reasoning", JSONObject().put("enabled", false))
            }
        }

        request(config, "/chat/completions", body) { connection ->
            val answer = StringBuilder()
            val context = currentCoroutineContext()
            var lastPush = 0L
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                while (true) {
                    context.ensureActive()
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    val json = runCatching { JSONObject(data) }.getOrNull() ?: continue
                    json.optJSONObject("error")?.let {
                        throw AiException(it.optString("message", "Layanan AI mengembalikan galat"))
                    }
                    val delta = json.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")
                    if (delta != null && !delta.isNull("content")) {
                        answer.append(delta.optString("content"))
                        val now = System.currentTimeMillis()
                        if (now - lastPush > 60) {
                            lastPush = now
                            onPartial(answer.toString())
                        }
                    }
                }
            }
            if (answer.isBlank()) throw AiException("AI tidak mengirim jawaban. Coba lagi atau ganti model.")
            answer.toString().also(onPartial)
        }
    }

    /** Returns playable audio bytes (MP3 or WAV) and the matching file extension. */
    suspend fun speech(config: AiConfig, text: String, voice: String = config.ttsVoice): Pair<ByteArray, String> =
        withContext(Dispatchers.IO) {
            if (!config.canSpeak) throw AiException("Suara AI online butuh API key dan model TTS.")
            // Gemini TTS only produces raw PCM.
            val pcm = config.ttsModel.contains("gemini", ignoreCase = true)
            val body = JSONObject().apply {
                put("model", config.ttsModel)
                put("input", text)
                if (voice.isNotBlank()) put("voice", voice)
                put("response_format", if (pcm) "pcm" else "mp3")
            }
            request(config, "/audio/speech", body) { connection ->
                val type = connection.contentType.orEmpty().lowercase()
                val bytes = connection.inputStream.use { it.readBytes() }
                if (bytes.isEmpty() || type.contains("json")) throw AiException("Balasan suara tidak valid")
                if (pcm || type.contains("pcm")) {
                    val rate = Regex("rate=(\\d+)").find(type)?.groupValues?.get(1)?.toIntOrNull() ?: 24_000
                    wav(bytes, rate) to "wav"
                } else {
                    bytes to "mp3"
                }
            }
        }

    private fun encode(message: ChatMessage): JSONObject {
        val json = JSONObject().put("role", message.role)
        val image = message.imageJpeg ?: return json.put("content", message.content)
        val url = "data:image/jpeg;base64," + Base64.encodeToString(image, Base64.NO_WRAP)
        return json.put(
            "content",
            JSONArray()
                .put(JSONObject().put("type", "text").put("text", message.content))
                .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", url)))
        )
    }

    private suspend fun <T> request(
        config: AiConfig,
        path: String,
        body: JSONObject,
        read: suspend (HttpURLConnection) -> T
    ): T {
        if (!config.baseUrl.startsWith("https://")) {
            throw AiException("Alamat API harus diawali https://")
        }
        var connection: HttpURLConnection? = null
        // Blocking reads ignore cancellation, so close the socket from outside.
        val watcher = CoroutineScope(currentCoroutineContext()).launch(Dispatchers.Default) {
            try {
                awaitCancellation()
            } finally {
                runCatching { connection?.disconnect() }
            }
        }
        try {
            val open = URL(config.baseUrl + path).openConnection() as HttpURLConnection
            connection = open
            open.requestMethod = "POST"
            open.connectTimeout = 20_000
            open.readTimeout = 120_000
            open.doOutput = true
            open.setRequestProperty("Authorization", "Bearer ${config.apiKey}")
            open.setRequestProperty("Content-Type", "application/json")
            open.setRequestProperty("X-Title", "Lumina PDF")
            open.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

            val code = open.responseCode
            if (code !in 200..299) {
                val raw = open.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw AiException(describe(code, raw))
            }
            return read(open)
        } catch (e: CancellationException) {
            throw e
        } catch (e: AiException) {
            throw e
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            throw AiException("Koneksi bermasalah. Periksa internet Anda.")
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            throw AiException(e.message ?: "Permintaan AI gagal")
        } finally {
            watcher.cancel()
            connection?.disconnect()
        }
    }

    private fun describe(code: Int, raw: String): String {
        val detail = runCatching {
            JSONObject(raw).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("").take(200)
        val head = when (code) {
            401, 403 -> "API key ditolak"
            402 -> "Saldo akun AI habis atau belum diisi"
            404 -> "Model atau alamat API tidak ditemukan"
            429 -> "Terlalu banyak permintaan, tunggu sebentar"
            in 500..599 -> "Server AI sedang bermasalah"
            else -> "Permintaan ditolak"
        }
        return "$head (HTTP $code)" + if (detail.isNotBlank()) ": $detail" else ""
    }

    /** Wraps 16-bit mono PCM in a WAV header so MediaPlayer can play it. */
    fun wav(pcm: ByteArray, sampleRate: Int): ByteArray {
        val out = ByteArrayOutputStream(pcm.size + 44)
        fun int(value: Int) = repeat(4) { out.write(value shr (8 * it) and 0xFF) }
        fun short(value: Int) = repeat(2) { out.write(value shr (8 * it) and 0xFF) }
        out.write("RIFF".toByteArray())
        int(36 + pcm.size)
        out.write("WAVEfmt ".toByteArray())
        int(16)
        short(1)
        short(1)
        int(sampleRate)
        int(sampleRate * 2)
        short(2)
        short(16)
        out.write("data".toByteArray())
        int(pcm.size)
        out.write(pcm)
        return out.toByteArray()
    }
}

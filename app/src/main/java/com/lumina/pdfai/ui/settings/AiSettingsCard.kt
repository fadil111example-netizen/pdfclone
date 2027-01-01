package com.lumina.pdfai.ui.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.lumina.pdfai.ai.cloud.AiClient
import com.lumina.pdfai.ai.cloud.AiConfig
import com.lumina.pdfai.ai.cloud.AiProvider
import com.lumina.pdfai.ai.cloud.ChatMessage
import com.lumina.pdfai.ai.cloud.CloudSpeaker
import com.lumina.pdfai.data.SettingsRepository
import com.lumina.pdfai.di.Services
import com.lumina.pdfai.ui.components.VoiceEnginePicker
import com.lumina.pdfai.util.ShareUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Provider, API key, models, voice and connection tests. */
@Composable
internal fun AiSettingsCard() {
    val settings = Services.settings
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val speaker = remember { CloudSpeaker(context.applicationContext) }
    DisposableEffect(Unit) { onDispose { speaker.stop() } }

    var provider by remember { mutableStateOf(AiProvider.byId(settings.aiProvider)) }
    var key by remember { mutableStateOf(settings.aiApiKey) }
    var showKey by remember { mutableStateOf(false) }
    var engine by remember { mutableIntStateOf(settings.voiceEngine) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }

    fun test(block: suspend (AiConfig) -> String) {
        busy = true
        result = null
        scope.launch {
            result = try {
                block(AiConfig.from(settings))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                e.message ?: "Gagal"
            }
            busy = false
        }
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Penyedia DeepSeek", style = MaterialTheme.typography.titleSmall)
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AiProvider.entries.forEach {
                    FilterChip(
                        selected = provider == it,
                        onClick = {
                            provider = it
                            settings.aiProvider = it.id
                            result = null
                        },
                        label = { Text(it.label) }
                    )
                }
            }

            OutlinedTextField(
                value = key,
                onValueChange = {
                    key = it.trim()
                    settings.aiApiKey = key
                },
                label = { Text("API key") },
                singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    TextButton(onClick = { showKey = !showKey }) { Text(if (showKey) "Tutup" else "Lihat") }
                },
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                "Satu API key hanya untuk satu penyedia. Disimpan di HP ini dan tidak ikut dicadangkan.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (provider.keyUrl.isNotEmpty()) {
                TextButton(onClick = { ShareUtils.openUrl(context, provider.keyUrl) }) {
                    Text("Buat API key di ${provider.label} ↗")
                }
            }

            // Fields are rebuilt when the provider changes so they never show stale values.
            key(provider) {
                if (provider == AiProvider.CUSTOM) {
                    OverrideField("base", "Alamat API (https://…/v1)", provider.baseUrl)
                }
                OverrideField("chat", "Model chat", provider.chatModel)
                if (provider != AiProvider.DEEPINFRA) {
                    OverrideField("tts", "Model suara (TTS)", provider.ttsModel)
                }
                if (provider == AiProvider.CUSTOM) {
                    OverrideField("voice", "Nama suara TTS", provider.ttsVoice)
                }
            }

            Spacer(Modifier.height(10.dp))
            key(provider) {
                VoiceEnginePicker(engine = engine, onEngine = { engine = it }, onChanged = {})
            }

            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    enabled = !busy && key.isNotBlank(),
                    onClick = {
                        test { config ->
                            val answer = AiClient.chat(config, listOf(ChatMessage("user", "Balas hanya: Siap")))
                            "Chat tersambung ✓  ${answer.take(60)}"
                        }
                    }
                ) { Text("Uji chat") }
                Spacer(Modifier.width(8.dp))
                TextButton(
                    enabled = !busy && key.isNotBlank() && engine == SettingsRepository.VOICE_CLOUD,
                    onClick = {
                        test { config ->
                            val file = speaker.synthesize(
                                config,
                                "Assalamu'alaikum. السَّلَامُ عَلَيْكُمْ. Suara siap membacakan."
                            )
                            var message = "Suara diputar ✓"
                            speaker.play(file, 1f, 1f, onDone = {}, onError = { message = "Audio gagal diputar" })
                            message
                        }
                    }
                ) { Text("Dengar contoh suara") }
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            }
            result?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun OverrideField(field: String, label: String, fallback: String) {
    val settings = Services.settings
    var value by remember { mutableStateOf(settings.aiOverride(field)) }
    OutlinedTextField(
        value = value,
        onValueChange = {
            value = it
            settings.setAiOverride(field, it)
        },
        label = { Text(label) },
        supportingText = if (value.isBlank() && fallback.isNotBlank()) {
            { Text("Bawaan: $fallback") }
        } else null,
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )
}

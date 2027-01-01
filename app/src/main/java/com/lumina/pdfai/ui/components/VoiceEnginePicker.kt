package com.lumina.pdfai.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lumina.pdfai.ai.cloud.AiConfig
import com.lumina.pdfai.ai.cloud.AiProvider
import com.lumina.pdfai.data.SettingsRepository
import com.lumina.pdfai.di.Services

/** Phone voice vs online AI voice, male preference and the AI voice character. */
@Composable
fun VoiceEnginePicker(
    engine: Int,
    onEngine: (Int) -> Unit,
    onChanged: () -> Unit
) {
    val settings = Services.settings
    var male by remember { mutableStateOf(settings.preferMaleVoice) }
    var voice by remember { mutableStateOf(AiConfig.from(settings).ttsVoice) }
    val config = AiConfig.from(settings)

    Column(Modifier.fillMaxWidth()) {
        Text("Mesin suara", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                SettingsRepository.VOICE_DEVICE to "Suara HP (gratis)",
                SettingsRepository.VOICE_CLOUD to "Suara AI (online)"
            ).forEach { (value, label) ->
                FilterChip(
                    selected = engine == value,
                    onClick = {
                        settings.voiceEngine = value
                        onEngine(value)
                        onChanged()
                    },
                    label = { Text(label) }
                )
            }
        }

        if (engine == SettingsRepository.VOICE_DEVICE) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Utamakan suara pria", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Bila HP tidak punya suara pria, nada suara dibuat lebih berat",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = male,
                    onCheckedChange = {
                        male = it
                        settings.preferMaleVoice = it
                        onChanged()
                    }
                )
            }
        } else {
            if (!config.canSpeak) {
                Text(
                    "Belum aktif: isi API key OpenRouter di Pengaturan → Asisten AI. " +
                        "Sementara ini suara HP yang dipakai.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            if (config.provider == AiProvider.OPENROUTER) {
                listOf("Pria" to AiProvider.maleVoices, "Wanita" to AiProvider.femaleVoices)
                    .forEach { (group, voices) ->
                        Spacer(Modifier.height(6.dp))
                        Text(group, style = MaterialTheme.typography.labelMedium)
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            voices.forEach { (id, description) ->
                                FilterChip(
                                    selected = voice == id,
                                    onClick = {
                                        voice = id
                                        settings.setAiOverride("voice", id)
                                        onChanged()
                                    },
                                    label = { Text("$id · $description") }
                                )
                            }
                        }
                    }
            } else {
                Text(
                    "Nama suara: ${config.ttsVoice.ifBlank { "(atur di Pengaturan)" }}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Text(
                "Suara AI membaca Arab dan Indonesia dengan natural. Memakai saldo API dan internet.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

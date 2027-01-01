package com.lumina.pdfai.ai.cloud

import com.lumina.pdfai.data.SettingsRepository

/**
 * OpenAI-compatible hosts that serve DeepSeek models.
 *
 * Every field can be overridden by the user, because model names on these
 * services change more often than an app gets updated.
 */
enum class AiProvider(
    val id: String,
    val label: String,
    val baseUrl: String,
    val chatModel: String,
    /** Blank when the host has no speech endpoint we know works. */
    val ttsModel: String,
    val ttsVoice: String,
    val keyUrl: String
) {
    OPENROUTER(
        id = "openrouter",
        label = "OpenRouter",
        baseUrl = "https://openrouter.ai/api/v1",
        chatModel = "deepseek/deepseek-v4.1-flash",
        ttsModel = "google/gemini-3.8-flash-lite-tts",
        ttsVoice = "Charon",
        keyUrl = "https://openrouter.ai/keys"
    ),
    DEEPINFRA(
        id = "deepinfra",
        label = "DeepInfra",
        baseUrl = "https://api.deepinfra.com/v1/openai",
        chatModel = "deepseek-ai/DeepSeek-V4.1-Flash",
        ttsModel = "",
        ttsVoice = "",
        keyUrl = "https://deepinfra.com/dash/api_keys"
    ),
    CUSTOM(
        id = "custom",
        label = "Lainnya",
        baseUrl = "",
        chatModel = "",
        ttsModel = "",
        ttsVoice = "",
        keyUrl = ""
    );

    companion object {
        fun byId(id: String): AiProvider = entries.firstOrNull { it.id == id } ?: OPENROUTER

        /** Male voices of the Gemini TTS family (they speak Arabic and Indonesian). */
        val maleVoices: List<Pair<String, String>> = listOf(
            "Charon" to "Tenang & berwibawa",
            "Orus" to "Tegas",
            "Puck" to "Ceria",
            "Fenrir" to "Bersemangat",
            "Iapetus" to "Jernih",
            "Algieba" to "Lembut",
            "Rasalgethi" to "Informatif",
            "Alnilam" to "Kokoh"
        )

        val femaleVoices: List<Pair<String, String>> = listOf(
            "Kore" to "Tegas",
            "Zephyr" to "Cerah",
            "Leda" to "Muda",
            "Aoede" to "Santai"
        )
    }
}

data class AiConfig(
    val provider: AiProvider,
    val apiKey: String,
    val baseUrl: String,
    val chatModel: String,
    val ttsModel: String,
    val ttsVoice: String
) {
    val canChat: Boolean get() = apiKey.isNotBlank() && baseUrl.isNotBlank() && chatModel.isNotBlank()
    val canSpeak: Boolean get() = apiKey.isNotBlank() && baseUrl.isNotBlank() && ttsModel.isNotBlank()

    companion object {
        fun from(settings: SettingsRepository): AiConfig {
            val provider = AiProvider.byId(settings.aiProvider)
            fun value(field: String, fallback: String) = settings.aiOverride(field).ifBlank { fallback }
            return AiConfig(
                provider = provider,
                apiKey = settings.aiApiKey,
                baseUrl = value("base", provider.baseUrl).trimEnd('/'),
                chatModel = value("chat", provider.chatModel),
                ttsModel = value("tts", provider.ttsModel),
                ttsVoice = value("voice", provider.ttsVoice)
            )
        }
    }
}

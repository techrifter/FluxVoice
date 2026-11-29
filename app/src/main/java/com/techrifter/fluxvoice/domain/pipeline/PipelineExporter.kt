package com.techrifter.fluxvoice.domain.pipeline

import com.techrifter.fluxvoice.domain.model.PipelineConfig

data class PipelineExportResult(
    val mainSourceCode: String,
    val customProviderTemplates: Map<String, String>, // ClassName to Code
    val dependencies: List<String>,
    val imports: List<String>,
    val warnings: List<String>,
    val setupInstructions: String
) {
    fun toFormattedString(): String = buildString {
        if (setupInstructions.isNotBlank()) {
            append("// ── Setup Instructions ────────────────────────────────────────────────────────\n")
            append(setupInstructions.trimIndent().lines().joinToString("\n") { "// $it" })
            append("\n\n")
        }

        if (warnings.isNotEmpty()) {
            append("// ── Warnings ──────────────────────────────────────────────────────────────────\n")
            warnings.forEach { append("// ⚠️ $it\n") }
            append("\n")
        }

        if (dependencies.isNotEmpty()) {
            append("// ── Dependencies (app/build.gradle.kts) ─────────────────────────────────────\n")
            dependencies.forEach { append("// implementation(\"$it\")\n") }
            append("\n")
        }

        if (imports.isNotEmpty()) {
            append("// ── Imports ───────────────────────────────────────────────────────────────────\n")
            imports.forEach { append("import $it\n") }
            append("\n")
        }

        append("// ── Main Pipeline ─────────────────────────────────────────────────────────────\n")
        append(mainSourceCode.trimIndent())
        append("\n\n")

        if (customProviderTemplates.isNotEmpty()) {
            append("// ── Custom Provider Implementations ───────────────────────────────────────────\n")
            append("// The following templates implement the actual FluxVoice SDK interfaces.\n")
            append("// Move them to their own files and complete the TODOs.\n\n")
            customProviderTemplates.forEach { (_, code) ->
                append(code.trimIndent())
                append("\n\n")
            }
        }
    }
}

object PipelineExporter {

    /**
     * Generates standard Kotlin code using FluxVoice SDK Compose API
     * matching the exact configuration of the given pipeline.
     */
    fun exportToKotlinSdk(config: PipelineConfig): PipelineExportResult {
        val dependencies = mutableListOf("com.techrifter.fluxvoice:fluxvoice-compose:1.1.0")
        val imports = mutableListOf("com.techrifter.fluxvoice.compose.rememberFluxVoice")
        val templates = mutableMapOf<String, String>()
        val warnings = mutableListOf<String>()
        var setupInstructions = ""
        
        val sttCode = when (val providerId = config.sttProviderId.lowercase()) {
            "deepgram" -> {
                dependencies.add("com.techrifter.fluxvoice:fluxvoice-stt-deepgram:1.1.0")
                imports.add("com.techrifter.fluxvoice.stt.deepgram.DeepgramSttProvider")
                """
sttProvider = DeepgramSttProvider(
    apiKey = "YOUR_DEEPGRAM_KEY",
    model = ${kotlinStringLiteral(config.sttModelId.ifBlank { "nova-3" })},
    endpointingMs = ${config.sttEndpointingMs}
)"""
            }
            "custom" -> {
                imports.add("com.techrifter.fluxvoice.core.stt.SttProvider")
                templates["MyCustomSttProvider"] = generateSttTemplate()
                warnings.add("Custom STT requires developer implementation. Check the Templates tab.")
                """
// The selected STT provider requires a custom implementation.
// See the 'Templates' tab for the MyCustomSttProvider template.
sttProvider = MyCustomSttProvider()"""
            }
            else -> {
                imports.add("com.techrifter.fluxvoice.core.stt.SttProvider")
                templates["MyCustomSttProvider"] = generateSttTemplate()
                warnings.add("Unknown STT provider '$providerId'. Generated custom STT template. Check the Templates tab.")
                """
// Unknown STT provider '$providerId' requires a custom implementation.
// See the 'Templates' tab for the MyCustomSttProvider template.
sttProvider = MyCustomSttProvider()"""
            }
        }

        val llmCode = when (val providerId = config.llmProviderId.lowercase()) {
            "groq", "gemini", "openai", "openrouter", "custom" -> {
                dependencies.add("com.techrifter.fluxvoice:fluxvoice-provider-llm:1.1.0")
                imports.add("com.techrifter.fluxvoice.provider.llm.OpenAiCompatibleLlmProvider")
                val baseUrl = when (providerId) {
                    "groq" -> "https://api.groq.com/openai/v1/chat/completions"
                    "gemini" -> "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions"
                    "openai" -> "https://api.openai.com/v1/chat/completions"
                    "openrouter" -> "https://openrouter.ai/api/v1/chat/completions"
                    else -> {
                        val customUrl = config.customEndpointUrl.trim().ifBlank { "https://api.your-provider.com/v1/chat/completions" }
                        if (!customUrl.contains("/chat/completions")) {
                            if (customUrl.endsWith("/")) "${customUrl}chat/completions" else "$customUrl/chat/completions"
                        } else customUrl
                    }
                }
                val keyPlaceholder = if (providerId == "custom") "YOUR_CUSTOM_API_KEY" else "YOUR_${providerId.uppercase()}_KEY"
                val customHeadersStr = if (providerId == "openrouter") {
                    ",\n            customHeaders = mapOf(\"HTTP-Referer\" to \"YOUR_SITE_URL\", \"X-Title\" to \"YOUR_APP_NAME\")"
                } else {
                    ""
                }
                """
llmProvider = OpenAiCompatibleLlmProvider(
    apiKey = "$keyPlaceholder",
    modelId = ${kotlinStringLiteral(config.llmModelId)},
    baseUrl = ${kotlinStringLiteral(baseUrl)}$customHeadersStr
)"""
            }
            else -> {
                imports.add("com.techrifter.fluxvoice.core.llm.LlmProvider")
                templates["MyCustomLlmProvider"] = generateLlmTemplate()
                warnings.add("Unknown LLM provider '$providerId'. Generated custom LLM template. Check the Templates tab.")
                """
// Unknown LLM provider '$providerId' requires a custom implementation.
// See the 'Templates' tab for the MyCustomLlmProvider template.
llmProvider = MyCustomLlmProvider()"""
            }
        }

        val ttsCode = when (val providerId = config.ttsProviderId.lowercase()) {
            "cartesia" -> {
                dependencies.add("com.techrifter.fluxvoice:fluxvoice-tts-cartesia:1.1.0")
                imports.add("com.techrifter.fluxvoice.tts.cartesia.CartesiaTtsProvider")
                """
ttsProvider = CartesiaTtsProvider(
    apiKey = "YOUR_CARTESIA_KEY",
    voiceId = ${kotlinStringLiteral(config.ttsVoiceId)}
)"""
            }
            "android" -> {
                "" // Handled in callbacks
            }
            "custom" -> {
                imports.add("com.techrifter.fluxvoice.core.tts.TtsProvider")
                templates["MyCustomTtsProvider"] = generateTtsTemplate()
                warnings.add("Custom TTS requires developer implementation. Check the Templates tab.")
                """
// The selected TTS provider requires a custom implementation.
// See the 'Templates' tab for the MyCustomTtsProvider template.
ttsProvider = MyCustomTtsProvider()"""
            }
            else -> {
                imports.add("com.techrifter.fluxvoice.core.tts.TtsProvider")
                templates["MyCustomTtsProvider"] = generateTtsTemplate()
                warnings.add("Unknown TTS provider '$providerId'. Generated custom TTS template. Check the Templates tab.")
                """
// Unknown TTS provider '$providerId' requires a custom implementation.
// See the 'Templates' tab for the MyCustomTtsProvider template.
ttsProvider = MyCustomTtsProvider()"""
            }
        }

        val callbacksCode = if (config.ttsProviderId.lowercase() == "android") {
            """
// System TTS Fallback: We catch the LLM response and speak it using TextToSpeech
onResponse { response ->
    Log.d("FV", "AI said: ${'$'}response")
    // Example assuming 'tts' is an instance of android.speech.tts.TextToSpeech
    // tts.speak(response, TextToSpeech.QUEUE_FLUSH, null, null)
}
onTurnMetrics { metrics ->
    Log.d("FV", "Latency: " + metrics.timeToFirstAudioMs + "ms")
}"""
        } else {
            """
onTurnMetrics { metrics ->
    Log.d("FV", "Latency: " + metrics.timeToFirstAudioMs + "ms")
}"""
        }.trimIndent()

        val mainSource = """
val fluxVoice = rememberFluxVoice {
${sttCode.lines().joinToString("\n") { if (it.isNotBlank()) "    $it" else "" }}
    
${llmCode.lines().joinToString("\n") { if (it.isNotBlank()) "    $it" else "" }}
${if (ttsCode.isNotBlank()) "\n" + ttsCode.lines().joinToString("\n") { if (it.isNotBlank()) "    $it" else "" } + "\n" else ""}
    systemPrompt = ${kotlinStringLiteral(config.systemPrompt)}
    temperature = ${config.temperature}f
    speechRate = ${config.speechRate}f
    pitch = ${config.pitch}f
    vadEnabled = ${config.vadEnabled}
    vadSensitivity = ${config.vadSensitivity}
    backchannelEnabled = ${config.backchannelEnabled}
    
${callbacksCode.lines().joinToString("\n") { if (it.isNotBlank()) "    $it" else "" }}
}
""".trimIndent()

        if (config.ttsProviderId.lowercase() == "android") {
            setupInstructions = "Since you selected Android System TTS, you need to initialize an android.speech.tts.TextToSpeech instance in your Activity/Fragment, and handle the onResponse callback to trigger the speech output."
            imports.add("android.speech.tts.TextToSpeech")
            imports.add("android.util.Log")
        } else {
            imports.add("android.util.Log")
            setupInstructions = "Include the provided dependencies in your build.gradle.kts and replace the YOUR_*_KEY placeholders with your actual API keys. Be careful not to commit secrets to version control."
        }
        
        return PipelineExportResult(
            mainSourceCode = mainSource,
            customProviderTemplates = templates,
            dependencies = dependencies.distinct(),
            imports = imports.distinct().sorted(),
            warnings = warnings,
            setupInstructions = setupInstructions
        )
    }

    private fun generateSttTemplate() = """
// ── CUSTOM STT PROVIDER TEMPLATE ───────────────────────────────────────────────
// Move this to its own file (e.g. MyCustomSttProvider.kt)
import com.techrifter.fluxvoice.core.stt.SttProvider
import com.techrifter.fluxvoice.core.state.SttState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class MyCustomSttProvider : SttProvider {
    private val _state = MutableStateFlow<SttState>(SttState.Idle)
    override val state: StateFlow<SttState> = _state.asStateFlow()

    override fun startListening() {
        _state.value = SttState.Listening
        // TODO: Implement your custom STT recording and streaming logic here.
        // Update _state.value = SttState.PartialResult(text) as words arrive.
        // Update _state.value = SttState.FinalResult(text) when utterance finishes.
    }

    override fun stopListening() {
        // TODO: Stop recording
        _state.value = SttState.Idle
    }
    
    override fun preConnect() {
        // Optional: Pre-warm the connection
    }

    override fun destroy() {
        _state.value = SttState.Idle
        // TODO: Cleanup resources
    }
}
""".trimIndent()

    private fun generateLlmTemplate() = """
// ── CUSTOM LLM PROVIDER TEMPLATE ───────────────────────────────────────────────
// Move this to its own file (e.g. MyCustomLlmProvider.kt)
import com.techrifter.fluxvoice.core.llm.LlmProvider
import com.techrifter.fluxvoice.core.model.GenerationConfig
import com.techrifter.fluxvoice.core.model.Message
import com.techrifter.fluxvoice.core.streaming.StreamEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

class MyCustomLlmProvider : LlmProvider {
    override fun streamChat(
        messages: List<Message>,
        config: GenerationConfig
    ): Flow<StreamEvent> = flow {
        emit(StreamEvent.Start)
        // TODO: Implement your custom LLM API call here.
        // Use config.systemPrompt, config.temperature, config.maxOutputTokens
        // As chunks arrive: emit(StreamEvent.Token(text))
        // Finally: emit(StreamEvent.Done)
    }
}
""".trimIndent()

    private fun generateTtsTemplate() = """
// ── CUSTOM TTS PROVIDER TEMPLATE ───────────────────────────────────────────────
// Move this to its own file (e.g. MyCustomTtsProvider.kt)
import com.techrifter.fluxvoice.core.tts.TtsProvider
import com.techrifter.fluxvoice.core.state.TtsState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class MyCustomTtsProvider : TtsProvider {
    private val _state = MutableStateFlow<TtsState>(TtsState.Idle)
    override val state: StateFlow<TtsState> = _state.asStateFlow()

    override fun speak(text: String, utteranceId: String) {
        _state.value = TtsState.Speaking
        // TODO: Implement your custom TTS logic here.
        // Set _state.value = TtsState.Idle when playback is fully finished.
    }

    override fun stop() {
        _state.value = TtsState.Idle
        // TODO: Stop ongoing playback immediately
    }

    override fun setSpeechRate(rate: Float) {
        // Optional
    }

    override fun setPitch(pitch: Float) {
        // Optional
    }

    override fun shutdown() {
        _state.value = TtsState.Idle
        // TODO: Cleanup resources
    }
}
""".trimIndent()

    private fun kotlinStringLiteral(value: String): String = buildString {

        append('"')
        value.forEach { char ->
            when (char) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '$' -> {
                    append('\\')
                    append('$')
                }
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> {
                    if (char.code < 0x20) {
                        append("\\u")
                        append(char.code.toString(16).padStart(4, '0'))
                    } else {
                        append(char)
                    }
                }
            }
        }
        append('"')
    }
}

package tw.nekomimi.nekogram.llm.utils

import org.json.JSONObject
import xyz.nextalone.nagram.NaConfig

// Ported from Nagram XF (GPL-3.0). The preset registry of XF is replaced by the base URLs our
// LLM translator uses for the same providers (see LLMTranslator.providerUrls).
object LlmModelUtil {

    private const val PRESET_GEMINI = 1
    private const val PRESET_OPENROUTER = 2
    private const val PRESET_VERCEL_AI_GATEWAY = 3
    private const val GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/openai"
    private const val OPENROUTER_BASE_URL = "https://openrouter.ai/api/v1"
    private const val VERCEL_AI_GATEWAY_BASE_URL = "https://ai-gateway.vercel.sh/v1"

    private val thoughtTagRegex = Regex(
        "<(?:think|thought)>.*?</(?:think|thought)>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )

    @JvmStatic
    fun getBaseModelName(model: String?): String {
        if (model.isNullOrBlank()) {
            return ""
        }
        return model.trim().substringAfterLast('/')
    }

    @JvmStatic
    fun isGPT5(model: String?): Boolean {
        val base = getBaseModelName(model).lowercase()
        return !base.startsWith("gpt-5.") && base.startsWith("gpt-5") && !base.contains("instant") && !base.contains("chat")
    }

    @JvmStatic
    fun isGemma4(model: String?): Boolean {
        val base = getBaseModelName(model).lowercase()
        return base.contains("gemma4") || base.contains("gemma-4")
    }

    @JvmStatic
    fun isGemini3(model: String?): Boolean {
        return getBaseModelName(model).lowercase().startsWith("gemini-3")
    }

    @JvmStatic
    fun isGeminiLegacy(model: String?): Boolean {
        val base = getBaseModelName(model).lowercase()
        return base.startsWith("gemini-2") || base.startsWith("gemini-3-") || base.startsWith("gemini-3.1")
    }

    @JvmStatic
    fun isDeepSeekV4(model: String?): Boolean {
        return getBaseModelName(model).lowercase().startsWith("deepseek-v4")
    }

    @JvmStatic
    fun isReasoning(model: String?): Boolean {
        return isOpenaiCompatibleReasoning(model) || isGemma4(model) || isDeepSeekV4(model)
    }

    @JvmStatic
    fun isOpenaiCompatibleReasoning(model: String?): Boolean {
        val base = getBaseModelName(model).lowercase()
        return base.contains("gemini") && base.contains("flash")
                || (base.startsWith("gpt-5") && !base.contains("instant") && !base.contains("chat"))
                || base.startsWith("gpt-oss")
                || base.startsWith("grok-4.3")
                || base.startsWith("glm-5")
                || base.startsWith("hy3")
                || base.startsWith("inkling")
                || base.startsWith("kimi-k2.5") || base.startsWith("kimi-k2.6") || base.startsWith("kimi-k3")
                || base.startsWith("nemotron-3")
                || base.startsWith("qwen3")
    }

    @JvmStatic
    fun getReasoningEffort(model: String?): String {
        val base = getBaseModelName(model).lowercase()
        return when {
            base.startsWith("gpt-oss") -> "low"
            base.startsWith("gpt-5.") -> "none"
            base.startsWith("gpt-5") -> "minimal"
            base.startsWith("gemini") && (base.endsWith("latest") || !isGeminiLegacy(model)) -> "minimal"
            isGemma4(model) -> "minimal"
            else -> "none"
        }
    }

    const val THINKING_OFF = 0
    const val THINKING_LOW = 1
    const val THINKING_DEFAULT = 2

    @JvmStatic
    fun getThinkingLevel(): Int = NaConfig.llmThinkingLevel.Int().coerceIn(THINKING_OFF, THINKING_DEFAULT)

    private fun isGeminiFamily(model: String?): Boolean = getBaseModelName(model).lowercase().startsWith("gemini")

    /**
     * Thinking makes Gemini 3.x flash answer in tens of seconds (it thinks before the first token);
     * the "thinking" setting trades depth for speed: Off asks for the least reasoning the model
     * allows (none / minimal), Low asks Gemini for a small budget, Default sends nothing.
     */
    @JvmStatic
    fun applyReasoningParameters(requestJson: JSONObject, url: String?, model: String?) {
        val level = getThinkingLevel()
        if (level == THINKING_DEFAULT) {
            return
        }
        val providerPreset = when (url?.trim()?.removeSuffix("/")) {
            GEMINI_BASE_URL -> PRESET_GEMINI
            OPENROUTER_BASE_URL -> PRESET_OPENROUTER
            VERCEL_AI_GATEWAY_BASE_URL -> PRESET_VERCEL_AI_GATEWAY
            else -> null
        }
        // flash-lite does not think unless asked to; a "low" budget would only make it slower
        if (level == THINKING_LOW && isGeminiFamily(model) && !getBaseModelName(model).lowercase().contains("lite")) {
            applyGeminiLow(requestJson, providerPreset, model)
            return
        }
        if (!isReasoning(model)) {
            return
        }
        if (isGemma4(model) && providerPreset != PRESET_GEMINI) {
            return
        }
        applyReasoningParametersInternal(requestJson, providerPreset, model)
    }

    private fun applyGeminiLow(requestJson: JSONObject, providerPreset: Int?, model: String?) {
        when (providerPreset) {
            PRESET_OPENROUTER -> requestJson.put("reasoning", JSONObject().put("effort", "low"))
            PRESET_VERCEL_AI_GATEWAY -> {
                val thinkingConfig = if (isGemini3(model)) {
                    JSONObject().put("thinkingLevel", "low")
                } else {
                    JSONObject().put("thinkingBudget", 1024)
                }
                putProviderOptions(requestJson, "google", JSONObject().put("thinkingConfig", thinkingConfig))
            }
            else -> requestJson.put("reasoning_effort", "low")
        }
    }

    private fun applyReasoningParametersInternal(requestJson: JSONObject, providerPreset: Int?, model: String?) {
        if (providerPreset != null && applyReasoningParametersRouter(requestJson, providerPreset, model)) {
            return
        }
        applyReasoningParametersOriginal(requestJson, model)
    }

    private fun applyReasoningParametersOriginal(requestJson: JSONObject, model: String?) {
        if (isOpenaiCompatibleReasoning(model) || isGemma4(model)) {
            requestJson.put("reasoning_effort", getReasoningEffort(model))
        } else if (isDeepSeekV4(model)) {
            requestJson.put("thinking", JSONObject().put("type", "disabled"))
        }
    }

    private fun applyReasoningParametersRouter(requestJson: JSONObject, providerPreset: Int, model: String?): Boolean {
        val routerProvider = getRouterModelProvider(model) ?: return false
        return when (providerPreset) {
            PRESET_OPENROUTER -> {
                when (routerProvider) {
                    "google" -> {
                        requestJson.put("reasoning", JSONObject().put("effort", getReasoningEffort(model)))
                        return true
                    }
                    "openai" -> {
                        if (model?.contains("gpt-oss") ?: return false) {
                            requestJson.put("reasoning", JSONObject().put("effort", "minimal"))
                            return true
                        }
                    }
                }
                requestJson.put("reasoning", JSONObject().put("effort", "none"))
                true
            }
            PRESET_VERCEL_AI_GATEWAY -> {
                when (routerProvider) {
                    "google" -> {
                        val thinkingConfig = if (isGemini3(model)) {
                            JSONObject().put("thinkingLevel", "minimal")
                        } else {
                            JSONObject().put("thinkingBudget", 0)
                        }
                        putProviderOptions(
                            requestJson,
                            "google",
                            JSONObject().put("thinkingConfig", thinkingConfig)
                        )
                        return true
                    }
                    "deepseek" -> {
                        if (isDeepSeekV4(model)) {
                            putProviderOptions(
                                requestJson,
                                "deepseek",
                                JSONObject().put("thinking", JSONObject().put("type", "disabled"))
                            )
                            return true
                        }
                    }
                }
                putProviderOptions(
                    requestJson,
                    routerProvider,
                    JSONObject().put("reasoning", JSONObject().put("effort", "none"))
                )
                true
            }
            else -> false
        }
    }

    private fun getRouterModelProvider(model: String?): String? {
        if (model.isNullOrBlank() || !model.contains('/')) {
            return null
        }
        return model.trim().substringBefore('/').lowercase()
    }

    private fun putProviderOptions(requestJson: JSONObject, provider: String, options: JSONObject) {
        val providerOptions = requestJson.optJSONObject("providerOptions") ?: JSONObject().also {
            requestJson.put("providerOptions", it)
        }
        providerOptions.put(provider, options)
    }

    @JvmStatic
    fun supportsTemperature(model: String?): Boolean {
        val base = getBaseModelName(model).lowercase()
        return !base.startsWith("gpt-5") && (!base.startsWith("gemini") || isGeminiLegacy(model))
    }

    @JvmStatic
    fun stripModelsPrefix(models: List<String?>?): List<String> {
        if (models.isNullOrEmpty()) {
            return emptyList()
        }
        val out = LinkedHashSet<String>()
        for (model in models) {
            if (model == null) {
                continue
            }
            var id = model.trim()
            if (id.startsWith("models/")) {
                id = id.substring("models/".length)
            }
            if (id.isNotEmpty()) {
                out.add(id)
            }
        }
        return out.toList()
    }

    @JvmStatic
    fun isOpenRouterFreeModel(modelId: String?): Boolean {
        if (modelId.isNullOrBlank()) {
            return false
        }
        return modelId.trim().endsWith(":free", ignoreCase = true)
    }

    @JvmStatic
    fun sanitizeResponse(model: String?, content: String?): String {
        if (content.isNullOrBlank()) {
            return ""
        }
        val trimmed = content.trim()
        val stripped = thoughtTagRegex.replace(trimmed, "").trim()
        return stripped.ifEmpty { trimmed }
    }
}

package tw.nekomimi.nekogram.llm;

/**
 * Provider ids of the LLM translator (same numbers as {@code LLMTranslator.PROVIDER_*}, which is
 * the order of the provider picker) plus the per provider facts the model list needs.
 * Pure Java so the model rules can be checked without Android.
 */
public final class LlmProviders {

    public static final int OPENAI = 0;
    public static final int GEMINI = 1;
    public static final int GROQ = 2;
    public static final int DEEPSEEK = 3;
    public static final int XAI = 4;
    public static final int ZHIPUAI = 5;
    public static final int MISTRAL = 6;
    public static final int OPENROUTER = 7;
    public static final int QWEN = 8;
    public static final int MOONSHOT = 9;
    public static final int SILICONFLOW = 10;
    public static final int CUSTOM = 11;
    public static final int CEREBRAS = 12;
    public static final int OLLAMA_CLOUD = 13;
    public static final int VERCEL_AI_GATEWAY = 14;

    public static final int COUNT = 15;

    private LlmProviders() {
    }

    /**
     * Model used when nothing is chosen yet. Groq retired llama-3.3-70b-versatile (Dec 2026) and
     * new Gemini keys no longer get gemini-2.5-flash, so the defaults follow what keys list now;
     * the fetched list of the key always wins over this.
     */
    public static String getDefaultModel(int provider) {
        switch (provider) {
            case OPENAI: return "gpt-4.1-mini";
            case GEMINI: return "gemini-3.5-flash-lite";
            case GROQ: return "openai/gpt-oss-120b";
            case DEEPSEEK: return "deepseek-chat";
            case XAI: return "grok-3-mini-fast";
            case ZHIPUAI: return "GLM-4-Flash";
            case MISTRAL: return "mistral-small-latest";
            case OPENROUTER: return "meta-llama/llama-3.3-70b-instruct";
            case QWEN: return "qwen-turbo-latest";
            case MOONSHOT: return "moonshot-v1-8k";
            case SILICONFLOW: return "Qwen/Qwen2.5-7B-Instruct";
            case CEREBRAS: return "llama-3.3-70b";
            case OLLAMA_CLOUD: return "gpt-oss:120b";
            case VERCEL_AI_GATEWAY: return "openai/gpt-4.1-mini";
            default: return null;
        }
    }

    /** Fast, capable models to prefer when the key's list has them (first match wins). */
    public static String[] getPreferredModels(int provider) {
        switch (provider) {
            case GEMINI: return new String[]{"gemini-3.5-flash-lite", "gemini-3.5-flash", "gemini-3.1-flash-lite", "gemini-flash-lite-latest"};
            case GROQ: return new String[]{"openai/gpt-oss-120b", "openai/gpt-oss-20b"};
            case CEREBRAS: return new String[]{"gpt-oss-120b", "llama-3.3-70b"};
            default: return new String[0];
        }
    }

    /**
     * Models a provider has retired for everyone, so a stored one is replaced even before the
     * key's model list is fetched.
     */
    public static boolean isRetired(int provider, String model) {
        if (model == null) return false;
        String id = model.trim();
        if (provider == GROQ) {
            return id.equals("llama-3.3-70b-versatile") || id.equals("llama-3.1-8b-instant")
                    || id.equals("gemma2-9b-it") || id.equals("mixtral-8x7b-32768");
        }
        return false;
    }

    /** Gateways that serve models of many vendors, so any model name can be valid there. */
    public static boolean isRouter(int provider) {
        return provider == OPENROUTER || provider == VERCEL_AI_GATEWAY || provider == CUSTOM
                || provider == OLLAMA_CLOUD || provider == SILICONFLOW;
    }

    /** English provider name (the picker uses the localized one). */
    public static String getEnglishName(int provider) {
        switch (provider) {
            case OPENAI: return "OpenAI";
            case GEMINI: return "Gemini";
            case GROQ: return "Groq";
            case DEEPSEEK: return "DeepSeek";
            case XAI: return "xAI";
            case ZHIPUAI: return "Zhipu AI";
            case MISTRAL: return "Mistral";
            case OPENROUTER: return "OpenRouter";
            case QWEN: return "Qwen";
            case MOONSHOT: return "Moonshot";
            case SILICONFLOW: return "SiliconFlow";
            case CUSTOM: return "Custom";
            case CEREBRAS: return "Cerebras";
            case OLLAMA_CLOUD: return "Ollama Cloud";
            case VERCEL_AI_GATEWAY: return "Vercel AI Gateway";
            default: return "LLM";
        }
    }
}

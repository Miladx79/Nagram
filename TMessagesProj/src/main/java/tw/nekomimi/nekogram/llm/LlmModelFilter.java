package tw.nekomimi.nekogram.llm;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps only the models of a /models listing that can answer a plain text chat, and sorts them
 * newest first. Pure Java (no Android types) so the rules stay easy to verify.
 *
 * Gemini: models.list entries must support generateContent, and the media / agent / audio
 * variants that also advertise it are dropped by name. OpenAI compatible providers: speech,
 * embedding, moderation, guard and image models are dropped by name, inactive Groq models and
 * OpenRouter models without text output are dropped by their metadata.
 */
public final class LlmModelFilter {

    private LlmModelFilter() {
    }

    /** One entry of a provider's model listing; unknown metadata stays at its default. */
    public static final class ModelInfo {
        public final String id;
        /** Unix seconds (OpenAI style "created"), 0 when the provider does not say. */
        public long created;
        /** False when the provider marks the model inactive (Groq). */
        public boolean active = true;
        /** False when the provider says the model produces no text (OpenRouter modalities). */
        public boolean textOutput = true;
        /** Gemini supportedGenerationMethods, null when the listing has none. */
        public List<String> methods;

        public ModelInfo(String id) {
            this.id = id;
        }
    }

    // Names of Gemini entries that list generateContent but are not text chat models.
    private static final String[] GEMINI_EXCLUDE = {
            "tts", "image", "imagen", "nano-banana", "veo", "lyria", "audio", "live", "transcribe",
            "embedding", "embed", "aqa", "computer-use", "deep-research", "robotics", "antigravity",
            "omni", "customtools"
    };

    // Names of OpenAI compatible entries that are not chat completion models.
    private static final String[] OPENAI_EXCLUDE = {
            "whisper", "tts", "embed", "guard", "moderation", "dall-e", "dalle", "image", "audio",
            "realtime", "transcribe", "search-preview", "orpheus", "playai", "speech", "davinci",
            "babbage", "sora", "codex", "rerank", "ocr", "computer-use", "veo", "imagen", "lyria"
    };

    private static final Pattern GEMINI_VERSION = Pattern.compile("^(?:models/)?gemini-(\\d+(?:\\.\\d+)?)");
    private static final Pattern GEMMA_VERSION = Pattern.compile("^(?:models/)?gemma-(\\d+(?:\\.\\d+)?)");

    public static String stripModelsPrefix(String id) {
        if (id == null) return "";
        String trimmed = id.trim();
        return trimmed.startsWith("models/") ? trimmed.substring("models/".length()) : trimmed;
    }

    /** True for the Gemini catalog (native or its OpenAI compatible surface). */
    public static boolean isGeminiCatalog(int provider, String baseUrl) {
        return provider == LlmProviders.GEMINI
                || (baseUrl != null && baseUrl.toLowerCase(Locale.ROOT).contains("generativelanguage.googleapis.com"));
    }

    public static boolean isGeminiChatModel(ModelInfo info) {
        if (info == null || info.id == null) return false;
        if (info.methods != null && !info.methods.contains("generateContent")) return false;
        String id = stripModelsPrefix(info.id).toLowerCase(Locale.ROOT);
        if (id.isEmpty()) return false;
        if (!(id.startsWith("gemini") || id.startsWith("gemma") || id.startsWith("learnlm"))) return false;
        for (String bad : GEMINI_EXCLUDE) {
            if (id.contains(bad)) return false;
        }
        return true;
    }

    public static boolean isOpenAiChatModel(ModelInfo info) {
        if (info == null || info.id == null) return false;
        if (!info.active || !info.textOutput) return false;
        String id = info.id.trim().toLowerCase(Locale.ROOT);
        if (id.isEmpty()) return false;
        for (String bad : OPENAI_EXCLUDE) {
            if (id.contains(bad)) return false;
        }
        return true;
    }

    /** Filters and sorts a listing; returns unique bare ids, newest first. */
    public static List<String> filterAndSort(int provider, String baseUrl, Collection<ModelInfo> models) {
        ArrayList<ModelInfo> kept = new ArrayList<>();
        boolean gemini = isGeminiCatalog(provider, baseUrl);
        if (models != null) {
            for (ModelInfo info : models) {
                if (gemini ? isGeminiChatModel(info) : isOpenAiChatModel(info)) {
                    kept.add(info);
                }
            }
        }
        if (gemini) {
            kept.sort(GEMINI_ORDER);
        } else {
            boolean hasDates = false;
            for (ModelInfo info : kept) {
                if (info.created > 0) {
                    hasDates = true;
                    break;
                }
            }
            kept.sort(hasDates ? CREATED_ORDER : NAME_ORDER);
        }
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (ModelInfo info : kept) {
            out.add(gemini ? stripModelsPrefix(info.id) : info.id.trim());
        }
        return new ArrayList<>(out);
    }

    private static final Comparator<ModelInfo> NAME_ORDER = (a, b) -> a.id.compareToIgnoreCase(b.id);

    private static final Comparator<ModelInfo> CREATED_ORDER = (a, b) -> {
        int c = Long.compare(b.created, a.created);
        return c != 0 ? c : a.id.compareToIgnoreCase(b.id);
    };

    private static final Comparator<ModelInfo> GEMINI_ORDER = (a, b) -> {
        String x = stripModelsPrefix(a.id).toLowerCase(Locale.ROOT);
        String y = stripModelsPrefix(b.id).toLowerCase(Locale.ROOT);
        int c = Integer.compare(geminiGroup(x), geminiGroup(y));
        if (c != 0) return c;
        c = Double.compare(version(y), version(x));
        if (c != 0) return c;
        c = Integer.compare(isPreview(x) ? 1 : 0, isPreview(y) ? 1 : 0);
        if (c != 0) return c;
        c = Integer.compare(tier(x), tier(y));
        if (c != 0) return c;
        return x.compareTo(y);
    };

    // 0 versioned Gemini, 1 Gemini aliases (flash-latest...), 2 Gemma, 3 anything else
    private static int geminiGroup(String id) {
        if (GEMINI_VERSION.matcher(id).find()) return 0;
        if (id.startsWith("gemini")) return 1;
        if (id.startsWith("gemma")) return 2;
        return 3;
    }

    private static double version(String id) {
        Matcher m = GEMINI_VERSION.matcher(id);
        if (!m.find()) {
            m = GEMMA_VERSION.matcher(id);
            if (!m.find()) return 0;
        }
        try {
            return Double.parseDouble(m.group(1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static boolean isPreview(String id) {
        return id.contains("preview") || id.contains("-exp") || id.contains("experimental");
    }

    // flash, flash-lite, pro, the rest
    private static int tier(String id) {
        if (id.contains("flash-lite")) return 1;
        if (id.contains("flash")) return 0;
        if (id.contains("pro")) return 2;
        return 3;
    }

    /**
     * The model to fall back to for a provider when the stored one is not in its list: the
     * provider's recommended model when the key has it, else the first (newest) model.
     */
    public static String pickPreferred(int provider, List<String> models, String providerDefault) {
        if (models == null || models.isEmpty()) return providerDefault;
        for (String preferred : LlmProviders.getPreferredModels(provider)) {
            if (models.contains(preferred)) return preferred;
        }
        if (providerDefault != null && models.contains(providerDefault)) return providerDefault;
        return models.get(0);
    }

    /**
     * Whether a stored model name obviously belongs to another provider, for when no model list
     * of the key is cached yet (e.g. a Gemini model left in the Groq slot).
     */
    public static boolean looksForeign(int provider, String model) {
        if (model == null || model.trim().isEmpty()) return true;
        String id = model.trim().toLowerCase(Locale.ROOT);
        if (provider == LlmProviders.GEMINI) {
            String bare = stripModelsPrefix(id);
            return !(bare.startsWith("gemini") || bare.startsWith("gemma") || bare.startsWith("learnlm"));
        }
        if (LlmProviders.isRouter(provider)) return false;
        return id.startsWith("gemini") || id.startsWith("models/");
    }
}

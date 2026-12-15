package tw.nekomimi.nekogram.llm;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import tw.nekomimi.nekogram.transtale.source.LLMTranslator;
import tw.nekomimi.nekogram.utils.HttpClient;
import xyz.nextalone.nagram.NaConfig;

/**
 * Chat-capable models of each provider + API key, fetched from the provider's model listing
 * (Gemini: native models.list with supportedGenerationMethods), filtered and sorted by
 * {@link LlmModelFilter} and cached per provider and key hash. Models that answered 404 although
 * listed (Gemini lists models that new keys can no longer use) are remembered as unavailable and
 * left out of the pickers.
 */
public final class LlmModelCache {

    private static final String PREFS = "llm_models";
    private static final long MAX_AGE_MS = 24L * 60 * 60 * 1000;
    private static final String GEMINI_NATIVE = "https://generativelanguage.googleapis.com/v1beta";

    public interface Callback {
        /** Runs on the UI thread. {@code models} is null on failure, then {@code error} explains it. */
        void onResult(List<String> models, LlmErrors.Info error);
    }

    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final HashMap<String, ArrayList<Callback>> inFlight = new HashMap<>();

    private LlmModelCache() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String cacheKey(int provider, String apiKey) {
        String scope = provider == LlmProviders.CUSTOM ? "|" + customBaseUrl() : "";
        return provider + ":" + LlmKeyStore.hash(apiKey + scope);
    }

    // --- cache ---

    /** Cached usable models (unavailable ones removed), or null when never fetched. */
    public static List<String> get(int provider, String apiKey) {
        if (TextUtils.isEmpty(apiKey)) return null;
        String json = prefs().getString(cacheKey(provider, apiKey), null);
        if (json == null) return null;
        try {
            JSONObject o = new JSONObject(json);
            JSONArray models = o.optJSONArray("m");
            JSONArray bad = o.optJSONArray("u");
            LinkedHashSet<String> unavailable = new LinkedHashSet<>();
            if (bad != null) for (int i = 0; i < bad.length(); i++) unavailable.add(bad.optString(i));
            ArrayList<String> out = new ArrayList<>();
            if (models != null) {
                for (int i = 0; i < models.length(); i++) {
                    String id = models.optString(i);
                    if (!TextUtils.isEmpty(id) && !unavailable.contains(id)) out.add(id);
                }
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean isStale(int provider, String apiKey) {
        if (TextUtils.isEmpty(apiKey)) return false;
        String json = prefs().getString(cacheKey(provider, apiKey), null);
        if (json == null) return true;
        try {
            return System.currentTimeMillis() - new JSONObject(json).optLong("t", 0) > MAX_AGE_MS;
        } catch (Exception e) {
            return true;
        }
    }

    private static synchronized void store(int provider, String apiKey, List<String> models) {
        String key = cacheKey(provider, apiKey);
        JSONArray keepBad = new JSONArray();
        try {
            String old = prefs().getString(key, null);
            if (old != null) {
                JSONArray bad = new JSONObject(old).optJSONArray("u");
                if (bad != null) {
                    for (int i = 0; i < bad.length(); i++) {
                        if (models.contains(bad.optString(i))) keepBad.put(bad.optString(i));
                    }
                }
            }
            JSONObject o = new JSONObject()
                    .put("t", System.currentTimeMillis())
                    .put("m", new JSONArray(models))
                    .put("u", keepBad);
            prefs().edit().putString(key, o.toString()).apply();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** Remembers that {@code model} answered 404 for this key although the listing had it. */
    public static synchronized void markUnavailable(int provider, String apiKey, String model) {
        if (TextUtils.isEmpty(apiKey) || TextUtils.isEmpty(model)) return;
        String key = cacheKey(provider, apiKey);
        String id = LlmModelFilter.stripModelsPrefix(model);
        try {
            String old = prefs().getString(key, null);
            if (old == null) return;
            JSONObject o = new JSONObject(old);
            JSONArray models = o.optJSONArray("m");
            boolean listed = false;
            if (models != null) {
                for (int i = 0; i < models.length(); i++) {
                    if (id.equals(models.optString(i))) {
                        listed = true;
                        break;
                    }
                }
            }
            if (!listed) return;
            JSONArray bad = o.optJSONArray("u");
            if (bad == null) bad = new JSONArray();
            for (int i = 0; i < bad.length(); i++) {
                if (id.equals(bad.optString(i))) return;
            }
            bad.put(id);
            o.put("u", bad);
            prefs().edit().putString(key, o.toString()).apply();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** 404 seen for {@code key}: attributes it to the provider holding that key. */
    public static void markUnavailableForKey(String apiKey, String model) {
        int provider = LlmKeyStore.providerOfKey(apiKey);
        if (provider >= 0) markUnavailable(provider, apiKey, model);
    }

    // --- fetching ---

    private static String customBaseUrl() {
        String url = NaConfig.INSTANCE.getLlmApiUrl().String();
        if (TextUtils.isEmpty(url)) return "";
        return url.trim().replaceAll("/+$", "")
                .replaceAll("/chat/completions$", "")
                .replaceAll("/messages$", "")
                .replaceAll("/responses$", "");
    }

    /** Fetches in the background unless the cache is fresh; {@code callback} may be null. */
    public static void refreshIfStale(int provider, String apiKey, Callback callback) {
        if (TextUtils.isEmpty(apiKey)) return;
        if (!isStale(provider, apiKey)) {
            if (callback != null) {
                List<String> cached = get(provider, apiKey);
                AndroidUtilities.runOnUIThread(() -> callback.onResult(cached, null));
            }
            return;
        }
        fetch(provider, apiKey, callback);
    }

    public static void fetch(int provider, String apiKey, Callback callback) {
        if (TextUtils.isEmpty(apiKey)) {
            if (callback != null) {
                AndroidUtilities.runOnUIThread(() -> callback.onResult(null, LlmErrors.describe(0, "API key is empty", null)));
            }
            return;
        }
        String flightKey = cacheKey(provider, apiKey);
        synchronized (inFlight) {
            ArrayList<Callback> waiting = inFlight.get(flightKey);
            if (waiting != null) {
                if (callback != null) waiting.add(callback);
                return;
            }
            waiting = new ArrayList<>();
            if (callback != null) waiting.add(callback);
            inFlight.put(flightKey, waiting);
        }
        executor.execute(() -> {
            List<String> models = null;
            LlmErrors.Info error = null;
            try {
                FetchResult result = fetchBlocking(provider, apiKey);
                if (result.models != null) {
                    models = result.models;
                    store(provider, apiKey, models);
                    models = get(provider, apiKey);
                } else {
                    error = LlmErrors.describe(result.code, result.raw, null);
                }
            } catch (Exception e) {
                error = LlmErrors.describe(0, e.toString(), null);
            }
            ArrayList<Callback> waiting;
            synchronized (inFlight) {
                waiting = inFlight.remove(flightKey);
            }
            if (waiting == null) return;
            final List<String> finalModels = models;
            final LlmErrors.Info finalError = error;
            AndroidUtilities.runOnUIThread(() -> {
                for (Callback cb : waiting) cb.onResult(finalModels, finalError);
            });
        });
    }

    private static final class FetchResult {
        List<String> models;
        int code;
        String raw;
    }

    private static FetchResult fetchBlocking(int provider, String apiKey) throws Exception {
        String baseUrl;
        boolean anthropic = false;
        if (provider == LlmProviders.CUSTOM) {
            baseUrl = customBaseUrl();
            anthropic = NaConfig.INSTANCE.getLlmApiFormat().Int() == LLMTranslator.API_FORMAT_ANTHROPIC;
        } else {
            baseUrl = LLMTranslator.INSTANCE.getProviderUrl(provider);
        }
        FetchResult result = new FetchResult();
        if (TextUtils.isEmpty(baseUrl)) {
            result.raw = "API URL is empty";
            return result;
        }
        String key = apiKey.trim();
        if (provider == LlmProviders.GEMINI) {
            return fetchGeminiNative(key);
        }
        Request.Builder rb = new Request.Builder().url(baseUrl.replaceAll("/+$", "") + "/models").get();
        if (anthropic) {
            rb.header("x-api-key", key).header("anthropic-version", "2023-06-01");
        } else {
            rb.header("Authorization", "Bearer " + key);
        }
        try (Response response = HttpClient.INSTANCE.getLlmInstance().newCall(rb.build()).execute()) {
            ResponseBody body = response.body();
            String text = body != null ? body.string() : "";
            if (!response.isSuccessful()) {
                result.code = response.code();
                result.raw = text;
                return result;
            }
            result.models = LlmModelFilter.filterAndSort(provider, baseUrl, parseOpenAiListing(text));
            return result;
        }
    }

    private static FetchResult fetchGeminiNative(String key) throws Exception {
        FetchResult result = new FetchResult();
        ArrayList<LlmModelFilter.ModelInfo> all = new ArrayList<>();
        String pageToken = null;
        for (int page = 0; page < 10; page++) {
            String url = GEMINI_NATIVE + "/models?pageSize=1000" + (pageToken != null ? "&pageToken=" + java.net.URLEncoder.encode(pageToken, "UTF-8") : "");
            Request request = new Request.Builder().url(url).header("x-goog-api-key", key).get().build();
            try (Response response = HttpClient.INSTANCE.getLlmInstance().newCall(request).execute()) {
                ResponseBody body = response.body();
                String text = body != null ? body.string() : "";
                if (!response.isSuccessful()) {
                    result.code = response.code();
                    result.raw = text;
                    return result;
                }
                JSONObject json = new JSONObject(text);
                JSONArray models = json.optJSONArray("models");
                if (models != null) {
                    for (int i = 0; i < models.length(); i++) {
                        JSONObject m = models.optJSONObject(i);
                        if (m == null) continue;
                        String name = m.optString("name", "");
                        if (name.isEmpty()) continue;
                        LlmModelFilter.ModelInfo info = new LlmModelFilter.ModelInfo(name);
                        JSONArray methods = m.optJSONArray("supportedGenerationMethods");
                        if (methods != null) {
                            info.methods = new ArrayList<>();
                            for (int j = 0; j < methods.length(); j++) info.methods.add(methods.optString(j));
                        }
                        all.add(info);
                    }
                }
                pageToken = json.optString("nextPageToken", null);
                if (TextUtils.isEmpty(pageToken)) break;
            }
        }
        result.models = LlmModelFilter.filterAndSort(LlmProviders.GEMINI, GEMINI_NATIVE, all);
        return result;
    }

    /** OpenAI style {"data":[{id, created, active, architecture...}]} (or "models" / a bare array). */
    static List<LlmModelFilter.ModelInfo> parseOpenAiListing(String body) throws Exception {
        ArrayList<LlmModelFilter.ModelInfo> out = new ArrayList<>();
        String trimmed = body == null ? "" : body.trim();
        if (trimmed.isEmpty()) return out;
        JSONArray array;
        if (trimmed.startsWith("[")) {
            array = new JSONArray(trimmed);
        } else {
            JSONObject json = new JSONObject(trimmed);
            array = json.optJSONArray("data");
            if (array == null) array = json.optJSONArray("models");
            if (array == null) return out;
        }
        for (int i = 0; i < array.length(); i++) {
            Object item = array.opt(i);
            if (item instanceof String) {
                out.add(new LlmModelFilter.ModelInfo(((String) item).trim()));
                continue;
            }
            if (!(item instanceof JSONObject)) continue;
            JSONObject obj = (JSONObject) item;
            String id = obj.optString("id", "").trim();
            if (id.isEmpty()) id = obj.optString("name", "").trim();
            if (id.isEmpty()) continue;
            LlmModelFilter.ModelInfo info = new LlmModelFilter.ModelInfo(id);
            info.created = obj.optLong("created", 0);
            if (obj.has("active")) info.active = obj.optBoolean("active", true);
            JSONObject arch = obj.optJSONObject("architecture");
            if (arch != null) {
                JSONArray outputs = arch.optJSONArray("output_modalities");
                if (outputs != null) {
                    boolean text = false;
                    for (int j = 0; j < outputs.length(); j++) {
                        if ("text".equalsIgnoreCase(outputs.optString(j))) text = true;
                    }
                    info.textOutput = text;
                } else {
                    String modality = arch.optString("modality", "");
                    if (modality.contains("->") && !modality.substring(modality.indexOf("->")).contains("text")) {
                        info.textOutput = false;
                    }
                }
            }
            out.add(info);
        }
        return out;
    }

    // --- model choice per provider ---

    /** True when {@code model} answered 404 for this key although the listing had it. */
    public static boolean isUnavailable(int provider, String apiKey, String model) {
        if (TextUtils.isEmpty(apiKey) || TextUtils.isEmpty(model)) return false;
        String json = prefs().getString(cacheKey(provider, apiKey), null);
        if (json == null) return false;
        try {
            JSONArray bad = new JSONObject(json).optJSONArray("u");
            if (bad == null) return false;
            String id = LlmModelFilter.stripModelsPrefix(model);
            for (int i = 0; i < bad.length(); i++) {
                if (id.equals(bad.optString(i))) return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    /**
     * Makes the stored model of {@code provider} usable. Always replaced: an empty model, one
     * that obviously belongs to another provider, a retired one and one that answered 404.
     * With {@code strict} (provider switch, confirmed 404) also any model missing from the key's
     * fetched list; without it a custom model id the user typed is kept. The replacement is the
     * recommended / newest model of the list, else the provider default. Returns true when the
     * stored model changed.
     */
    public static boolean ensureValidModel(int provider, boolean strict) {
        tw.nekomimi.nekogram.config.ConfigItem config = LLMTranslator.getModelConfig(provider);
        if (config == null || provider == LlmProviders.CUSTOM) return false;
        String current = config.String() == null ? "" : config.String().trim();
        String key = LlmKeyStore.getActiveKey(provider);
        List<String> models = get(provider, key);
        boolean hasList = models != null && !models.isEmpty();
        boolean broken = current.isEmpty()
                || LlmModelFilter.looksForeign(provider, current)
                || LlmProviders.isRetired(provider, current)
                || isUnavailable(provider, key, current);
        boolean replace = broken || (strict && hasList && !models.contains(current));
        if (!replace) return false;
        String target = hasList
                ? LlmModelFilter.pickPreferred(provider, models, LlmProviders.getDefaultModel(provider))
                : LlmProviders.getDefaultModel(provider);
        if (target != null && !target.equals(current)) {
            config.setConfigString(target);
            return true;
        }
        return false;
    }
}

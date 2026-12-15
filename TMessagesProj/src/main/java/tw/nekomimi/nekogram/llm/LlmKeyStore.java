package tw.nekomimi.nekogram.llm;

import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import xyz.nextalone.nagram.NaConfig;

/**
 * Named API keys per LLM provider ("Gemini 1", "Gemini work", "Groq 1"...), in the order the user
 * arranged them, with one active key per provider. The translator starts with the active key and
 * moves down the list when a key is rate limited; AI Chat may pick its own account.
 *
 * Stored as JSON in {@code NaConfig.llmKeyring}. The old single comma-separated field
 * ({@code NaConfig.llmApiKeys}) is migrated once into the provider that was selected then, and is
 * kept mirrored (keys of the selected provider, active first) so older code paths and downgrades
 * still find a key.
 */
public final class LlmKeyStore {

    public static final class Entry {
        public final String id;
        public String label;
        public String key;

        Entry(String id, String label, String key) {
            this.id = id;
            this.label = label;
            this.key = key;
        }

        Entry copy() {
            return new Entry(id, label, key);
        }
    }

    private static final class ProviderKeys {
        String activeId;
        final ArrayList<Entry> keys = new ArrayList<>();
    }

    private static final Object sync = new Object();
    private static ProviderKeys[] providers;
    private static final ArrayList<Runnable> listeners = new ArrayList<>();

    private LlmKeyStore() {
    }

    // --- loading / saving ---

    private static void ensureLoaded() {
        if (providers != null) return;
        providers = new ProviderKeys[LlmProviders.COUNT];
        for (int i = 0; i < providers.length; i++) {
            providers[i] = new ProviderKeys();
        }
        String json = NaConfig.INSTANCE.getLlmKeyring().String();
        if (TextUtils.isEmpty(json)) {
            migrateLegacy();
            save();
            return;
        }
        try {
            JSONObject root = new JSONObject(json);
            JSONObject all = root.optJSONObject("providers");
            if (all != null) {
                for (int p = 0; p < providers.length; p++) {
                    JSONObject obj = all.optJSONObject(String.valueOf(p));
                    if (obj == null) continue;
                    ProviderKeys pk = providers[p];
                    pk.activeId = obj.optString("active", null);
                    JSONArray arr = obj.optJSONArray("keys");
                    if (arr == null) continue;
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject e = arr.optJSONObject(i);
                        if (e == null) continue;
                        String key = e.optString("key", "").trim();
                        if (key.isEmpty()) continue;
                        String id = e.optString("id", "");
                        if (id.isEmpty()) id = UUID.randomUUID().toString();
                        String label = e.optString("label", "");
                        if (label.trim().isEmpty()) label = defaultLabel(p, pk.keys.size() + 1);
                        pk.keys.add(new Entry(id, label, key));
                    }
                }
            }
        } catch (Exception e) {
            FileLog.e("LlmKeyStore: bad keyring", e);
        }
    }

    private static void migrateLegacy() {
        String legacy = NaConfig.INSTANCE.getLlmApiKeys().String();
        if (TextUtils.isEmpty(legacy)) return;
        int provider = NaConfig.INSTANCE.getLlmProvider().Int();
        if (provider < 0 || provider >= LlmProviders.COUNT) return;
        ProviderKeys pk = providers[provider];
        for (String part : legacy.split(",")) {
            String key = part.trim();
            if (key.isEmpty() || indexOfKey(pk, key) >= 0) continue;
            pk.keys.add(new Entry(UUID.randomUUID().toString(), defaultLabel(provider, pk.keys.size() + 1), key));
        }
        if (!pk.keys.isEmpty()) {
            pk.activeId = pk.keys.get(0).id;
        }
    }

    private static void save() {
        try {
            JSONObject all = new JSONObject();
            for (int p = 0; p < providers.length; p++) {
                ProviderKeys pk = providers[p];
                if (pk.keys.isEmpty()) continue;
                JSONArray arr = new JSONArray();
                for (Entry e : pk.keys) {
                    arr.put(new JSONObject().put("id", e.id).put("label", e.label).put("key", e.key));
                }
                JSONObject obj = new JSONObject().put("keys", arr);
                if (pk.activeId != null) obj.put("active", pk.activeId);
                all.put(String.valueOf(p), obj);
            }
            NaConfig.INSTANCE.getLlmKeyring().setConfigString(new JSONObject().put("v", 1).put("providers", all).toString());
        } catch (Exception e) {
            FileLog.e("LlmKeyStore: save failed", e);
        }
        mirrorLegacyField();
    }

    /** Keeps the old comma-separated field equal to the selected provider's keys (active first). */
    private static void mirrorLegacyField() {
        int provider = NaConfig.INSTANCE.getLlmProvider().Int();
        String joined = "";
        if (provider >= 0 && provider < providers.length) {
            joined = TextUtils.join(",", rotationLocked(provider, null));
        }
        if (!joined.equals(NaConfig.INSTANCE.getLlmApiKeys().String())) {
            NaConfig.INSTANCE.getLlmApiKeys().setConfigString(joined);
        }
    }

    private static ProviderKeys get(int provider) {
        ensureLoaded();
        if (provider < 0 || provider >= providers.length) return new ProviderKeys();
        return providers[provider];
    }

    private static int indexOfKey(ProviderKeys pk, String key) {
        for (int i = 0; i < pk.keys.size(); i++) {
            if (pk.keys.get(i).key.equals(key)) return i;
        }
        return -1;
    }

    private static int indexOfId(ProviderKeys pk, String id) {
        if (id == null) return -1;
        for (int i = 0; i < pk.keys.size(); i++) {
            if (pk.keys.get(i).id.equals(id)) return i;
        }
        return -1;
    }

    private static void notifyChanged() {
        ArrayList<Runnable> copy;
        synchronized (listeners) {
            copy = new ArrayList<>(listeners);
        }
        for (Runnable r : copy) {
            try {
                r.run();
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
    }

    public static void addListener(Runnable r) {
        synchronized (listeners) {
            if (!listeners.contains(r)) listeners.add(r);
        }
    }

    public static void removeListener(Runnable r) {
        synchronized (listeners) {
            listeners.remove(r);
        }
    }

    // --- queries ---

    public static List<Entry> getKeys(int provider) {
        synchronized (sync) {
            ArrayList<Entry> out = new ArrayList<>();
            for (Entry e : get(provider).keys) out.add(e.copy());
            return out;
        }
    }

    public static boolean hasKeys(int provider) {
        synchronized (sync) {
            return !get(provider).keys.isEmpty();
        }
    }

    /** The active key entry, or the first one when the active id is gone; null without keys. */
    public static Entry getActive(int provider) {
        synchronized (sync) {
            ProviderKeys pk = get(provider);
            if (pk.keys.isEmpty()) return null;
            int idx = indexOfId(pk, pk.activeId);
            return pk.keys.get(Math.max(idx, 0)).copy();
        }
    }

    public static String getActiveKey(int provider) {
        Entry e = getActive(provider);
        return e != null ? e.key : null;
    }

    public static Entry find(int provider, String id) {
        synchronized (sync) {
            ProviderKeys pk = get(provider);
            int idx = indexOfId(pk, id);
            return idx >= 0 ? pk.keys.get(idx).copy() : null;
        }
    }

    /** The entry holding {@code key} for any provider, or null; used to attribute quota headers. */
    public static Entry findByKey(String key) {
        if (TextUtils.isEmpty(key)) return null;
        synchronized (sync) {
            ensureLoaded();
            for (ProviderKeys pk : providers) {
                int idx = indexOfKey(pk, key);
                if (idx >= 0) return pk.keys.get(idx).copy();
            }
            return null;
        }
    }

    /** Provider id whose list holds {@code key}, or -1. */
    public static int providerOfKey(String key) {
        if (TextUtils.isEmpty(key)) return -1;
        synchronized (sync) {
            ensureLoaded();
            for (int p = 0; p < providers.length; p++) {
                if (indexOfKey(providers[p], key) >= 0) return p;
            }
            return -1;
        }
    }

    /**
     * Keys in the order to try them: the starting key ({@code startId}, else the active one)
     * first, then the rest in list order. Rate limited keys hand over to the next one.
     */
    public static List<String> getRotation(int provider, String startId) {
        synchronized (sync) {
            return rotationLocked(provider, startId);
        }
    }

    /** Same order as {@link #getRotation}, as entries (with their labels). */
    public static List<Entry> getRotationEntries(int provider, String startId) {
        synchronized (sync) {
            ArrayList<Entry> out = new ArrayList<>();
            for (Entry e : rotationEntriesLocked(provider, startId)) out.add(e.copy());
            return out;
        }
    }

    private static List<String> rotationLocked(int provider, String startId) {
        ArrayList<String> out = new ArrayList<>();
        for (Entry e : rotationEntriesLocked(provider, startId)) out.add(e.key);
        return out;
    }

    private static List<Entry> rotationEntriesLocked(int provider, String startId) {
        ProviderKeys pk = get(provider);
        ArrayList<Entry> out = new ArrayList<>();
        if (pk.keys.isEmpty()) return out;
        int start = indexOfId(pk, startId != null ? startId : pk.activeId);
        if (start < 0) start = 0;
        out.add(pk.keys.get(start));
        for (int i = 0; i < pk.keys.size(); i++) {
            if (i != start) out.add(pk.keys.get(i));
        }
        return out;
    }

    // --- changes ---

    public static Entry add(int provider, String label, String key) {
        Entry added;
        synchronized (sync) {
            ProviderKeys pk = get(provider);
            String k = key == null ? "" : key.trim();
            if (k.isEmpty()) return null;
            int existing = indexOfKey(pk, k);
            if (existing >= 0) return pk.keys.get(existing).copy();
            String l = label == null || label.trim().isEmpty() ? defaultLabel(provider, pk.keys.size() + 1) : label.trim();
            added = new Entry(UUID.randomUUID().toString(), l, k);
            pk.keys.add(added);
            if (pk.activeId == null || indexOfId(pk, pk.activeId) < 0) pk.activeId = added.id;
            save();
        }
        notifyChanged();
        return added.copy();
    }

    public static void update(int provider, String id, String label, String key) {
        synchronized (sync) {
            ProviderKeys pk = get(provider);
            int idx = indexOfId(pk, id);
            if (idx < 0) return;
            Entry e = pk.keys.get(idx);
            if (label != null && !label.trim().isEmpty()) e.label = label.trim();
            if (key != null && !key.trim().isEmpty()) e.key = key.trim();
            save();
        }
        notifyChanged();
    }

    public static void remove(int provider, String id) {
        synchronized (sync) {
            ProviderKeys pk = get(provider);
            int idx = indexOfId(pk, id);
            if (idx < 0) return;
            pk.keys.remove(idx);
            if (id.equals(pk.activeId)) {
                pk.activeId = pk.keys.isEmpty() ? null : pk.keys.get(Math.min(idx, pk.keys.size() - 1)).id;
            }
            save();
        }
        notifyChanged();
    }

    /** Applies a new order given as entry ids; unknown ids are ignored, missing ones keep their place at the end. */
    public static void reorder(int provider, List<String> orderedIds) {
        synchronized (sync) {
            ProviderKeys pk = get(provider);
            ArrayList<Entry> sorted = new ArrayList<>();
            for (String id : orderedIds) {
                int idx = indexOfId(pk, id);
                if (idx >= 0 && !sorted.contains(pk.keys.get(idx))) sorted.add(pk.keys.get(idx));
            }
            for (Entry e : pk.keys) {
                if (!sorted.contains(e)) sorted.add(e);
            }
            pk.keys.clear();
            pk.keys.addAll(sorted);
            save();
        }
        notifyChanged();
    }

    public static void setActive(int provider, String id) {
        synchronized (sync) {
            ProviderKeys pk = get(provider);
            if (indexOfId(pk, id) < 0 || id.equals(pk.activeId)) return;
            pk.activeId = id;
            save();
        }
        notifyChanged();
    }

    /** Call when the translator's provider changes so the legacy mirror follows it. */
    public static void onProviderChanged() {
        synchronized (sync) {
            ensureLoaded();
            mirrorLegacyField();
        }
        notifyChanged();
    }

    // --- naming ---

    public static String defaultLabel(int provider, int number) {
        return LlmProviders.getEnglishName(provider) + " " + number;
    }

    /** Next free "<Provider> N" label. */
    public static String nextLabel(int provider) {
        List<Entry> keys = getKeys(provider);
        int n = keys.size() + 1;
        while (true) {
            String candidate = defaultLabel(provider, n);
            boolean used = false;
            for (Entry e : keys) {
                if (candidate.equalsIgnoreCase(e.label)) {
                    used = true;
                    break;
                }
            }
            if (!used) return candidate;
            n++;
        }
    }

    public static String getProviderName(int provider) {
        switch (provider) {
            case LlmProviders.OPENAI: return LocaleController.getString(R.string.LLMProviderOpenAI);
            case LlmProviders.GEMINI: return LocaleController.getString(R.string.LLMProviderGemini);
            case LlmProviders.GROQ: return LocaleController.getString(R.string.LLMProviderGroq);
            case LlmProviders.DEEPSEEK: return LocaleController.getString(R.string.LLMProviderDeepSeek);
            case LlmProviders.XAI: return LocaleController.getString(R.string.LLMProviderXAI);
            case LlmProviders.ZHIPUAI: return LocaleController.getString(R.string.LLMProviderZhipuAI);
            case LlmProviders.MISTRAL: return LocaleController.getString(R.string.LLMProviderMistral);
            case LlmProviders.OPENROUTER: return LocaleController.getString(R.string.LLMProviderOpenRouter);
            case LlmProviders.QWEN: return LocaleController.getString(R.string.LLMProviderQwen);
            case LlmProviders.MOONSHOT: return LocaleController.getString(R.string.LLMProviderMoonshot);
            case LlmProviders.SILICONFLOW: return LocaleController.getString(R.string.LLMProviderSiliconFlow);
            case LlmProviders.CUSTOM: return LocaleController.getString(R.string.LLMProviderCustom);
            default: return LlmProviders.getEnglishName(provider);
        }
    }

    /** "gsk_KfRA…1uyx": enough to tell keys apart, never the whole secret. */
    public static String mask(String key) {
        if (key == null) return "";
        String k = key.trim();
        if (k.length() <= 10) return k.length() <= 4 ? "••••" : k.substring(0, 2) + "…" + k.substring(k.length() - 2);
        return k.substring(0, 6) + "…" + k.substring(k.length() - 4);
    }

    /** Stable short id of a key for caches (never the key itself). */
    public static String hash(String key) {
        if (key == null) return "none";
        byte[] digest = Utilities.computeSHA256(key.trim().getBytes(StandardCharsets.UTF_8));
        String hex = Utilities.bytesToHex(digest);
        return hex.length() > 16 ? hex.substring(0, 16) : hex;
    }
}

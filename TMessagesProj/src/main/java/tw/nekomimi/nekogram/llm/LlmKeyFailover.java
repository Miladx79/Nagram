package tw.nekomimi.nekogram.llm;

import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.Components.BulletinFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

import okhttp3.Call;
import tw.nekomimi.nekogram.llm.net.OpenAICompatClient;
import xyz.nextalone.nagram.NaConfig;

/**
 * The keys one request may use, in order: the key it starts with, then the provider's other keys
 * in the user's list order. When a key runs out of quota (429, RESOURCE_EXHAUSTED, a quota 403)
 * the same request is sent again with the next key, and a short bulletin says which key took
 * over. Never changes the provider or the model; governed by "Switch key when quota runs out"
 * ({@code NaConfig.llmKeyFailover}). Used by the translator, AI Chat and Gemini transcription.
 */
public final class LlmKeyFailover {

    private static final long NOTICE_THROTTLE_MS = 30_000;
    private static final HashMap<String, Long> lastNotice = new HashMap<>();

    private final ArrayList<String> keys = new ArrayList<>();
    private final ArrayList<String> labels = new ArrayList<>();
    private int index;

    private LlmKeyFailover() {
    }

    public static boolean isEnabled() {
        return NaConfig.INSTANCE.getLlmKeyFailover().Bool();
    }

    /** Only {@code key}: nothing to switch to. */
    public static LlmKeyFailover single(String key) {
        LlmKeyFailover f = new LlmKeyFailover();
        f.add(key, null);
        return f;
    }

    /**
     * Starts with {@code startKey} (which may be a key outside the list, e.g. a dedicated
     * transcription key), then the other keys of {@code provider} in rotation order (active key
     * first, then list order). With the setting off only the first key is used.
     */
    public static LlmKeyFailover forProvider(int provider, String startKey) {
        LlmKeyFailover f = new LlmKeyFailover();
        List<LlmKeyStore.Entry> entries;
        String startId = null;
        if (!TextUtils.isEmpty(startKey)) {
            LlmKeyStore.Entry start = LlmKeyStore.findByKey(startKey);
            if (start != null && LlmKeyStore.providerOfKey(startKey) == provider) startId = start.id;
            f.add(startKey, start != null ? start.label : null);
        }
        entries = LlmKeyStore.getRotationEntries(provider, startId);
        if (f.keys.isEmpty() || isEnabled()) {
            for (LlmKeyStore.Entry e : entries) {
                f.add(e.key, e.label);
                if (!isEnabled()) break;
            }
        }
        return f;
    }

    private void add(String key, String label) {
        if (TextUtils.isEmpty(key)) return;
        String k = key.trim();
        if (k.isEmpty() || keys.contains(k)) return;
        keys.add(k);
        labels.add(TextUtils.isEmpty(label) ? LlmKeyStore.mask(k) : label);
    }

    public boolean isEmpty() {
        return keys.isEmpty();
    }

    public int size() {
        return keys.size();
    }

    public String currentKey() {
        return keys.isEmpty() ? null : keys.get(index);
    }

    public boolean hasNext() {
        return index + 1 < keys.size();
    }

    /** Back to the first key (the translator's single wait-and-retry after every key was limited). */
    public void restart() {
        index = 0;
    }

    /**
     * Moves on to the next key, shows "Key X quota exhausted, switched to Y" and returns the new
     * key, or null when there is none left.
     */
    public String switchToNext() {
        if (!hasNext()) return null;
        String from = labels.get(index);
        index++;
        String to = labels.get(index);
        FileLog.d("LlmKeyFailover: " + from + " -> " + to);
        notifySwitched(from, to);
        return keys.get(index);
    }

    /** Moves on to the next key without the quota notice (a key the provider refused); null when none is left. */
    public String skipToNext() {
        if (!hasNext()) return null;
        index++;
        return keys.get(index);
    }

    /** {@link #switchToNext()} when ({@code code}, {@code body}) says the quota ran out, else null. */
    public String switchOnQuota(int code, String body) {
        if (!isQuotaExhausted(code, body)) return null;
        return switchToNext();
    }

    /**
     * True for an answer meaning "this key has no quota left right now": HTTP 429, a
     * RESOURCE_EXHAUSTED status, or a 403 that talks about quota / billing. A region block (403
     * from OpenAI) or a network / region block (Cloudflare page) is not a quota error: the next
     * key would be refused the same way.
     */
    public static boolean isQuotaExhausted(int code, String body) {
        if (code == 429) return true;
        if (code <= 0) return false;
        String s = body == null ? "" : body.toLowerCase(Locale.ROOT);
        int kind = LlmErrorClassifier.classify(code, body);
        if (kind == LlmErrorClassifier.KIND_REGION || kind == LlmErrorClassifier.KIND_NETWORK_BLOCKED) return false;
        if (s.contains("resource_exhausted") || s.contains("insufficient_quota")) return true;
        return code == 403 && (s.contains("quota") || s.contains("rate limit") || s.contains("rate_limit")
                || s.contains("exceeded") || s.contains("billing") || s.contains("credit"));
    }

    private static void notifySwitched(String from, String to) {
        String pair = from + "\u0000" + to;
        long now = System.currentTimeMillis();
        synchronized (lastNotice) {
            Long last = lastNotice.get(pair);
            if (last != null && now - last < NOTICE_THROTTLE_MS) return;
            lastNotice.put(pair, now);
        }
        AndroidUtilities.runOnUIThread(() -> {
            try {
                BulletinFactory.global().createSimpleBulletin(R.raw.info,
                        LocaleController.formatString(R.string.LLMKeySwitched, from, to)).show();
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
    }

    // --- streamed requests ---

    /** Builds the call of one attempt with {@code apiKey}; null when the request cannot be made. */
    public interface CallFactory {
        Call create(String apiKey);
    }

    /** Starts streaming {@code call} into {@code callback} (OpenAI-compatible or native). */
    public interface Streamer {
        void stream(Call call, OpenAICompatClient.StreamCallback callback);
    }

    /**
     * Streams the request with the current key; when it fails with a quota error before any text
     * reached the callback, the same request is streamed again with the next key.
     * {@code register} records the live call (so Stop can cancel it) and returns false when the
     * request was already stopped.
     */
    public void stream(CallFactory factory, Predicate<Call> register, Streamer streamer,
                       OpenAICompatClient.StreamCallback callback) {
        Call call = factory.create(currentKey());
        if (call == null) {
            callback.onError(0, "Failed to create request");
            return;
        }
        if (!register.test(call)) {
            call.cancel();
            return;
        }
        final boolean[] streamed = {false};
        streamer.stream(call, new OpenAICompatClient.StreamCallback() {
            @Override
            public void onChunk(String accumulatedContent) {
                streamed[0] = true;
                callback.onChunk(accumulatedContent);
            }

            @Override
            public void onThinking() {
                callback.onThinking();
            }

            @Override
            public void onComplete(String fullContent) {
                callback.onComplete(fullContent);
            }

            @Override
            public void onError(int httpCode, String error) {
                if (!streamed[0] && !call.isCanceled() && switchOnQuota(httpCode, error) != null) {
                    stream(factory, register, streamer, callback);
                    return;
                }
                callback.onError(httpCode, error);
            }
        });
    }
}

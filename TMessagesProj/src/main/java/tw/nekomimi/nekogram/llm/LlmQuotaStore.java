package tw.nekomimi.nekogram.llm;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.function.Function;

/**
 * Last known quota per API key (see {@link LlmQuota}), kept by key hash in its own preferences
 * file, plus the short texts the key list and Test Connection show.
 */
public final class LlmQuotaStore {

    private static final String PREFS = "llm_quota";
    private static final HashMap<String, LlmQuota> cache = new HashMap<>();
    private static final ArrayList<Runnable> listeners = new ArrayList<>();

    private LlmQuotaStore() {
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static synchronized LlmQuota get(String apiKey) {
        if (TextUtils.isEmpty(apiKey)) return null;
        String id = LlmKeyStore.hash(apiKey);
        LlmQuota q = cache.get(id);
        if (q != null) return q;
        String json = prefs().getString(id, null);
        if (json == null) return null;
        try {
            JSONObject o = new JSONObject(json);
            q = new LlmQuota();
            q.limitRequests = o.optLong("lr", -1);
            q.remainingRequests = o.optLong("rr", -1);
            q.limitTokens = o.optLong("lt", -1);
            q.remainingTokens = o.optLong("rt", -1);
            q.resetRequestsAt = o.optLong("xr", 0);
            q.resetTokensAt = o.optLong("xt", 0);
            q.capturedAt = o.optLong("at", 0);
            q.creditsKnown = o.optBoolean("ck", false);
            q.creditsRemaining = o.has("cr") ? o.optDouble("cr", Double.NaN) : Double.NaN;
            q.creditsUsage = o.has("cu") ? o.optDouble("cu", Double.NaN) : Double.NaN;
            q.creditsAt = o.optLong("ca", 0);
            q.last429At = o.optLong("l429", 0);
            q.last429RetryMs = o.optLong("l429r", 0);
            cache.put(id, q);
            return q;
        } catch (Exception e) {
            return null;
        }
    }

    private static synchronized void put(String apiKey, LlmQuota q) {
        String id = LlmKeyStore.hash(apiKey);
        cache.put(id, q);
        try {
            JSONObject o = new JSONObject()
                    .put("lr", q.limitRequests).put("rr", q.remainingRequests)
                    .put("lt", q.limitTokens).put("rt", q.remainingTokens)
                    .put("xr", q.resetRequestsAt).put("xt", q.resetTokensAt)
                    .put("at", q.capturedAt)
                    .put("ck", q.creditsKnown).put("ca", q.creditsAt)
                    .put("l429", q.last429At).put("l429r", q.last429RetryMs);
            if (!Double.isNaN(q.creditsRemaining)) o.put("cr", q.creditsRemaining);
            if (!Double.isNaN(q.creditsUsage)) o.put("cu", q.creditsUsage);
            prefs().edit().putString(id, o.toString()).apply();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static LlmQuota getOrCreate(String apiKey) {
        LlmQuota q = get(apiKey);
        return q != null ? q : new LlmQuota();
    }

    /**
     * Records the rate limit headers (and a 429) of one response made with {@code apiKey}. Only
     * keys saved in the key list are tracked, so web search providers sharing the HTTP client are
     * left alone.
     */
    public static void capture(String apiKey, int httpCode, Function<String, String> header) {
        if (TextUtils.isEmpty(apiKey) || header == null) return;
        if (LlmKeyStore.providerOfKey(apiKey) < 0) return;
        long now = System.currentTimeMillis();
        LlmQuota fresh = LlmQuota.fromHeaders(header, now);
        if (fresh == null && httpCode != 429) return;
        synchronized (LlmQuotaStore.class) {
            LlmQuota q = getOrCreate(apiKey);
            if (fresh != null) q.mergeHeaders(fresh);
            if (httpCode == 429) {
                q.last429At = now;
                q.last429RetryMs = LlmQuota.retryAfterMs(header);
            }
            put(apiKey, q);
        }
        notifyChanged();
    }

    /** Header lookup over a "Name: value" per line block (NetworkResponse.headers). */
    public static Function<String, String> headerLookup(String headerBlock) {
        HashMap<String, String> map = new HashMap<>();
        if (headerBlock != null) {
            for (String line : headerBlock.split("\n")) {
                int idx = line.indexOf(':');
                if (idx <= 0) continue;
                map.put(line.substring(0, idx).trim().toLowerCase(Locale.ROOT), line.substring(idx + 1).trim());
            }
        }
        return name -> map.get(name.toLowerCase(Locale.ROOT));
    }

    public static void setCredits(String apiKey, double remaining, double usage) {
        if (TextUtils.isEmpty(apiKey)) return;
        synchronized (LlmQuotaStore.class) {
            LlmQuota q = getOrCreate(apiKey);
            q.creditsKnown = true;
            q.creditsRemaining = remaining;
            q.creditsUsage = usage;
            q.creditsAt = System.currentTimeMillis();
            put(apiKey, q);
        }
        notifyChanged();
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

    private static void notifyChanged() {
        ArrayList<Runnable> copy;
        synchronized (listeners) {
            copy = new ArrayList<>(listeners);
        }
        for (Runnable r : copy) {
            org.telegram.messenger.AndroidUtilities.runOnUIThread(r);
        }
    }

    // --- formatting ---

    /** "14m 24s", "2s", "1h 5m": the two largest units. */
    public static String formatDuration(long ms) {
        long s = Math.max(0, Math.round(ms / 1000d));
        long h = s / 3600;
        long m = (s % 3600) / 60;
        long sec = s % 60;
        if (h > 0) {
            return m > 0
                    ? LocaleController.formatString(R.string.LlmDurHM, h, m)
                    : LocaleController.formatString(R.string.LlmDurH, h);
        }
        if (m > 0) {
            return sec > 0
                    ? LocaleController.formatString(R.string.LlmDurMS, m, sec)
                    : LocaleController.formatString(R.string.LlmDurM, m);
        }
        return LocaleController.formatString(R.string.LlmDurS, sec);
    }

    private static String num(long n) {
        return String.format(Locale.US, "%,d", n);
    }

    private static String money(double v) {
        return String.format(Locale.US, "$%.2f", v);
    }

    private static long nextReset(LlmQuota q, long now) {
        long best = 0;
        for (long t : new long[]{q.resetRequestsAt, q.resetTokensAt}) {
            if (t > now && (best == 0 || t < best)) best = t;
        }
        return best;
    }

    /**
     * One line for the key list: remaining tokens / requests and the next reset, or the
     * OpenRouter credits, or (Gemini and others without headers) when the key last hit a limit.
     * Null when nothing is known yet.
     */
    public static String formatLine(int provider, String apiKey) {
        LlmQuota q = get(apiKey);
        long now = System.currentTimeMillis();
        if (q != null && q.creditsKnown) {
            String used = Double.isNaN(q.creditsUsage) ? "" : money(q.creditsUsage);
            return Double.isNaN(q.creditsRemaining)
                    ? LocaleController.formatString(R.string.LlmQuotaCreditsUnlimited, used)
                    : LocaleController.formatString(R.string.LlmQuotaCredits, money(q.creditsRemaining), used);
        }
        if (q != null && q.hasHeaderInfo()) {
            ArrayList<String> parts = new ArrayList<>();
            boolean stale = nextReset(q, now) == 0 && Math.max(q.resetRequestsAt, q.resetTokensAt) > 0 && q.resetRequestsAt < now && q.resetTokensAt < now;
            if (q.remainingTokens >= 0) parts.add(LocaleController.formatString(R.string.LlmQuotaTokens, num(q.remainingTokens)));
            if (q.remainingRequests >= 0) parts.add(LocaleController.formatString(R.string.LlmQuotaRequests, num(q.remainingRequests)));
            String line = LocaleController.formatString(R.string.LlmQuotaRemaining, TextUtils.join(" · ", parts));
            long reset = nextReset(q, now);
            if (reset > 0) {
                line += " · " + LocaleController.formatString(R.string.LlmQuotaResetsIn, formatDuration(reset - now));
            } else if (stale) {
                line += " · " + LocaleController.formatString(R.string.LlmQuotaUpdatedAgo, formatDuration(now - q.capturedAt));
            }
            return line;
        }
        String last429 = formatLast429(q, now);
        if (provider == LlmProviders.GEMINI) {
            String na = LocaleController.getString(R.string.LlmQuotaNotAvailable);
            return last429 != null ? na + " · " + last429 : na;
        }
        return last429;
    }

    private static String formatLast429(LlmQuota q, long now) {
        if (q == null || q.last429At <= 0) return null;
        String ago = LocaleController.formatString(R.string.LlmQuotaLimitHitAgo, formatDuration(now - q.last429At));
        long retryAt = q.last429At + q.last429RetryMs;
        if (q.last429RetryMs > 0 && retryAt > now) {
            ago += " · " + LocaleController.formatString(R.string.LlmQuotaRetryIn, formatDuration(retryAt - now));
        }
        return ago;
    }

    /** Several lines with limits for the Test Connection result; empty when nothing is known. */
    public static String formatDetails(int provider, String apiKey) {
        LlmQuota q = get(apiKey);
        long now = System.currentTimeMillis();
        StringBuilder sb = new StringBuilder();
        if (q != null && q.hasHeaderInfo()) {
            if (q.remainingRequests >= 0) {
                sb.append(LocaleController.formatString(R.string.LlmQuotaDetailRequests,
                        num(q.remainingRequests), q.limitRequests >= 0 ? num(q.limitRequests) : "?"));
                if (q.resetRequestsAt > now) {
                    sb.append(" · ").append(LocaleController.formatString(R.string.LlmQuotaResetsIn, formatDuration(q.resetRequestsAt - now)));
                }
                sb.append('\n');
            }
            if (q.remainingTokens >= 0) {
                sb.append(LocaleController.formatString(R.string.LlmQuotaDetailTokens,
                        num(q.remainingTokens), q.limitTokens >= 0 ? num(q.limitTokens) : "?"));
                if (q.resetTokensAt > now) {
                    sb.append(" · ").append(LocaleController.formatString(R.string.LlmQuotaResetsIn, formatDuration(q.resetTokensAt - now)));
                }
                sb.append('\n');
            }
        }
        if (q != null && q.creditsKnown) {
            sb.append(formatLine(provider, apiKey)).append('\n');
        }
        if (sb.length() == 0) {
            String line = formatLine(provider, apiKey);
            if (line == null && provider != LlmProviders.OPENROUTER) {
                line = LocaleController.getString(R.string.LlmQuotaNotReported);
            }
            if (line != null) sb.append(line).append('\n');
        }
        return sb.toString().trim();
    }
}

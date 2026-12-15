package tw.nekomimi.nekogram.llm;

import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Remaining quota of one API key, as the provider reported it on its last response.
 * Groq and OpenAI send {@code x-ratelimit-*} headers on every answer (reset values are Go
 * durations such as {@code 14m24s} or {@code 2.797s}); OpenRouter reports credits on
 * {@code GET /api/v1/key}. Gemini exposes nothing for an API key, so only the last 429 is kept.
 * Pure Java: the Android store and formatting live in {@link LlmQuotaStore}.
 */
public final class LlmQuota {

    public long limitRequests = -1;
    public long remainingRequests = -1;
    public long limitTokens = -1;
    public long remainingTokens = -1;
    /** Epoch millis when the request / token windows reset, 0 when unknown. */
    public long resetRequestsAt;
    public long resetTokensAt;
    /** When the header values above were captured, 0 when never. */
    public long capturedAt;

    /** OpenRouter credits: remaining (NaN when the key has no limit) and used so far. */
    public double creditsRemaining = Double.NaN;
    public double creditsUsage = Double.NaN;
    public boolean creditsKnown;
    public long creditsAt;

    /** Last HTTP 429 of this key and the wait the provider asked for (millis, 0 unknown). */
    public long last429At;
    public long last429RetryMs;

    public boolean hasHeaderInfo() {
        return capturedAt > 0 && (remainingRequests >= 0 || remainingTokens >= 0);
    }

    private static final Pattern GO_PART = Pattern.compile("(\\d+(?:\\.\\d+)?)(ns|us|µs|ms|h|m|s)");

    /**
     * Parses a Go duration ("1h2m3.5s", "14m24s", "2.797s", "120ms") or a bare number of
     * seconds. Returns -1 when the value cannot be read.
     */
    public static long parseDurationMs(String value) {
        if (value == null) return -1;
        String v = value.trim().toLowerCase(Locale.ROOT);
        if (v.isEmpty()) return -1;
        try {
            if (v.matches("\\d+(?:\\.\\d+)?")) {
                return Math.round(Double.parseDouble(v) * 1000d);
            }
        } catch (NumberFormatException e) {
            return -1;
        }
        Matcher m = GO_PART.matcher(v);
        double total = 0;
        int end = 0;
        boolean any = false;
        while (m.find()) {
            if (m.start() != end) return -1;
            end = m.end();
            any = true;
            double n = Double.parseDouble(m.group(1));
            switch (m.group(2)) {
                case "h": total += n * 3_600_000d; break;
                case "m": total += n * 60_000d; break;
                case "s": total += n * 1000d; break;
                case "ms": total += n; break;
                case "us":
                case "µs": total += n / 1000d; break;
                case "ns": total += n / 1_000_000d; break;
                default: return -1;
            }
        }
        if (!any || end != v.length()) return -1;
        return Math.round(total);
    }

    private static long parseLong(String value) {
        if (value == null) return -1;
        try {
            String v = value.trim();
            if (v.isEmpty()) return -1;
            return Math.round(Double.parseDouble(v));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /**
     * Reads the rate limit headers of a response. {@code header} looks a header up by name
     * (case insensitive, null when absent). Returns null when the response carries none.
     */
    public static LlmQuota fromHeaders(Function<String, String> header, long now) {
        long limitReq = parseLong(header.apply("x-ratelimit-limit-requests"));
        long remainingReq = parseLong(header.apply("x-ratelimit-remaining-requests"));
        long limitTok = parseLong(header.apply("x-ratelimit-limit-tokens"));
        long remainingTok = parseLong(header.apply("x-ratelimit-remaining-tokens"));
        if (remainingReq < 0 && remainingTok < 0) {
            return null;
        }
        LlmQuota q = new LlmQuota();
        q.limitRequests = limitReq;
        q.remainingRequests = remainingReq;
        q.limitTokens = limitTok;
        q.remainingTokens = remainingTok;
        long resetReq = parseDurationMs(header.apply("x-ratelimit-reset-requests"));
        long resetTok = parseDurationMs(header.apply("x-ratelimit-reset-tokens"));
        q.resetRequestsAt = resetReq >= 0 ? now + resetReq : 0;
        q.resetTokensAt = resetTok >= 0 ? now + resetTok : 0;
        q.capturedAt = now;
        return q;
    }

    /** The wait a 429 asked for: retry-after (seconds or Go duration), else the next reset. */
    public static long retryAfterMs(Function<String, String> header) {
        long retry = parseDurationMs(header.apply("retry-after"));
        if (retry >= 0) return retry;
        long req = parseDurationMs(header.apply("x-ratelimit-reset-requests"));
        long tok = parseDurationMs(header.apply("x-ratelimit-reset-tokens"));
        long best = -1;
        if (req >= 0) best = req;
        if (tok >= 0 && (best < 0 || tok < best)) best = tok;
        return Math.max(best, 0);
    }

    /** Copies the header part of {@code other} into this record (credits and 429 stay). */
    public void mergeHeaders(LlmQuota other) {
        if (other == null) return;
        limitRequests = other.limitRequests;
        remainingRequests = other.remainingRequests;
        limitTokens = other.limitTokens;
        remainingTokens = other.remainingTokens;
        resetRequestsAt = other.resetRequestsAt;
        resetTokensAt = other.resetTokensAt;
        capturedAt = other.capturedAt;
    }
}

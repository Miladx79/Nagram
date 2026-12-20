package tw.nekomimi.nekogram.helpers;

import android.app.Activity;
import android.text.Spanned;
import android.text.style.CharacterStyle;
import android.text.style.URLSpan;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ChatActivity;

import java.net.IDN;
import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

import xyz.nextalone.nagram.NaConfig;

/**
 * Warn before opening a link whose visible text names a different place than the real target
 * (entinyGram LinkMismatch.kt / LinkWarning.kt, #213 7bec0add).
 * Setting: Chat > Confirm settings > "Warn about misleading links" (NaConfig.warnLinkMismatch, default off).
 */
public final class LinkMismatchHelper {

    private static final Pattern CONTROLS = Pattern.compile("[\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF]");
    private static final Pattern UNSAFE = Pattern.compile("[\\p{Cc}\\p{Cf}]");

    private LinkMismatchHelper() {
    }

    private static boolean hasControls(String s) {
        return s != null && CONTROLS.matcher(s).find();
    }

    // Kotlin-like substringAfter / substringBefore: keep the whole string when the delimiter is missing
    private static String after(String s, String delim) {
        int i = s.indexOf(delim);
        return i < 0 ? s : s.substring(i + delim.length());
    }

    private static String before(String s, String delim) {
        int i = s.indexOf(delim);
        return i < 0 ? s : s.substring(0, i);
    }

    public static String host(String raw) {
        if (raw == null) return null;
        String value = CONTROLS.matcher(raw.trim()).replaceAll("");
        String spec;
        if (value.startsWith("//")) {
            spec = "https:" + value;
        } else if (value.contains("://")) {
            spec = value;
        } else {
            spec = "https://" + value;
        }
        URI uri;
        try {
            uri = new URI(spec);
        } catch (Exception e) {
            return null;
        }
        String scheme = uri.getScheme() == null ? null : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) return null;
        String authority = uri.getRawAuthority();
        if (authority == null) return null;
        int at = authority.lastIndexOf('@');
        if (at >= 0) authority = authority.substring(at + 1);
        if (authority.startsWith("[")) {
            return uri.getHost() == null ? null : uri.getHost().toLowerCase(Locale.ROOT);
        }
        String name = before(authority, ":");
        while (name.endsWith(".")) name = name.substring(0, name.length() - 1);
        try {
            String ascii = IDN.toASCII(name, IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
            return ascii.trim().isEmpty() ? null : ascii;
        } catch (Exception e) {
            return null;
        }
    }

    private static String noWww(String h) {
        return h.startsWith("www.") ? h.substring(4) : h;
    }

    private static String tmePath(String s) {
        String p = after(s, "://");
        while (p.startsWith("/")) p = p.substring(1);
        int slash = p.indexOf('/');
        p = slash < 0 ? "" : p.substring(slash + 1);
        p = before(before(p, "?"), "#");
        while (p.endsWith("/")) p = p.substring(0, p.length() - 1);
        return p;
    }

    public static boolean suspicious(String label, String target) {
        String shown = label.trim();
        if (shown.equals(target) && !hasControls(target) && !target.contains("@")) return false;
        String actual = host(target);
        if (hasControls(target)) return true;
        String targetAuthority = before(before(before(after(target, "://"), "/"), "?"), "#");
        if (targetAuthority.contains("@") && target.regionMatches(true, 0, "http", 0, 4)) return true;
        if (shown.startsWith("@") || shown.startsWith("#")) return false;
        String expected = host(shown);
        if (expected == null) return false;
        if (expected.indexOf('.') < 0 && !shown.contains("://")) return false;
        if (hasControls(shown) || actual == null) return true;
        if (!noWww(expected).equals(noWww(actual))) return true;
        if (shown.regionMatches(true, 0, "https://", 0, 8) && target.regionMatches(true, 0, "http://", 0, 7)) return true;
        String a = noWww(actual);
        if (a.equals("t.me") || a.equals("telegram.me")) {
            return !tmePath(shown).equals(tmePath(target));
        }
        return false;
    }

    private static String label(CharSequence text, CharacterStyle span) {
        if (!(text instanceof Spanned)) return null;
        Spanned source = (Spanned) text;
        int start = source.getSpanStart(span);
        int end = source.getSpanEnd(span);
        if (start < 0 || end <= start || end > source.length()) return null;
        return source.subSequence(start, end).toString();
    }

    /**
     * @return true when a warning dialog was shown; the link then opens only through {@code proceed}.
     */
    public static boolean show(ChatActivity page, CharacterStyle span, MessageObject message, Runnable proceed) {
        if (!NaConfig.INSTANCE.getWarnLinkMismatch().Bool() || !(span instanceof URLSpan) || message == null || page == null) {
            return false;
        }
        Activity context = page.getParentActivity();
        if (context == null) return false;
        final URLSpan urlSpan = (URLSpan) span;
        final String target = urlSpan.getURL();
        if (target == null) return false;
        String shown = label(message.messageText, span);
        if (shown == null) shown = label(message.caption, span);
        if (shown == null) return false;
        boolean bad;
        try {
            bad = suspicious(shown, target);
        } catch (Throwable t) {
            return false;
        }
        if (!bad) return false;
        String destination = host(target);
        if (destination == null) destination = "";
        String safe = UNSAFE.matcher(target).replaceAll("\uFFFD");
        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setTitle(LocaleController.getString(R.string.LinkMismatchTitle));
        builder.setMessage(LocaleController.formatString(R.string.LinkMismatchMessage,
                "\u2066" + shown.replaceAll("[\\p{Cc}\\p{Cf}]", "\uFFFD") + "\u2069",
                "\u2066" + destination + "\u2069",
                "\u2066" + safe + "\u2069"));
        builder.setPositiveButton(LocaleController.getString(R.string.Open), (d, w) -> {
            if (!page.isFinished && page.getParentActivity() != null && target.equals(urlSpan.getURL())) {
                proceed.run();
            }
        });
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        page.showDialog(builder.create());
        return true;
    }
}

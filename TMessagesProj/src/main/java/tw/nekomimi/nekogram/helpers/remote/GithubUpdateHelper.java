package tw.nekomimi.nekogram.helpers.remote;

import android.app.Activity;
import android.os.Build;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.style.URLSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tw.nekomimi.nekogram.NekoXConfig;
import tw.nekomimi.nekogram.helpers.ApkInstaller;

/**
 * Update check against the GitHub releases of the fork (Miladx79/Nagram).
 * Release tags: v{VERSION_NAME}-{VERSION_CODE}[.{patch}], e.g. v13.4.3-1266 (patch 1) and v13.4.3-1266.2.
 * The build knows its own patch from BuildConfig.RELEASE_PATCH (gradle property APP_RELEASE_PATCH).
 */
public final class GithubUpdateHelper {
    public static final String REPO = "Miladx79/Nagram";
    public static final String REPO_URL = "https://github.com/" + REPO;
    public static final String RELEASES_URL = REPO_URL + "/releases";
    private static final String API_LATEST = "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final String API_LIST = "https://api.github.com/repos/" + REPO + "/releases?per_page=20";
    private static final Pattern TAG = Pattern.compile("^v?(\\d+)\\.(\\d+)\\.(\\d+)-(\\d+)(?:\\.(\\d+))?$");
    private static final long PLACEHOLDER_TIMESTAMP = 2000000000000L;

    private static volatile boolean downloading;

    public interface Callback {
        // release == null && error == null: no newer release
        void onResult(Release release, String error);
    }

    public static class Release {
        public String tag;
        public String name;
        public String body;
        public String htmlUrl;
        public String apkUrl;
        public String apkName;
        public long apkSize;
        public long publishedAt;
        public int[] version;
    }

    private GithubUpdateHelper() {
    }

    /** [major, minor, patch, versionCode, releasePatch] or null when the tag is not a release tag. */
    public static int[] parseTag(String tag) {
        if (tag == null) return null;
        Matcher m = TAG.matcher(tag.trim());
        if (!m.matches()) return null;
        try {
            return new int[]{
                    Integer.parseInt(m.group(1)),
                    Integer.parseInt(m.group(2)),
                    Integer.parseInt(m.group(3)),
                    Integer.parseInt(m.group(4)),
                    m.group(5) != null ? Integer.parseInt(m.group(5)) : 1
            };
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static String currentTag() {
        int patch = BuildConfig.RELEASE_PATCH;
        return "v" + BuildConfig.VERSION_NAME + "-" + BuildConfig.VERSION_CODE + (patch > 1 ? "." + patch : "");
    }

    public static int[] currentVersion() {
        int[] v = parseTag(currentTag());
        if (v != null) return v;
        // VERSION_NAME with extra text (e.g. "13.4.3-preview"): take its first three numbers
        int[] out = new int[]{0, 0, 0, BuildConfig.VERSION_CODE, Math.max(1, BuildConfig.RELEASE_PATCH)};
        Matcher m = Pattern.compile("(\\d+)").matcher(BuildConfig.VERSION_NAME);
        for (int i = 0; i < 3 && m.find(); i++) {
            out[i] = Integer.parseInt(m.group(1));
        }
        return out;
    }

    public static int compare(int[] a, int[] b) {
        for (int i = 0; i < 5; i++) {
            if (a[i] != b[i]) return a[i] < b[i] ? -1 : 1;
        }
        return 0;
    }

    private static boolean hasRealBuildTimestamp() {
        long ts = BuildConfig.BUILD_TIMESTAMP;
        return ts > 0 && ts != PLACEHOLDER_TIMESTAMP && ts < System.currentTimeMillis() + 24 * 60 * 60 * 1000L;
    }

    /** Newer = higher tag than this build; a release published before this APK was built is never offered. */
    public static boolean isNewer(Release r) {
        if (r == null || r.version == null) return false;
        if (compare(r.version, currentVersion()) <= 0) return false;
        return !hasRealBuildTimestamp() || r.publishedAt <= 0 || r.publishedAt > BuildConfig.BUILD_TIMESTAMP;
    }

    public static void check(boolean force, boolean updateAlways, Callback callback) {
        if (!force && !updateAlways && NekoXConfig.autoUpdateReleaseChannel == 0) {
            AndroidUtilities.runOnUIThread(() -> callback.onResult(null, null));
            return;
        }
        Utilities.globalQueue.postRunnable(() -> {
            Release best = null;
            String error = null;
            try {
                boolean withPre = NekoXConfig.autoUpdateReleaseChannel >= 2;
                if (!withPre) {
                    best = parseRelease(new JSONObject(get(API_LATEST)));
                }
                // pre-releases wanted, or "latest" is not a vX.Y.Z-CODE[.N] tag (e.g. a build-N release): scan the list
                if (withPre || best == null) {
                    JSONArray arr = new JSONArray(get(API_LIST));
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.getJSONObject(i);
                        if (o.optBoolean("draft") || (!withPre && o.optBoolean("prerelease"))) continue;
                        Release r = parseRelease(o);
                        if (r != null && (best == null || compare(r.version, best.version) > 0)) {
                            best = r;
                        }
                    }
                }
                if (best != null && !updateAlways && !isNewer(best)) {
                    best = null;
                }
            } catch (Exception e) {
                FileLog.e(e);
                error = e.getLocalizedMessage();
                if (error == null) error = e.getClass().getSimpleName();
                best = null;
            }
            final Release result = best;
            final String err = error;
            AndroidUtilities.runOnUIThread(() -> callback.onResult(result, err));
        });
    }

    private static Release parseRelease(JSONObject o) {
        Release r = new Release();
        r.tag = o.optString("tag_name");
        r.version = parseTag(r.tag);
        if (r.version == null) return null;
        r.name = o.optString("name", r.tag);
        r.body = o.optString("body", "");
        r.htmlUrl = o.optString("html_url", RELEASES_URL);
        r.publishedAt = parseDate(o.optString("published_at"));
        JSONArray assets = o.optJSONArray("assets");
        if (assets != null) {
            for (String abi : Build.SUPPORTED_ABIS) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.optJSONObject(i);
                    if (a == null) continue;
                    String name = a.optString("name");
                    if (name.endsWith(".apk") && name.contains(abi)) {
                        r.apkName = name;
                        r.apkUrl = a.optString("browser_download_url");
                        r.apkSize = a.optLong("size");
                        return r;
                    }
                }
            }
        }
        return r;
    }

    private static long parseDate(String s) {
        if (TextUtils.isEmpty(s)) return 0;
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            return f.parse(s).getTime();
        } catch (Exception e) {
            return 0;
        }
    }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "Nagram/" + BuildConfig.VERSION_NAME);
        return c;
    }

    private static String get(String url) throws Exception {
        HttpURLConnection c = open(url);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new Exception("GitHub HTTP " + code);
            try (InputStream in = c.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                return out.toString("UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }

    public static void showUpdateDialog(Activity activity, Release r) {
        if (activity == null || r == null) return;
        try {
            BottomSheet.Builder builder = new BottomSheet.Builder(activity, false);
            builder.setApplyTopPadding(false);
            final BottomSheet[] sheet = new BottomSheet[1];

            LinearLayout layout = new LinearLayout(activity);
            layout.setOrientation(LinearLayout.VERTICAL);

            TextView title = new TextView(activity);
            title.setText(LocaleController.getString(R.string.NagramUpdateSheetTitle));
            title.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
            title.setTypeface(AndroidUtilities.bold());
            title.setGravity(Gravity.CENTER);
            layout.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 22, 24, 0));

            String version = displayVersion(r);
            TextView subtitle = new TextView(activity);
            subtitle.setText(r.apkSize > 0
                    ? LocaleController.formatString(R.string.NagramUpdateVersionLine, version, AndroidUtilities.formatFileSize(r.apkSize))
                    : LocaleController.formatString(R.string.NagramUpdateVersionOnly, version));
            subtitle.setTextColor(Theme.getColor(Theme.key_dialogTextGray3));
            subtitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            subtitle.setGravity(Gravity.CENTER);
            layout.addView(subtitle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 4, 24, 0));

            TextView installed = new TextView(activity);
            installed.setText(LocaleController.formatString(R.string.NagramUpdateInstalled, currentTag().substring(1)));
            installed.setTextColor(Theme.getColor(Theme.key_dialogTextGray3));
            installed.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            installed.setGravity(Gravity.CENTER);
            layout.addView(installed, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 2, 24, 0));

            // changelog: scrollable, at most ~45% of the screen height
            final int maxHeight = (int) (AndroidUtilities.displaySize.y * 0.45f);
            ScrollView scroll = new ScrollView(activity) {
                @Override
                protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                    super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST));
                }
            };
            scroll.setVerticalScrollBarEnabled(true);
            TextView changelog = new TextView(activity);
            changelog.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
            changelog.setLinkTextColor(Theme.getColor(Theme.key_dialogTextLink));
            changelog.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            changelog.setLineSpacing(AndroidUtilities.dp(2), 1f);
            SpannableStringBuilder body = renderMarkdown(r.body);
            if (body.length() > 0) body.append("\n\n");
            int linkStart = body.length();
            body.append(LocaleController.getString(R.string.NagramUpdateReleasePage));
            body.setSpan(new ClickableSpan() {
                @Override
                public void onClick(@NonNull View widget) {
                    Browser.openUrl(activity, r.htmlUrl);
                }
            }, linkStart, body.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            changelog.setText(body);
            changelog.setMovementMethod(LinkMovementMethod.getInstance());
            scroll.addView(changelog, new ScrollView.LayoutParams(ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
            layout.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 18, 24, 0));

            View divider = new View(activity);
            divider.setBackgroundColor(Theme.getColor(Theme.key_divider));
            layout.addView(divider, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 1, 0, 12, 0, 0));

            ButtonWithCounterView downloadButton = new ButtonWithCounterView(activity, null);
            downloadButton.setRoundRadius(24);
            downloadButton.setText(LocaleController.getString(R.string.NagramUpdateDownloadNow), false);
            downloadButton.setOnClickListener(v -> {
                if (sheet[0] != null) sheet[0].dismiss();
                if (TextUtils.isEmpty(r.apkUrl)) {
                    Browser.openUrl(activity, r.htmlUrl);
                } else {
                    download(activity, r);
                }
            });
            layout.addView(downloadButton, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 16, 14, 16, 0));

            TextView later = new TextView(activity);
            later.setText(LocaleController.getString(R.string.NagramUpdateRemindLater));
            later.setTextColor(Theme.getColor(Theme.key_featuredStickers_addButton));
            later.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            later.setGravity(Gravity.CENTER);
            later.setBackground(Theme.createRadSelectorDrawable(Theme.multAlpha(Theme.getColor(Theme.key_featuredStickers_addButton), 0.12f), 24, 24));
            later.setOnClickListener(v -> {
                if (sheet[0] != null) sheet[0].dismiss();
            });
            layout.addView(later, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 16, 6, 16, 12));

            builder.setCustomView(layout);
            sheet[0] = builder.create();
            sheet[0].show();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** v13.5.0-1286 -> "v13.5.0 (1286)", v13.4.3-1266.2 -> "v13.4.3 (1266.2)". */
    private static String displayVersion(Release r) {
        int[] v = r.version;
        if (v == null) return r.tag;
        return "v" + v[0] + "." + v[1] + "." + v[2] + " (" + v[3] + (v[4] > 1 ? "." + v[4] : "") + ")";
    }

    private static final Pattern MD_BOLD = Pattern.compile("\\*\\*(.+?)\\*\\*|__(.+?)__");
    private static final Pattern MD_CODE = Pattern.compile("`([^`]+)`");
    private static final Pattern MD_LINK = Pattern.compile("\\[([^\\]]+)]\\(([^)\\s]+)\\)");

    /** Small GitHub-markdown renderer for release notes: headings, bullets, bold, inline code, links. */
    private static SpannableStringBuilder renderMarkdown(String text) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        if (TextUtils.isEmpty(text)) return out;
        String[] lines = text.replace("\r", "").trim().split("\n");
        boolean lastBlank = false;
        for (String raw : lines) {
            String line = raw.replaceAll("\\s+$", "");
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                if (!lastBlank && out.length() > 0) out.append('\n');
                lastBlank = true;
                continue;
            }
            lastBlank = false;
            if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append('\n');
            if (trimmed.matches("^(-{3,}|\\*{3,}|_{3,})$")) continue;
            int heading = 0;
            while (heading < trimmed.length() && heading < 6 && trimmed.charAt(heading) == '#') heading++;
            if (heading > 0 && heading < trimmed.length() && trimmed.charAt(heading) == ' ') {
                int start = out.length();
                appendInline(out, trimmed.substring(heading + 1).trim());
                out.setSpan(new StyleSpan(Typeface.BOLD), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new RelativeSizeSpan(heading <= 2 ? 1.2f : heading == 3 ? 1.12f : 1.05f), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                continue;
            }
            int indent = line.length() - line.replaceAll("^\\s+", "").length();
            if (trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("+ ")) {
                int start = out.length();
                out.append("•  ");
                appendInline(out, trimmed.substring(2).trim());
                int lead = AndroidUtilities.dp(4 + Math.min(indent, 8) * 4);
                out.setSpan(new LeadingMarginSpan.Standard(lead, lead + AndroidUtilities.dp(12)), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                continue;
            }
            appendInline(out, trimmed);
        }
        return out;
    }

    private static void appendInline(SpannableStringBuilder out, String s) {
        // links -> their text, then bold and inline code
        Matcher lm = MD_LINK.matcher(s);
        SpannableStringBuilder sb = new SpannableStringBuilder();
        int pos = 0;
        while (lm.find()) {
            sb.append(s, pos, lm.start());
            int st = sb.length();
            sb.append(lm.group(1));
            sb.setSpan(new URLSpan(lm.group(2)), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            pos = lm.end();
        }
        sb.append(s, pos, s.length());
        applyPattern(sb, MD_BOLD, true);
        applyPattern(sb, MD_CODE, false);
        out.append(sb);
    }

    private static void applyPattern(SpannableStringBuilder sb, Pattern p, boolean bold) {
        Matcher m = p.matcher(sb.toString());
        int shift = 0;
        while (m.find()) {
            int group = m.group(1) != null ? 1 : 2;
            String inner = m.group(group);
            int start = m.start() - shift;
            int end = m.end() - shift;
            sb.replace(start, end, inner);
            Object span = bold ? new StyleSpan(Typeface.BOLD) : new TypefaceSpan("monospace");
            sb.setSpan(span, start, start + inner.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            shift += (end - start) - inner.length();
        }
    }

    private static void download(Activity activity, Release r) {
        if (downloading) return;
        downloading = true;
        final boolean[] cancelled = new boolean[1];
        AlertDialog progress = new AlertDialog(activity, AlertDialog.ALERT_TYPE_LOADING);
        progress.setTitle(LocaleController.getString(R.string.Downloading));
        progress.setMessage(r.apkName);
        progress.setNegativeButton(LocaleController.getString(R.string.Cancel), (d, w) -> cancelled[0] = true);
        try {
            progress.show();
        } catch (Exception e) {
            FileLog.e(e);
        }
        Utilities.globalQueue.postRunnable(() -> {
            File dir = new File(ApplicationLoader.applicationContext.getCacheDir(), "media/github_update");
            File file = new File(dir, r.apkName);
            File temp = new File(dir, r.apkName + ".part");
            String error = null;
            try {
                dir.mkdirs();
                File[] old = dir.listFiles();
                if (old != null) for (File f : old) if (!f.getName().equals(r.apkName)) f.delete();
                if (!(file.exists() && r.apkSize > 0 && file.length() == r.apkSize)) {
                    HttpURLConnection c = open(r.apkUrl);
                    try {
                        int code = c.getResponseCode();
                        if (code != 200) throw new Exception("HTTP " + code);
                        long total = c.getContentLengthLong() > 0 ? c.getContentLengthLong() : r.apkSize;
                        try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(temp)) {
                            byte[] buf = new byte[65536];
                            long done = 0;
                            int lastPercent = -1;
                            int n;
                            while ((n = in.read(buf)) > 0) {
                                if (cancelled[0]) throw new InterruptedException();
                                out.write(buf, 0, n);
                                done += n;
                                if (total > 0) {
                                    int percent = (int) (done * 100 / total);
                                    if (percent != lastPercent) {
                                        lastPercent = percent;
                                        AndroidUtilities.runOnUIThread(() -> progress.setProgress(percent));
                                    }
                                }
                            }
                        }
                    } finally {
                        c.disconnect();
                    }
                    if (r.apkSize > 0 && temp.length() != r.apkSize) throw new Exception("size mismatch");
                    file.delete();
                    if (!temp.renameTo(file)) throw new Exception("rename failed");
                }
            } catch (InterruptedException e) {
                temp.delete();
                error = "";
            } catch (Exception e) {
                FileLog.e(e);
                temp.delete();
                error = e.getLocalizedMessage() != null ? e.getLocalizedMessage() : e.getClass().getSimpleName();
            }
            final String err = error;
            AndroidUtilities.runOnUIThread(() -> {
                downloading = false;
                try {
                    progress.dismiss();
                } catch (Exception ignore) {
                }
                if (err == null) {
                    ApkInstaller.installUpdateFile(activity, file);
                } else if (!err.isEmpty()) {
                    AlertsCreator.createSimpleAlert(activity, LocaleController.getString(R.string.ErrorOccurred) + "\n" + err).show();
                }
            });
        });
    }
}

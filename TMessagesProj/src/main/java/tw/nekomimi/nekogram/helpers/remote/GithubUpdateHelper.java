package tw.nekomimi.nekogram.helpers.remote;

import android.app.Activity;
import android.os.Build;
import android.text.TextUtils;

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
import org.telegram.ui.Components.AlertsCreator;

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
        String version = r.tag.startsWith("v") ? r.tag.substring(1) : r.tag;
        StringBuilder msg = new StringBuilder();
        msg.append(r.apkSize > 0 ? LocaleController.formatString(R.string.AppUpdateVersionAndSize, version, AndroidUtilities.formatFileSize(r.apkSize)) : version);
        msg.append('\n').append(LocaleController.formatString(R.string.NagramUpdateInstalled, currentTag().substring(1)));
        if (!TextUtils.isEmpty(r.body)) {
            msg.append("\n\n").append(r.body.trim());
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        builder.setTitle(LocaleController.getString(R.string.NagramUpdateTitle));
        builder.setMessage(msg.toString());
        builder.setPositiveButton(LocaleController.getString(R.string.AppUpdateDownloadNow), (d, w) -> {
            if (TextUtils.isEmpty(r.apkUrl)) {
                Browser.openUrl(activity, r.htmlUrl);
            } else {
                download(activity, r);
            }
        });
        builder.setNeutralButton(LocaleController.getString(R.string.NagramUpdateReleasePage), (d, w) -> Browser.openUrl(activity, r.htmlUrl));
        builder.setNegativeButton(LocaleController.getString(R.string.AppUpdateRemindMeLater), null);
        try {
            builder.show();
        } catch (Exception e) {
            FileLog.e(e);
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

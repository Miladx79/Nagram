package com.radolyn.ayugram.messages;

import android.content.ClipData;
import android.content.Intent;
import android.database.Cursor;
import android.text.TextUtils;

import androidx.core.content.FileProvider;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.radolyn.ayugram.AyuConstants;
import com.radolyn.ayugram.database.AyuData;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import xyz.nextalone.nagram.NaConfig;

/**
 * The saved deleted/edited messages archive, based on (ArchiveCache.pruneIfNeeded,
 * ArchiveStore stats/search/JSON, ArchiveExportHelper) onto the Ayu database.
 * Ayu keeps one database for every account (userId column); the time a row was caught
 * (entityCreateDate) is the deleted_at / archived_at.
 */
public final class AyuArchive {
    public static final int TTL_NEVER = 0;
    public static final int TTL_ONE_DAY = 1;
    public static final int TTL_ONE_WEEK = 7;
    public static final int TTL_ONE_MONTH = 30;
    public static final int TTL_THREE_MONTHS = 90;
    public static final int TTL_SIX_MONTHS = 180;
    public static final int[] TTL_VALUES = {TTL_NEVER, TTL_ONE_DAY, TTL_ONE_WEEK, TTL_ONE_MONTH, TTL_THREE_MONTHS, TTL_SIX_MONTHS};

    /** STARTUP_DELAY_MS: archive work starts 20 s after launch. */
    private static final long STARTUP_DELAY_MS = 20_000L;
    private static final int SEARCH_LIMIT = 100;
    private static boolean startupScheduled;

    private AyuArchive() {
    }

    // ---------------------------------------------------------------- TTL + quota at start-up

    /** runs the TTL prune and the archive size limit 20 s after start. */
    public static synchronized void scheduleStartup() {
        if (startupScheduled) {
            return;
        }
        startupScheduled = true;
        Utilities.globalQueue.postRunnable(() -> {
            pruneNow();
            AyuMessagesController.trimAttachmentsFolderToLimit();
        }, STARTUP_DELAY_MS);
    }

    public static int getTtlDays() {
        return NaConfig.INSTANCE.getDeletedMessagesTtl().Int();
    }

    public static void setTtlDays(int days) {
        NaConfig.INSTANCE.getDeletedMessagesTtl().setConfigInt(days);
        if (days != TTL_NEVER) {
            pruneIfNeeded();
        }
    }

    public static String ttlLabel(int days) {
        switch (days) {
            case TTL_ONE_DAY:
                return LocaleController.getString(R.string.AyuArchiveTtlDay);
            case TTL_ONE_WEEK:
                return LocaleController.getString(R.string.AyuArchiveTtlWeek);
            case TTL_ONE_MONTH:
                return LocaleController.getString(R.string.AyuArchiveTtlMonth);
            case TTL_THREE_MONTHS:
                return LocaleController.getString(R.string.AyuArchiveTtlThreeMonths);
            case TTL_SIX_MONTHS:
                return LocaleController.getString(R.string.AyuArchiveTtlSixMonths);
            default:
                return LocaleController.getString(R.string.AyuArchiveTtlNever);
        }
    }

    public static void pruneIfNeeded() {
        if (getTtlDays() == TTL_NEVER) {
            return;
        }
        Utilities.globalQueue.postRunnable(AyuArchive::pruneNow);
    }

    /** Deletes saved deleted messages and edit history caught before the chosen period, with their saved files. */
    private static synchronized void pruneNow() {
        int days = getTtlDays();
        if (days <= TTL_NEVER) {
            return;
        }
        try {
            SupportSQLiteDatabase db = database();
            if (db == null) {
                return;
            }
            long cutoff = System.currentTimeMillis() / 1000L - days * 86400L;
            Object[] args = {cutoff};
            String deletedWhere = "entityCreateDate > 0 AND entityCreateDate < ?";
            ArrayList<String> paths = new ArrayList<>();
            collectPaths(db, "DeletedMessage", deletedWhere, args, paths);
            collectPaths(db, "EditedMessage", deletedWhere, args, paths);
            db.execSQL("DELETE FROM DeletedMessageReaction WHERE deletedMessageId IN (SELECT fakeId FROM DeletedMessage WHERE " + deletedWhere + ")", args);
            db.execSQL("DELETE FROM DeletedMessage WHERE " + deletedWhere, args);
            db.execSQL("DELETE FROM EditedMessage WHERE " + deletedWhere, args);
            deleteUnreferencedFiles(db, paths);
        } catch (Exception e) {
            FileLog.e("AyuArchive prune", e);
        }
    }

    // ---------------------------------------------------------------- selective deletion

    /** ArchiveCache.clearCache(deletedOnly = true) / clearEditHistory for the chosen chats of one account. */
    public static void clearDialogs(int account, Collection<Long> dialogIds, boolean deleted, boolean edited, Runnable onDone) {
        long userId = UserConfig.getInstance(account).getClientUserId();
        ArrayList<Long> ids = new ArrayList<>(dialogIds);
        Utilities.globalQueue.postRunnable(() -> {
            try {
                SupportSQLiteDatabase db = database();
                if (db != null && !ids.isEmpty()) {
                    String where = "userId = " + userId + " AND dialogId IN (" + TextUtils.join(",", ids) + ")";
                    ArrayList<String> paths = new ArrayList<>();
                    if (deleted) {
                        collectPaths(db, "DeletedMessage", where, null, paths);
                        db.execSQL("DELETE FROM DeletedMessageReaction WHERE deletedMessageId IN (SELECT fakeId FROM DeletedMessage WHERE " + where + ")");
                        db.execSQL("DELETE FROM DeletedMessage WHERE " + where);
                    }
                    if (edited) {
                        collectPaths(db, "EditedMessage", where, null, paths);
                        db.execSQL("DELETE FROM EditedMessage WHERE " + where);
                    }
                    deleteUnreferencedFiles(db, paths);
                }
            } catch (Exception e) {
                FileLog.e("AyuArchive clear", e);
            }
            if (onDone != null) {
                AndroidUtilities.runOnUIThread(onDone);
            }
        });
    }

    // ---------------------------------------------------------------- per chat stats (archive screen)

    public static class DialogStat {
        public final long dialogId;
        public final int count;
        public final long lastDate;
        public final String preview;
        public final long latestFromId;
        public final int latestMessageId;

        DialogStat(long dialogId, int count, long lastDate, String preview, long latestFromId, int latestMessageId) {
            this.dialogId = dialogId;
            this.count = count;
            this.lastDate = lastDate;
            this.preview = preview;
            this.latestFromId = latestFromId;
            this.latestMessageId = latestMessageId;
        }
    }

    /** ArchiveStore.getDeletedMessagesStats: one entry per chat, newest first. Runs on the caller's thread. */
    public static List<DialogStat> loadStats(long userId, boolean edited) {
        ArrayList<DialogStat> result = new ArrayList<>();
        SupportSQLiteDatabase db = database();
        if (db == null) {
            return result;
        }
        String table = edited ? "EditedMessage" : "DeletedMessage";
        try (Cursor cursor = db.query("SELECT dialogId, COUNT(*), MAX(CASE WHEN entityCreateDate > 0 THEN entityCreateDate ELSE date END) FROM " + table + " WHERE userId = ? GROUP BY dialogId", new Object[]{userId})) {
            while (cursor.moveToNext()) {
                long dialogId = cursor.getLong(0);
                int count = cursor.getInt(1);
                long lastDate = cursor.getLong(2);
                String preview = "";
                long fromId = 0L;
                int messageId = 0;
                try (Cursor latest = db.query("SELECT text, fromId, documentType, mimeType, messageId FROM " + table + " WHERE userId = ? AND dialogId = ? ORDER BY date DESC, messageId DESC LIMIT 1", new Object[]{userId, dialogId})) {
                    if (latest.moveToFirst()) {
                        String text = latest.isNull(0) ? "" : latest.getString(0);
                        preview = TextUtils.isEmpty(text) || TextUtils.isEmpty(text.trim()) ? mediaLabel(latest.getInt(2), latest.isNull(3) ? null : latest.getString(3)) : text;
                        fromId = edited ? 0L : latest.getLong(1);
                        messageId = latest.getInt(4);
                    }
                }
                result.add(new DialogStat(dialogId, count, lastDate, preview, fromId, messageId));
            }
        } catch (Exception e) {
            FileLog.e("AyuArchive stats", e);
        }
        result.sort((a, b) -> Long.compare(b.lastDate, a.lastDate));
        return result;
    }

    /** DeletedMessagesHelper.mediaLabel, from what the Ayu row keeps (type and mime instead of the TL media). */
    private static String mediaLabel(int documentType, String mimeType) {
        switch (documentType) {
            case AyuConstants.DOCUMENT_TYPE_PHOTO:
                return LocaleController.getString(R.string.AttachPhoto);
            case AyuConstants.DOCUMENT_TYPE_STICKER:
                return LocaleController.getString(R.string.AttachSticker);
            case AyuConstants.DOCUMENT_TYPE_FILE:
                if (mimeType != null) {
                    if (mimeType.equals("video/mp4") || mimeType.startsWith("video/")) {
                        return LocaleController.getString(R.string.AttachVideo);
                    }
                    if (mimeType.equals("audio/ogg")) {
                        return LocaleController.getString(R.string.AttachAudio);
                    }
                    if (mimeType.startsWith("audio/")) {
                        return LocaleController.getString(R.string.AttachMusic);
                    }
                    if (mimeType.equals("image/gif")) {
                        return LocaleController.getString(R.string.AttachGif);
                    }
                }
                return LocaleController.getString(R.string.AttachDocument);
            default:
                return "";
        }
    }

    // ---------------------------------------------------------------- search

    public static class SearchResult {
        public final long dialogId;
        public final int messageId;
        public final String text;
        public final int date;
        public final boolean isEdit;

        SearchResult(long dialogId, int messageId, String text, int date, boolean isEdit) {
            this.dialogId = dialogId;
            this.messageId = messageId;
            this.text = text;
            this.date = date;
            this.isEdit = isEdit;
        }
    }

    /** ArchiveStore.searchArchive: SQLite LIKE ignores case for latin letters only, so the text is matched here. */
    public static List<SearchResult> search(long userId, String query, boolean edits) {
        ArrayList<SearchResult> list = new ArrayList<>();
        SupportSQLiteDatabase db = database();
        if (db == null) {
            return list;
        }
        String table = edits ? "EditedMessage" : "DeletedMessage";
        try (Cursor cursor = db.query("SELECT dialogId, messageId, text, date FROM " + table + " WHERE userId = ? ORDER BY date DESC", new Object[]{userId})) {
            while (list.size() < SEARCH_LIMIT && cursor.moveToNext()) {
                if (cursor.isNull(2)) {
                    continue;
                }
                String text = cursor.getString(2);
                if (containsIgnoreCase(text, query)) {
                    list.add(new SearchResult(cursor.getLong(0), cursor.getInt(1), text, cursor.getInt(3), edits));
                }
            }
        } catch (Exception e) {
            FileLog.e("AyuArchive search", e);
        }
        return list;
    }

    private static boolean containsIgnoreCase(String text, String query) {
        int max = text.length() - query.length();
        for (int i = 0; i <= max; i++) {
            if (text.regionMatches(true, i, query, 0, query.length())) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- JSON export

    public static void export(BaseFragment fragment) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        File filesDir = fragment.getParentActivity().getFilesDir();
        long userId = UserConfig.getInstance(fragment.getCurrentAccount()).getClientUserId();
        Utilities.globalQueue.postRunnable(() -> {
            File file = null;
            int count = 0;
            try {
                File dir = new File(filesDir, "cache/nagram_share_once");
                if (!dir.exists()) {
                    dir.mkdirs();
                }
                String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
                File target = new File(dir, "nagram-archive-" + stamp + ".json");
                try (Writer out = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(target), StandardCharsets.UTF_8))) {
                    count = writeArchiveJson(userId, out);
                }
                file = target;
            } catch (Exception e) {
                FileLog.e("AyuArchive export", e);
            }
            File finalFile = file;
            int finalCount = count;
            AndroidUtilities.runOnUIThread(() -> finishExport(fragment, finalFile, finalCount));
        });
    }

    private static int writeArchiveJson(long userId, Writer out) throws Exception {
        SupportSQLiteDatabase db = database();
        if (db == null) {
            throw new IllegalStateException("no database");
        }
        int count = 0;
        out.write("{\n\"deleted\": [");
        try (Cursor cursor = db.query("SELECT dialogId, messageId, fromId, date, text, mediaPath FROM DeletedMessage WHERE userId = ? ORDER BY date ASC", new Object[]{userId})) {
            boolean first = true;
            while (cursor.moveToNext()) {
                if (!first) {
                    out.write(",");
                }
                first = false;
                count++;
                out.write("\n{\"dialog_id\":" + cursor.getLong(0) + ",\"msg_id\":" + cursor.getInt(1) + ",\"from_id\":" + cursor.getLong(2)
                        + ",\"date\":" + cursor.getInt(3) + ",\"text\":" + quote(cursor, 4) + ",\"media_path\":" + quote(cursor, 5) + "}");
            }
        }
        out.write("\n],\n\"edits\": [");
        try (Cursor cursor = db.query("SELECT dialogId, messageId, date, text, mediaPath FROM EditedMessage WHERE userId = ? ORDER BY date ASC", new Object[]{userId})) {
            boolean first = true;
            while (cursor.moveToNext()) {
                if (!first) {
                    out.write(",");
                }
                first = false;
                count++;
                out.write("\n{\"dialog_id\":" + cursor.getLong(0) + ",\"msg_id\":" + cursor.getInt(1) + ",\"date\":" + cursor.getInt(2)
                        + ",\"text\":" + quote(cursor, 3) + ",\"media_path\":" + quote(cursor, 4) + "}");
            }
        }
        out.write("\n]\n}\n");
        return count;
    }

    private static String quote(Cursor cursor, int column) {
        return cursor.isNull(column) ? "null" : JSONObject.quote(cursor.getString(column));
    }

    private static void finishExport(BaseFragment fragment, File file, int count) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        if (file == null || count == 0) {
            if (file != null) {
                file.delete();
            }
            String text = LocaleController.getString(file == null ? R.string.ErrorOccurred : R.string.AyuArchiveExportEmpty);
            BulletinFactory.of(fragment).createErrorBulletin(text).show();
            return;
        }
        try {
            android.app.Activity activity = fragment.getParentActivity();
            android.net.Uri uri = FileProvider.getUriForFile(activity, ApplicationLoader.getApplicationId() + ".provider", file);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("application/json");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.setClipData(ClipData.newUri(activity.getContentResolver(), file.getName(), uri));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(send, LocaleController.getString(R.string.ShareFile)));
        } catch (Exception e) {
            FileLog.e("AyuArchive share", e);
            BulletinFactory.of(fragment).createErrorBulletin(LocaleController.getString(R.string.ErrorOccurred)).show();
        }
    }

    // ---------------------------------------------------------------- helpers

    private static SupportSQLiteDatabase database() {
        try {
            if (AyuData.getDatabase() == null) {
                AyuData.create();
            }
            return AyuData.getDatabase().getOpenHelper().getWritableDatabase();
        } catch (Exception e) {
            FileLog.e("AyuArchive database", e);
            return null;
        }
    }

    private static void collectPaths(SupportSQLiteDatabase db, String table, String where, Object[] args, List<String> out) {
        try (Cursor cursor = db.query("SELECT mediaPath, hqThumbPath FROM " + table + " WHERE " + where, args == null ? new Object[0] : args)) {
            while (cursor.moveToNext()) {
                for (int c = 0; c < 2; c++) {
                    if (!cursor.isNull(c)) {
                        String path = cursor.getString(c);
                        if (!TextUtils.isEmpty(path)) {
                            out.add(path);
                        }
                    }
                }
            }
        } catch (Exception e) {
            FileLog.e("AyuArchive paths", e);
        }
    }

    private static boolean isReferenced(SupportSQLiteDatabase db, String path) {
        Object[] args = {path, path, path, path};
        try (Cursor cursor = db.query("SELECT 1 FROM DeletedMessage WHERE mediaPath = ? OR hqThumbPath = ? UNION ALL SELECT 1 FROM EditedMessage WHERE mediaPath = ? OR hqThumbPath = ? LIMIT 1", args)) {
            return cursor.moveToFirst();
        } catch (Exception e) {
            return true;
        }
    }

    /** Only files of our own Saved Attachments folder that no other row uses are deleted. */
    private static void deleteUnreferencedFiles(SupportSQLiteDatabase db, Collection<String> paths) {
        if (paths.isEmpty()) {
            return;
        }
        String root;
        try {
            root = AyuMessagesController.attachmentsPath.getCanonicalPath() + File.separator;
        } catch (Exception e) {
            return;
        }
        for (String path : new LinkedHashSet<>(paths)) {
            try {
                File file = new File(path).getCanonicalFile();
                if (!file.getPath().startsWith(root) || !file.isFile() || isReferenced(db, path)) {
                    continue;
                }
                if (!file.delete()) {
                    file.deleteOnExit();
                }
            } catch (Exception e) {
                FileLog.e("AyuArchive delete file", e);
            }
        }
    }

    /** Stats indexed by chat, used by the archive screen to merge deleted and edited. */
    public static Map<Long, DialogStat> byDialog(List<DialogStat> stats) {
        HashMap<Long, DialogStat> map = new HashMap<>();
        for (DialogStat stat : stats) {
            map.put(stat.dialogId, stat);
        }
        return map;
    }
}

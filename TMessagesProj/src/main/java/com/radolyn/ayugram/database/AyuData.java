/*
 * This is the source code of AyuGram for Android.
 *
 * We do not and cannot prevent the use of our code,
 * but be respectful and credit the original author.
 *
 * Copyright @Radolyn, 2023
 */

package com.radolyn.ayugram.database;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.system.Os;

import androidx.room.Room;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.radolyn.ayugram.AyuConstants;
import com.radolyn.ayugram.database.dao.DeletedDialogDao;
import com.radolyn.ayugram.database.dao.DeletedMessageDao;
import com.radolyn.ayugram.database.dao.EditedMessageDao;
import com.radolyn.ayugram.database.dao.LastSeenDao;
import com.radolyn.ayugram.messages.AyuMessagesController;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.LaunchActivity;

import java.io.File;
import java.io.IOException;

import tw.nekomimi.nekogram.helpers.AppRestartHelper;
import tw.nekomimi.nekogram.settings.NekoExperimentalSettingsActivity;
import com.radolyn.ayugram.AyuUtils;

public class AyuData {
    private static final String IMPORT_DATABASE = AyuConstants.AYU_DATABASE + "-import";

    public static long dbSize, attachmentsSize, totalSize;
    private static AyuDatabase database;
    private static EditedMessageDao editedMessageDao;
    private static DeletedMessageDao deletedMessageDao;
    private static LastSeenDao lastSeenDao;
    private static DeletedDialogDao deletedDialogDao;
    private static com.radolyn.ayugram.database.dao.SpyReadDao spyReadDao;
    private static com.radolyn.ayugram.database.dao.RegexFilterDao regexFilterDao;
    private static com.radolyn.ayugram.database.dao.ContactChangeDao contactChangeDao;

    private static final Migration MIGRATION_21_22 = new Migration(21, 22) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE INDEX IF NOT EXISTS index_deletedmessage_userId_dialogId_messageId ON deletedmessage(userId, dialogId, messageId)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_deletedmessage_userId_dialogId_topicId_messageId ON deletedmessage(userId, dialogId, topicId, messageId)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_deletedmessage_userId_dialogId_replyMessageId_messageId ON deletedmessage(userId, dialogId, replyMessageId, messageId)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_deletedmessage_userId_dialogId_groupedId_messageId ON deletedmessage(userId, dialogId, groupedId, messageId)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_deletedmessage_dialogId ON deletedmessage(dialogId)");

            database.execSQL("CREATE INDEX IF NOT EXISTS index_editedmessage_userId_dialogId_messageId_entityCreateDate ON editedmessage(userId, dialogId, messageId, entityCreateDate)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_editedmessage_userId_entityCreateDate ON editedmessage(userId, entityCreateDate)");
            database.execSQL("CREATE INDEX IF NOT EXISTS index_editedmessage_dialogId_messageId ON editedmessage(dialogId, messageId)");

            database.execSQL("CREATE INDEX IF NOT EXISTS index_deletedmessagereaction_deletedMessageId ON deletedmessagereaction(deletedMessageId)");
        }
    };

    private static final Migration MIGRATION_22_23 = new Migration(22, 23) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE DeletedMessage ADD COLUMN replyQuote INTEGER NOT NULL DEFAULT 0");
            database.execSQL("ALTER TABLE DeletedMessage ADD COLUMN replyQuoteText TEXT");
            database.execSQL("ALTER TABLE DeletedMessage ADD COLUMN replyQuoteEntities BLOB");
            database.execSQL("ALTER TABLE DeletedMessage ADD COLUMN replyFromSerialized BLOB");

            database.execSQL("ALTER TABLE EditedMessage ADD COLUMN replyQuote INTEGER NOT NULL DEFAULT 0");
            database.execSQL("ALTER TABLE EditedMessage ADD COLUMN replyQuoteText TEXT");
            database.execSQL("ALTER TABLE EditedMessage ADD COLUMN replyQuoteEntities BLOB");
            database.execSQL("ALTER TABLE EditedMessage ADD COLUMN replyFromSerialized BLOB");
        }
    };

    private static final Migration MIGRATION_23_24 = new Migration(23, 24) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE DeletedMessage ADD COLUMN replyMarkupSerialized BLOB");
            database.execSQL("ALTER TABLE EditedMessage ADD COLUMN replyMarkupSerialized BLOB");
        }
    };

    private static final Migration MIGRATION_24_25 = new Migration(24, 25) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE DeletedMessage ADD COLUMN forwards INTEGER NOT NULL DEFAULT 0");
            database.execSQL("ALTER TABLE EditedMessage ADD COLUMN forwards INTEGER NOT NULL DEFAULT 0");
        }
    };

    private static final Migration MIGRATION_25_26 = new Migration(25, 26) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS LastSeenEntity (userId INTEGER NOT NULL, lastSeen INTEGER NOT NULL, PRIMARY KEY(userId))");
        }
    };

    private static final Migration MIGRATION_26_27 = new Migration(26, 27) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS `DeletedDialog` (`fakeId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `userId` INTEGER NOT NULL, `dialogId` INTEGER NOT NULL, `peerId` INTEGER NOT NULL, `folderId` INTEGER, `topMessage` INTEGER NOT NULL, `lastMessageDate` INTEGER NOT NULL, `flags` INTEGER NOT NULL, `entityCreateDate` INTEGER NOT NULL)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_DeletedDialog_userId_dialogId` ON `DeletedDialog` (`userId`, `dialogId`)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_DeletedDialog_userId_entityCreateDate` ON `DeletedDialog` (`userId`, `entityCreateDate`)");
        }
    };

    private static final Migration MIGRATION_27_28 = new Migration(27, 28) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS `SpyMessageRead` (`fakeId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `userId` INTEGER NOT NULL, `dialogId` INTEGER NOT NULL, `messageId` INTEGER NOT NULL, `entityCreateDate` INTEGER NOT NULL)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_SpyMessageRead_userId_dialogId_messageId` ON `SpyMessageRead` (`userId`, `dialogId`, `messageId`)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_SpyMessageRead_userId_entityCreateDate` ON `SpyMessageRead` (`userId`, `entityCreateDate`)");
            database.execSQL("CREATE TABLE IF NOT EXISTS `SpyMessageContentsRead` (`fakeId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `userId` INTEGER NOT NULL, `dialogId` INTEGER NOT NULL, `messageId` INTEGER NOT NULL, `entityCreateDate` INTEGER NOT NULL)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_SpyMessageContentsRead_userId_dialogId_messageId` ON `SpyMessageContentsRead` (`userId`, `dialogId`, `messageId`)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_SpyMessageContentsRead_userId_entityCreateDate` ON `SpyMessageContentsRead` (`userId`, `entityCreateDate`)");
        }
    };

    // Nagram XF message filters (regex filters + per-chat exclusions), schema 29
    private static final Migration MIGRATION_28_29 = new Migration(28, 29) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS `RegexFilter` (`id` TEXT NOT NULL, `text` TEXT, `dialogId` INTEGER, `enabled` INTEGER NOT NULL, `caseInsensitive` INTEGER NOT NULL, `reversed` INTEGER NOT NULL, PRIMARY KEY(`id`))");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_RegexFilter_dialogId` ON `RegexFilter` (`dialogId`)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_RegexFilter_enabled` ON `RegexFilter` (`enabled`)");
            database.execSQL("CREATE TABLE IF NOT EXISTS `RegexFilterGlobalExclusion` (`dialogId` INTEGER NOT NULL, `filterId` TEXT NOT NULL, PRIMARY KEY(`dialogId`, `filterId`))");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_RegexFilterGlobalExclusion_dialogId` ON `RegexFilterGlobalExclusion` (`dialogId`)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_RegexFilterGlobalExclusion_filterId` ON `RegexFilterGlobalExclusion` (`filterId`)");
        }
    };

    // Nagram test21: DeletedMessage.ayuFlags (rescued from notification), schema 30
    private static final Migration MIGRATION_29_30 = new Migration(29, 30) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("ALTER TABLE `DeletedMessage` ADD COLUMN `ayuFlags` INTEGER NOT NULL DEFAULT 0");
        }
    };

    // Nagram test26: ContactChange, schema 31
    private static final Migration MIGRATION_30_31 = new Migration(30, 31) {
        @Override
        public void migrate(SupportSQLiteDatabase database) {
            database.execSQL("CREATE TABLE IF NOT EXISTS `ContactChange` (`fakeId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `userId` INTEGER NOT NULL, `peerId` INTEGER NOT NULL, `field` TEXT NOT NULL, `oldValue` TEXT, `newValue` TEXT, `date` INTEGER NOT NULL)");
            database.execSQL("CREATE INDEX IF NOT EXISTS `index_ContactChange_userId_peerId_date` ON `ContactChange` (`userId`, `peerId`, `date`)");
        }
    };

    static {
        create();
    }

    private static final String FILTER_SNAPSHOT_PREFS = "ayu_filter_snapshot";

    /** Keeps the message filters when the Ayu database is cleared or replaced by an import. */
    private static void snapshotFilters() {
        try {
            if (regexFilterDao == null) {
                return;
            }
            java.util.List<com.radolyn.ayugram.database.entities.RegexFilter> filters = regexFilterDao.getAll();
            java.util.List<com.radolyn.ayugram.database.entities.RegexFilterGlobalExclusion> exclusions = regexFilterDao.getAllExclusions();
            if ((filters == null || filters.isEmpty()) && (exclusions == null || exclusions.isEmpty())) {
                return;
            }
            com.google.gson.Gson gson = new com.google.gson.Gson();
            ApplicationLoader.applicationContext.getSharedPreferences(FILTER_SNAPSHOT_PREFS, Context.MODE_PRIVATE).edit()
                    .putString("filters", gson.toJson(filters))
                    .putString("exclusions", gson.toJson(exclusions))
                    .commit();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static void restoreFiltersSnapshot() {
        try {
            android.content.SharedPreferences prefs = ApplicationLoader.applicationContext.getSharedPreferences(FILTER_SNAPSHOT_PREFS, Context.MODE_PRIVATE);
            String filtersJson = prefs.getString("filters", null);
            String exclusionsJson = prefs.getString("exclusions", null);
            if (filtersJson == null && exclusionsJson == null) {
                return;
            }
            if (regexFilterDao.getCount() == 0) {
                com.google.gson.Gson gson = new com.google.gson.Gson();
                com.radolyn.ayugram.database.entities.RegexFilter[] filters = filtersJson == null ? null : gson.fromJson(filtersJson, com.radolyn.ayugram.database.entities.RegexFilter[].class);
                com.radolyn.ayugram.database.entities.RegexFilterGlobalExclusion[] exclusions = exclusionsJson == null ? null : gson.fromJson(exclusionsJson, com.radolyn.ayugram.database.entities.RegexFilterGlobalExclusion[].class);
                if (filters != null) {
                    for (int i = filters.length - 1; i >= 0; i--) {
                        if (filters[i] != null && filters[i].id != null) {
                            regexFilterDao.insert(filters[i]);
                        }
                    }
                }
                if (exclusions != null) {
                    for (com.radolyn.ayugram.database.entities.RegexFilterGlobalExclusion exclusion : exclusions) {
                        if (exclusion != null && exclusion.filterId != null) {
                            regexFilterDao.insertExclusion(exclusion);
                        }
                    }
                }
            }
            prefs.edit().clear().commit();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    public static synchronized void create() {
        database = createDatabase(AyuConstants.AYU_DATABASE);

        editedMessageDao = database.editedMessageDao();
        deletedMessageDao = database.deletedMessageDao();
        lastSeenDao = database.lastSeenDao();
        deletedDialogDao = database.deletedDialogDao();
        spyReadDao = database.spyReadDao();
        regexFilterDao = database.regexFilterDao();
        contactChangeDao = database.contactChangeDao();
        restoreFiltersSnapshot();
        FilterPrefsMigrator.runIfNeeded();
    }

    private static AyuDatabase createDatabase(String name) {
        return Room.databaseBuilder(ApplicationLoader.applicationContext, AyuDatabase.class, name)
                .allowMainThreadQueries()
                .fallbackToDestructiveMigrationOnDowngrade()
                .addMigrations(MIGRATION_21_22, MIGRATION_22_23, MIGRATION_23_24, MIGRATION_24_25, MIGRATION_25_26, MIGRATION_26_27, MIGRATION_27_28, MIGRATION_28_29, MIGRATION_29_30, MIGRATION_30_31)
                .build();
    }

    public static AyuDatabase getDatabase() {
        return database;
    }

    public static EditedMessageDao getEditedMessageDao() {
        return editedMessageDao;
    }

    public static DeletedMessageDao getDeletedMessageDao() {
        return deletedMessageDao;
    }

    public static LastSeenDao getLastSeenDao() {
        return lastSeenDao;
    }

    public static com.radolyn.ayugram.database.dao.SpyReadDao getSpyReadDao() {
        return spyReadDao;
    }

    public static com.radolyn.ayugram.database.dao.RegexFilterDao getRegexFilterDao() {
        return regexFilterDao;
    }

    public static com.radolyn.ayugram.database.dao.ContactChangeDao getContactChangeDao() {
        return contactChangeDao;
    }

    public static DeletedDialogDao getDeletedDialogDao() {
        return deletedDialogDao;
    }

    public static synchronized void clean() {
        snapshotFilters();
        if (database != null) {
            try {
                database.close();
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        clearReferences();
        ApplicationLoader.applicationContext.deleteDatabase(AyuConstants.AYU_DATABASE);
    }

    private static void clearReferences() {
        database = null;
        editedMessageDao = null;
        deletedMessageDao = null;
        lastSeenDao = null;
        deletedDialogDao = null;
        spyReadDao = null;
        regexFilterDao = null;
        contactChangeDao = null;
    }

    public static void importAyuDatabase(BaseFragment fragment, File importFile) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        AlertDialog progressDialog = new AlertDialog(fragment.getParentActivity(), AlertDialog.ALERT_TYPE_SPINNER, fragment.getResourceProvider());
        progressDialog.setCanCancel(false);
        progressDialog.show();
        Utilities.globalQueue.postRunnable(() -> {
            try {
                importDatabase(importFile);
                AndroidUtilities.runOnUIThread(() -> {
                    Context context = ApplicationLoader.applicationContext;
                    AppRestartHelper.triggerRebirth(context, new Intent(context, LaunchActivity.class));
                });
            } catch (Exception e) {
                FileLog.e(e);
                AndroidUtilities.runOnUIThread(() -> {
                    progressDialog.dismiss();
                    if (fragment.getParentActivity() != null) {
                        BulletinFactory.of(fragment).createSimpleBulletin(R.raw.error, getString(R.string.ErrorOccurred)).show();
                    }
                });
            }
        });
    }

    public static synchronized void importDatabase(File sourceFile) throws Exception {
        if (!sourceFile.isFile()) {
            throw new IOException("Ayu database import file does not exist");
        }

        Context context = ApplicationLoader.applicationContext;
        File importFile = context.getDatabasePath(IMPORT_DATABASE);
        File databaseFile = context.getDatabasePath(AyuConstants.AYU_DATABASE);

        context.deleteDatabase(IMPORT_DATABASE);

        try {
            if (!AndroidUtilities.copyFile(sourceFile, importFile)) {
                throw new IOException("Failed to stage Ayu database");
            }
            validateImportDatabase(importFile);

            AyuDatabase importDatabase = createDatabase(IMPORT_DATABASE);
            try {
                SupportSQLiteDatabase imported = importDatabase.getOpenHelper().getWritableDatabase();
                try (Cursor cursor = imported.query("PRAGMA wal_checkpoint(FULL)")) {
                    if (!cursor.moveToFirst() || cursor.getInt(0) != 0) {
                        throw new IOException("Ayu database checkpoint is busy");
                    }
                }
            } finally {
                importDatabase.close();
            }

            checkpointDatabase();
            snapshotFilters();
            try {
                database.close();
            } finally {
                clearReferences();
            }
            deleteSidecars(databaseFile);
            Os.rename(importFile.getAbsolutePath(), databaseFile.getAbsolutePath());
        } catch (Exception e) {
            if (database == null) {
                try {
                    create();
                    database.getOpenHelper().getWritableDatabase();
                    AyuMessagesController.getInstance().refreshDaos();
                } catch (Exception restoreError) {
                    e.addSuppressed(restoreError);
                }
            }
            throw e;
        } finally {
            context.deleteDatabase(IMPORT_DATABASE);
        }
    }

    private static void validateImportDatabase(File importFile) throws IOException {
        try (SQLiteDatabase imported = SQLiteDatabase.openDatabase(importFile.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY)) {
            if (!imported.isDatabaseIntegrityOk()) {
                throw new IOException("Ayu database integrity check failed");
            }
            int version = imported.getVersion();
            if (version < AyuDatabase.MIN_SUPPORTED_VERSION || version > AyuDatabase.VERSION) {
                throw new IOException("Unsupported Ayu database version: " + version);
            }
        }
    }

    /**
     * True when {@code file} can replace the current database as a whole: a schema this build knows
     * (the shared NagramX/AyuGram versions, or exactly this build's version with the same identity hash).
     * Anything else (for example a newer Nagram XF / AyuGram export) can only be merged.
     */
    public static boolean canReplaceWith(File file) {
        try (SQLiteDatabase imported = SQLiteDatabase.openDatabase(file.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY)) {
            int version = imported.getVersion();
            if (version >= AyuDatabase.MIN_SUPPORTED_VERSION && version <= AyuDatabase.MAX_SHARED_VERSION || version == 27 && isOwnV27(imported)) { // this fork before AyuMoments, migrates to 28
                return true;
            }
            if ((version == 28 || version == 29 || version == 30 && hasColumn(imported, "DeletedMessage", "ayuFlags")) && isOwnV28Plus(imported)) { // this fork's older schemas, migrated up by Room
                return true;
            }
            if (version != AyuDatabase.VERSION) {
                return false;
            }
            String importedHash = readIdentityHash(imported);
            String currentHash;
            try (Cursor cursor = database.getOpenHelper().getReadableDatabase().query("SELECT identity_hash FROM room_master_table WHERE id = 42")) {
                currentHash = cursor.moveToFirst() ? cursor.getString(0) : null;
            }
            return importedHash != null && importedHash.equals(currentHash);
        } catch (Exception e) {
            FileLog.e("canReplaceWith", e);
            return false;
        }
    }

    /** This fork's schema 27 (LastSeenEntity + DeletedDialog), not Nagram XF's own 27. */
    private static boolean isOwnV27(SQLiteDatabase db) {
        return hasTable(db, "LastSeenEntity") && hasTable(db, "DeletedDialog") && !hasTable(db, "SpyLastSeen");
    }

    /** This fork's schema 28/29 (LastSeenEntity + spy read tables), not Nagram XF's numbering. */
    private static boolean isOwnV28Plus(SQLiteDatabase db) {
        return hasTable(db, "LastSeenEntity") && hasTable(db, "DeletedDialog") && hasTable(db, "SpyMessageRead") && !hasTable(db, "SpyLastSeen");
    }

    private static boolean hasColumn(SQLiteDatabase db, String table, String column) {
        try (Cursor cursor = db.rawQuery("PRAGMA table_info(`" + table + "`)", null)) {
            int nameIndex = cursor.getColumnIndex("name");
            while (cursor.moveToNext()) {
                if (column.equalsIgnoreCase(cursor.getString(nameIndex))) return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private static boolean hasTable(SQLiteDatabase db, String name) {
        try (Cursor cursor = db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?", new String[]{name})) {
            return cursor.moveToFirst();
        } catch (Exception e) {
            return false;
        }
    }

    private static String readIdentityHash(SQLiteDatabase db) {
        try (Cursor cursor = db.rawQuery("SELECT identity_hash FROM room_master_table WHERE id = 42", null)) {
            return cursor.moveToFirst() ? cursor.getString(0) : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Copies the current database (after a WAL checkpoint) into {@code out}. */
    public static synchronized void exportDatabase(java.io.OutputStream out) throws IOException {
        checkpointDatabase();
        File dbFile = ApplicationLoader.applicationContext.getDatabasePath(AyuConstants.AYU_DATABASE);
        try (java.io.FileInputStream in = new java.io.FileInputStream(dbFile)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            out.flush();
        }
    }

    public static boolean writeStreamToFile(java.io.InputStream in, File target) {
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(target)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return true;
        } catch (Exception e) {
            FileLog.e("writeStreamToFile", e);
            return false;
        }
    }

    private static java.util.List<String> columns(SupportSQLiteDatabase db, String schema, String table) {
        java.util.ArrayList<String> list = new java.util.ArrayList<>();
        try (Cursor cursor = db.query("PRAGMA " + schema + ".table_info(`" + table + "`)")) {
            int nameIndex = cursor.getColumnIndex("name");
            while (cursor.moveToNext()) {
                list.add(cursor.getString(nameIndex));
            }
        }
        return list;
    }

    private static String commonColumns(SupportSQLiteDatabase db, String table, String exclude, String prefix) {
        java.util.List<String> main = columns(db, "main", table);
        java.util.List<String> src = columns(db, "ayusrc", table);
        StringBuilder sb = new StringBuilder();
        for (String c : main) {
            if (c.equalsIgnoreCase(exclude) || !containsIgnoreCase(src, c)) {
                continue;
            }
            if (sb.length() > 0) sb.append(", ");
            if (prefix != null) sb.append(prefix).append('.');
            sb.append('`').append(c).append('`');
        }
        return sb.toString();
    }

    private static boolean containsIgnoreCase(java.util.List<String> list, String value) {
        for (String s : list) {
            if (s.equalsIgnoreCase(value)) return true;
        }
        return false;
    }

    private static boolean hasTable(SupportSQLiteDatabase db, String schema, String table) {
        try (Cursor cursor = db.query("SELECT 1 FROM " + schema + ".sqlite_master WHERE type = 'table' AND name = ? COLLATE NOCASE", new Object[]{table})) {
            return cursor.moveToFirst();
        }
    }

    /**
     * Merges another anti-delete database into the current one: rows that already exist are skipped.
     * Works with older, newer and foreign (Nagram XF / AyuGram) exports as long as the tables share columns.
     * Returns how many deleted/edited messages were added.
     */
    public static synchronized int mergeDatabase(File sourceFile) throws Exception {
        validateReadable(sourceFile);
        SupportSQLiteDatabase db = database.getOpenHelper().getWritableDatabase();
        db.execSQL("ATTACH DATABASE '" + sourceFile.getAbsolutePath().replace("'", "''") + "' AS ayusrc");
        int added = 0;
        try {
            db.beginTransaction();
            try {
                if (hasTable(db, "ayusrc", "DeletedMessage")) {
                    long maxBefore = 0;
                    try (Cursor c = db.query("SELECT IFNULL(MAX(fakeId), 0) FROM main.DeletedMessage")) {
                        if (c.moveToFirst()) maxBefore = c.getLong(0);
                    }
                    String cols = commonColumns(db, "DeletedMessage", "fakeId", null);
                    String srcCols = commonColumns(db, "DeletedMessage", "fakeId", "s");
                    db.execSQL("INSERT INTO main.DeletedMessage (" + cols + ") SELECT " + srcCols + " FROM ayusrc.DeletedMessage s WHERE NOT EXISTS (SELECT 1 FROM main.DeletedMessage t WHERE t.userId = s.userId AND t.dialogId = s.dialogId AND t.topicId = s.topicId AND t.messageId = s.messageId)");
                    try (Cursor c = db.query("SELECT COUNT(*) FROM main.DeletedMessage WHERE fakeId > " + maxBefore)) {
                        if (c.moveToFirst()) added += c.getInt(0);
                    }
                    if (hasTable(db, "ayusrc", "DeletedMessageReaction")) {
                        String rCols = commonColumns(db, "DeletedMessageReaction", "fakeReactionId", null).replace("`deletedMessageId`, ", "").replace(", `deletedMessageId`", "");
                        String rSrc = commonColumns(db, "DeletedMessageReaction", "fakeReactionId", "r").replace("r.`deletedMessageId`, ", "").replace(", r.`deletedMessageId`", "");
                        if (!rCols.isEmpty()) {
                            db.execSQL("INSERT INTO main.DeletedMessageReaction (`deletedMessageId`, " + rCols + ") SELECT t.fakeId, " + rSrc +
                                    " FROM ayusrc.DeletedMessageReaction r JOIN ayusrc.DeletedMessage s ON r.deletedMessageId = s.fakeId" +
                                    " JOIN main.DeletedMessage t ON t.userId = s.userId AND t.dialogId = s.dialogId AND t.topicId = s.topicId AND t.messageId = s.messageId" +
                                    " WHERE t.fakeId > " + maxBefore);
                        }
                    }
                }
                if (hasTable(db, "ayusrc", "EditedMessage")) {
                    long maxBefore = 0;
                    try (Cursor c = db.query("SELECT IFNULL(MAX(fakeId), 0) FROM main.EditedMessage")) {
                        if (c.moveToFirst()) maxBefore = c.getLong(0);
                    }
                    String cols = commonColumns(db, "EditedMessage", "fakeId", null);
                    String srcCols = commonColumns(db, "EditedMessage", "fakeId", "s");
                    db.execSQL("INSERT INTO main.EditedMessage (" + cols + ") SELECT " + srcCols + " FROM ayusrc.EditedMessage s WHERE NOT EXISTS (SELECT 1 FROM main.EditedMessage t WHERE t.userId = s.userId AND t.dialogId = s.dialogId AND t.messageId = s.messageId AND t.entityCreateDate = s.entityCreateDate)");
                    try (Cursor c = db.query("SELECT COUNT(*) FROM main.EditedMessage WHERE fakeId > " + maxBefore)) {
                        if (c.moveToFirst()) added += c.getInt(0);
                    }
                }
                if (hasTable(db, "ayusrc", "LastSeenEntity")) {
                    db.execSQL("INSERT OR IGNORE INTO main.LastSeenEntity (userId, lastSeen) SELECT userId, lastSeen FROM ayusrc.LastSeenEntity");
                }
                if (hasTable(db, "ayusrc", "ContactChange")) {
                    String cols = commonColumns(db, "ContactChange", "fakeId", null);
                    String srcCols = commonColumns(db, "ContactChange", "fakeId", "s");
                    db.execSQL("INSERT INTO main.ContactChange (" + cols + ") SELECT " + srcCols + " FROM ayusrc.ContactChange s WHERE NOT EXISTS (SELECT 1 FROM main.ContactChange t WHERE t.userId = s.userId AND t.peerId = s.peerId AND t.field = s.field AND t.date = s.date)");
                }
                if (hasTable(db, "ayusrc", "DeletedDialog")) {
                    String cols = commonColumns(db, "DeletedDialog", "fakeId", null);
                    String srcCols = commonColumns(db, "DeletedDialog", "fakeId", "s");
                    db.execSQL("INSERT INTO main.DeletedDialog (" + cols + ") SELECT " + srcCols + " FROM ayusrc.DeletedDialog s WHERE NOT EXISTS (SELECT 1 FROM main.DeletedDialog t WHERE t.userId = s.userId AND t.dialogId = s.dialogId)");
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        } finally {
            db.execSQL("DETACH DATABASE ayusrc");
        }
        return added;
    }

    private static void validateReadable(File file) throws IOException {
        try (SQLiteDatabase imported = SQLiteDatabase.openDatabase(file.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY)) {
            if (!imported.isDatabaseIntegrityOk()) {
                throw new IOException("Ayu database integrity check failed");
            }
        }
    }

    private static void deleteSidecars(File databaseFile) throws IOException {
        String[] suffixes = {"-journal", "-shm", "-wal"};
        for (String suffix : suffixes) {
            File sidecar = new File(databaseFile.getAbsolutePath() + suffix);
            if (sidecar.exists() && !sidecar.delete()) {
                throw new IOException("Failed to delete Ayu database sidecar");
            }
        }
    }

    public static synchronized void checkpointDatabase() throws IOException {
        try (Cursor cursor = database.getOpenHelper().getWritableDatabase().query("PRAGMA wal_checkpoint(FULL)")) {
            if (!cursor.moveToFirst() || cursor.getInt(0) != 0) {
                throw new IOException("Ayu database checkpoint is busy");
            }
        }
    }

    public static long getDatabaseSize() {
        long size = 0;
        try {
            File dbFile = ApplicationLoader.applicationContext.getDatabasePath(AyuConstants.AYU_DATABASE);
            File shmCacheFile = new File(dbFile.getAbsolutePath() + "-shm");
            File walCacheFile = new File(dbFile.getAbsolutePath() + "-wal");
            if (dbFile.exists()) {
                size = dbFile.length();
            }
            if (shmCacheFile.exists()) {
                size += shmCacheFile.length();
            }
            if (walCacheFile.exists()) {
                size += walCacheFile.length();
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return size;
    }

    public static long getAttachmentsDirSize() {
        long size = 0;
        try {
            if (AyuMessagesController.attachmentsPath.exists()) {
                size = AyuUtils.getDirectorySize(AyuMessagesController.attachmentsPath);
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        return size;
    }

    /** Measures the database and the Saved Attachments folder, then runs {@code onLoaded} (may be null) on the UI thread. */
    public static void loadSizes(Runnable onLoaded) {
        Utilities.globalQueue.postRunnable(() -> {
            dbSize = getDatabaseSize();
            attachmentsSize = getAttachmentsDirSize();
            totalSize = dbSize + attachmentsSize;
            if (onLoaded != null) {
                AndroidUtilities.runOnUIThread(onLoaded, 500);
            }
        });
    }

    public static long getAyuDatabaseSize() {
        return getDatabaseSize();
    }

    /** True when {@code file} holds any table this fork can merge rows from. */
    public static boolean hasMergeableData(File file) {
        try (SQLiteDatabase imported = SQLiteDatabase.openDatabase(file.getAbsolutePath(), null, SQLiteDatabase.OPEN_READONLY)) {
            return hasTable(imported, "DeletedMessage") || hasTable(imported, "EditedMessage")
                    || hasTable(imported, "DeletedDialog") || hasTable(imported, "LastSeenEntity")
                    || hasTable(imported, "ContactChange");
        } catch (Exception e) {
            FileLog.e("hasMergeableData", e);
            return false;
        }
    }
}

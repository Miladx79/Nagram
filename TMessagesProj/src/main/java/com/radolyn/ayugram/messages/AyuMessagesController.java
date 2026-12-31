/*
 * This is the source code of AyuGram for Android.
 *
 * We do not and cannot prevent the use of our code,
 * but be respectful and credit the original author.
 *
 * Copyright @Radolyn, 2023
 */

package com.radolyn.ayugram.messages;

import org.telegram.tlgen.*;

import android.os.Environment;
import android.text.TextUtils;

import com.radolyn.ayugram.AyuConstants;
import com.radolyn.ayugram.AyuUtils;
import com.radolyn.ayugram.database.AyuData;
import com.radolyn.ayugram.database.dao.DeletedMessageDao;
import com.radolyn.ayugram.database.dao.EditedMessageDao;
import com.radolyn.ayugram.database.entities.DeletedMessage;
import com.radolyn.ayugram.database.entities.DeletedMessageFull;
import com.radolyn.ayugram.database.entities.DeletedMessageReaction;
import com.radolyn.ayugram.database.entities.EditedMessage;
import com.radolyn.ayugram.proprietary.AyuMessageUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

import tw.nekomimi.nekogram.utils.FileUtil;

public class AyuMessagesController {
    public static final String attachmentsSubfolder = "Saved Attachments";
    public static volatile File attachmentsPath = resolveConfiguredAttachmentsPath();

    public static File getDefaultAttachmentsPath() {
        return new File(new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), AyuConstants.APP_NAME), attachmentsSubfolder);
    }

    private static File resolveConfiguredAttachmentsPath() {
        String configuredPath = "";
        try {
            configuredPath = xyz.nextalone.nagram.NaConfig.INSTANCE.getAttachmentFolderPath().String();
        } catch (Exception ignored) {
        }
        if (TextUtils.isEmpty(configuredPath)) {
            return getDefaultAttachmentsPath();
        }
        return new File(configuredPath);
    }

    /** Folder picker (ported from Nagram XF): {@code path == null} goes back to Download/<app>/Saved Attachments. Existing files are not moved. */
    public static synchronized boolean setAttachmentFolderPath(File path) {
        File target = path == null ? getDefaultAttachmentsPath() : path;
        if (!target.exists() && !target.mkdirs()) {
            return false;
        }
        if (!target.isDirectory() || !target.canWrite()) {
            return false;
        }
        xyz.nextalone.nagram.NaConfig.INSTANCE.getAttachmentFolderPath().setConfigString(path == null ? "" : path.getAbsolutePath());
        attachmentsPath = resolveConfiguredAttachmentsPath();
        initializeAttachmentsFolder();
        return true;
    }
    private static AyuMessagesController instance;
    private EditedMessageDao editedMessageDao;
    private DeletedMessageDao deletedMessageDao;

    private AyuMessagesController() {
        initializeAttachmentsFolder();
        AyuSavePreferences.loadAllExclusions();

        refreshDaos();
    }

    public void refreshDaos() {
        editedMessageDao = AyuData.getEditedMessageDao();
        deletedMessageDao = AyuData.getDeletedMessageDao();
    }

    private <T> T withDaoRetry(String tag, Callable<T> callable) {
        try {
            return callable.call();
        } catch (Exception e) {
            FileLog.e(tag, e);
        }

        try {
            refreshDaos();
            return callable.call();
        } catch (Exception e) {
            FileLog.e(tag, e);
        }

        return null;
    }

    private static void initializeAttachmentsFolder() {
        try {
            File nomediaFile = new File(attachmentsPath, ".nomedia");
            if (attachmentsPath.exists() || attachmentsPath.mkdirs()) {
                AndroidUtilities.createEmptyFile(nomediaFile);
            }
            if (!nomediaFile.exists()) {
                File randomFile = new File(attachmentsPath, AyuUtils.generateRandomString(4));
                AndroidUtilities.createEmptyFile(randomFile);
                if (!randomFile.renameTo(nomediaFile)) {
                    if (!randomFile.delete()) {
                        randomFile.deleteOnExit();
                    }
                    FileLog.e("Failed to rename random .nomedia file to the correct name");
                } else {
                    FileLog.d("Created .nomedia file in attachments folder by renaming a random file");
                }
            } else {
                FileLog.d(".nomedia file already exists in attachments folder");
            }
        } catch (Exception e) {
            FileLog.e("initializeAttachmentsFolder", e);
        }
    }

    public static AyuMessagesController getInstance() {
        if (instance == null) {
            instance = new AyuMessagesController();
        }
        return instance;
    }

    public void onMessageEdited(AyuSavePreferences prefs, TLRPC.Message newMessage) {
        Utilities.globalQueue.postRunnable(() -> {
            try {
                onMessageEditedInner(prefs, newMessage, false);
            } catch (Exception e) {
                FileLog.e("onMessageEdited", e);
            }
        });
    }

    public void onMessageEditedForce(AyuSavePreferences prefs) {
        Utilities.globalQueue.postRunnable(() -> {
            try {
                onMessageEditedInner(prefs, prefs.getMessage(), true);
            } catch (Exception e) {
                FileLog.e("onMessageEditedForce", e);
            }
        });
    }

    private void onMessageEditedInner(AyuSavePreferences prefs, TLRPC.Message newMessage, boolean force) {
        var oldMessage = prefs.getMessage();
        // the saving rules cover edit history too (as in Nagram XF)
        if (!force && !com.radolyn.ayugram.AyuSaveExclusions.isSavingAllowedFor(prefs.getAccountId(), prefs.getDialogId(), prefs.getFromUserId())) {
            return;
        }

        boolean sameMedia = isSameMedia(newMessage, force, oldMessage);

        if (sameMedia && TextUtils.equals(oldMessage.message, newMessage.message)) {
            return;
        }

        var revision = new EditedMessage();
        AyuMessageUtils.map(prefs, revision);
        AyuMessageUtils.mapMedia(prefs, revision, !sameMedia);

        if (!sameMedia && !TextUtils.isEmpty(revision.mediaPath)) {
            var lastRevision = withDaoRetry(
                    "onMessageEditedInner#getLastRevision",
                    () -> editedMessageDao.getLastRevision(prefs.getUserId(), prefs.getDialogId(), prefs.getMessageId())
            );

            if (lastRevision != null && !TextUtils.equals(revision.mediaPath, lastRevision.mediaPath) && lastRevision.mediaPath != null && !lastRevision.mediaPath.contains(attachmentsSubfolder) && !lastRevision.mediaPath.startsWith(attachmentsPath.getAbsolutePath())) {
                // update previous revisions to reflect media change
                // like, there's no previous file, so replace it with one we copied before...
                withDaoRetry(
                        "onMessageEditedInner#updateAttachmentForRevisionsBetweenDates",
                        () -> {
                            editedMessageDao.updateAttachmentForRevisionsBetweenDates(prefs.getUserId(), prefs.getDialogId(), prefs.getMessageId(), lastRevision.mediaPath, revision.mediaPath);
                            return null;
                        }
                );
            }
        }

        withDaoRetry(
                "onMessageEditedInner#insert",
                () -> {
                    editedMessageDao.insert(revision);
                    return null;
                }
        );

        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(prefs.getAccountId()).postNotificationName(AyuConstants.MESSAGE_EDITED_NOTIFICATION, prefs.getDialogId(), prefs.getMessageId()));
    }

    private static boolean isSameMedia(TLRPC.Message newMessage, boolean force, TLRPC.Message oldMessage) {
        boolean sameMedia = oldMessage.media == newMessage.media ||
                (oldMessage.media != null && newMessage.media != null && oldMessage.media.getClass() == newMessage.media.getClass());
        if (oldMessage.media instanceof TLRPC.TL_messageMediaPhoto && newMessage.media instanceof TLRPC.TL_messageMediaPhoto && oldMessage.media.photo != null && newMessage.media.photo != null) {
            sameMedia = oldMessage.media.photo.id == newMessage.media.photo.id;
        } else if (oldMessage.media instanceof TLRPC.TL_messageMediaDocument && newMessage.media instanceof TLRPC.TL_messageMediaDocument && oldMessage.media.document != null && newMessage.media.document != null) {
            sameMedia = oldMessage.media.document.id == newMessage.media.document.id;
        }

        if (force) {
            sameMedia = false;
        }
        return sameMedia;
    }

    public void onMessageDeleted(AyuSavePreferences prefs) {
        onMessageDeleted(prefs, true);
    }

    public void onMessageDeleted(AyuSavePreferences prefs, boolean useQueue) {
        if (prefs.getMessage() == null) {
            return;
        }
        try {
            if (useQueue) {
                Utilities.globalQueue.postRunnable(() -> onMessageDeletedInner(prefs));
            } else {
                onMessageDeletedInner(prefs);
            }
        } catch (Exception e) {
            FileLog.e("onMessageDeleted", e);
        }
    }

    private void onMessageDeletedInner(AyuSavePreferences prefs) {
        if (!AyuSavePreferences.saveDeletedMessageFor(prefs.getAccountId(), prefs.getDialogId(), prefs.getFromUserId())) {
            return;
        }

        Boolean exists = withDaoRetry(
                "onMessageDeletedInner#exists",
                () -> deletedMessageDao.exists(prefs.getUserId(), prefs.getDialogId(), prefs.getTopicId(), prefs.getMessageId())
        );

        if (exists == null || exists) {
            return;
        }

        var deletedMessage = new DeletedMessage();
        deletedMessage.userId = prefs.getUserId();
        deletedMessage.dialogId = prefs.getDialogId();
        deletedMessage.messageId = prefs.getMessageId();
        deletedMessage.entityCreateDate = prefs.getRequestCatchTime();

        var msg = prefs.getMessage();

        FileLog.d("saving message " + prefs.getMessageId() + " for " + prefs.getDialogId() + " with topic " + prefs.getTopicId());

        AyuMessageUtils.map(prefs, deletedMessage);
        AyuMessageUtils.mapMedia(prefs, deletedMessage, true);
        if (prefs.isRescued()) {
            deletedMessage.ayuFlags |= DeletedMessage.AYU_FLAG_RESCUED;
        }

        Long fakeMsgId = withDaoRetry(
                "onMessageDeletedInner#insert",
                () -> deletedMessageDao.insert(deletedMessage)
        );

        if (fakeMsgId == null) {
            return;
        }

        if (msg != null && msg.reactions != null) {
            processDeletedReactions(fakeMsgId, msg.reactions);
        }

        // Nagram X Turbo: "Download deleted media immediately" (off by default, non-blocking)
        AyuEagerMediaDownloader.onDeletedMessageSaved(prefs, deletedMessage);
    }

    private void processDeletedReactions(long fakeMessageId, TLGen_MessageReactions reactions) {
        for (var reaction : reactions.results) {
            if (reaction.reaction instanceof TLRPC.TL_reactionEmpty) {
                continue;
            }

            var deletedReaction = new DeletedMessageReaction();
            deletedReaction.deletedMessageId = fakeMessageId;
            deletedReaction.count = reaction.count;
            deletedReaction.selfSelected = reaction.chosen;

            if (reaction.reaction instanceof TLRPC.TL_reactionEmoji) {
                deletedReaction.emoticon = ((TLRPC.TL_reactionEmoji) reaction.reaction).emoticon;
            } else if (reaction.reaction instanceof TLRPC.TL_reactionCustomEmoji) {
                deletedReaction.documentId = ((TLRPC.TL_reactionCustomEmoji) reaction.reaction).document_id;
                deletedReaction.isCustom = true;
            } else {
                continue;
            }

            withDaoRetry(
                    "processDeletedReactions#insertReaction",
                    () -> {
                        deletedMessageDao.insertReaction(deletedReaction);
                        return null;
                    }
            );
        }
    }

    public boolean hasAnyRevisions(long userId, long dialogId, int messageId) {
        return editedMessageDao.hasAnyRevisions(userId, dialogId, messageId);
    }

    public List<EditedMessage> getRevisions(long userId, long dialogId, int messageId) {
        return editedMessageDao.getAllRevisions(userId, dialogId, messageId);
    }

    public DeletedMessageFull getMessage(long userId, long dialogId, int messageId) {
        return deletedMessageDao.getMessage(userId, dialogId, messageId);
    }

    public String getMediaPath(long userId, long dialogId, int messageId) {
        return deletedMessageDao.getMediaPath(userId, dialogId, messageId);
    }

    // Nagram XF: in-chat search over saved deleted messages
    public List<DeletedMessageFull> searchByText(long userId, long dialogId, String query, int beforeId, int limit) {
        if (TextUtils.isEmpty(query)) {
            return new ArrayList<>();
        }
        return deletedMessageDao.searchByText(userId, dialogId, escapeSearchQuery(query), beforeId, limit);
    }

    /** Topic search: other topics of the same chat must not show up. */
    public List<DeletedMessageFull> searchByTextTopic(long userId, long dialogId, long topicId, String query, int beforeId, int limit) {
        if (TextUtils.isEmpty(query)) {
            return new ArrayList<>();
        }
        return deletedMessageDao.searchByTextTopic(userId, dialogId, topicId, escapeSearchQuery(query), beforeId, limit);
    }

    /** Saved deleted messages of one sender in a chat (topic 0 = whole chat); empty query = all of them. */
    public List<DeletedMessageFull> searchBySender(long userId, long dialogId, long topicId, long fromId, String query, int beforeId, int limit) {
        return deletedMessageDao.searchBySender(userId, dialogId, topicId, fromId, escapeSearchQuery(query), beforeId, limit);
    }

    /** Number of saved deleted messages the matching search returns over all pages. */
    public int countSearch(long userId, long dialogId, long topicId, long fromId, String query) {
        if (fromId != 0) {
            return deletedMessageDao.countBySender(userId, dialogId, topicId, fromId, escapeSearchQuery(query));
        }
        if (TextUtils.isEmpty(query)) {
            return 0;
        }
        return topicId != 0
                ? deletedMessageDao.countByTextTopic(userId, dialogId, topicId, escapeSearchQuery(query))
                : deletedMessageDao.countByText(userId, dialogId, escapeSearchQuery(query));
    }

    private static String escapeSearchQuery(String query) {
        return query == null ? "" : query.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    public List<DeletedMessageFull> getMessages(long userId, long dialogId, long startId, long endId, int limit) {
        return deletedMessageDao.getMessages(userId, dialogId, startId, endId, limit);
    }

    public List<DeletedMessageFull> getTopicMessages(long userId, long dialogId, long topicId, long startId, long endId, int limit) {
        return deletedMessageDao.getTopicMessages(userId, dialogId, topicId, startId, endId, limit);
    }

    public List<DeletedMessageFull> getThreadMessages(long userId, long dialogId, long threadMessageId, long startId, long endId, int limit) {
        return deletedMessageDao.getThreadMessages(userId, dialogId, threadMessageId, startId, endId, limit);
    }

    public List<DeletedMessageFull> getMessagesGroupedIn(long userId, long dialogId, List<Long> groupedIds) {
        if (groupedIds == null || groupedIds.isEmpty()) {
            return new ArrayList<>();
        }
        return deletedMessageDao.getMessagesGroupedIn(userId, dialogId, groupedIds);
    }

    public List<Integer> getExistingMessageIds(long userId, long dialogId, List<Integer> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return new ArrayList<>();
        }
        return deletedMessageDao.getExistingMessageIds(userId, dialogId, messageIds);
    }

    public List<DeletedMessageFull> getMessagesByIds(long userId, long dialogId, List<Integer> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return new ArrayList<>();
        }
        return deletedMessageDao.getMessagesByIds(userId, dialogId, messageIds);
    }

    public void delete(long userId, long dialogId, int messageId) {
        var msg = getMessage(userId, dialogId, messageId);
        if (msg == null) {
            return;
        }

        deletedMessageDao.delete(userId, dialogId, messageId);

        if (!TextUtils.isEmpty(msg.message.mediaPath)) {
            var p = new File(msg.message.mediaPath);
            try {
                if (p.exists() && !p.delete()) {
                    p.deleteOnExit();
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
    }

    public void deleteMessages(long userId, long dialogId, List<Integer> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return;
        }

        deletedMessageDao.deleteMessages(userId, dialogId, messageIds);
        editedMessageDao.deleteByDialogIdAndMessageIds(dialogId, messageIds);

        for (int messageId : messageIds) {
            var msg = getMessage(userId, dialogId, messageId);
            if (msg == null) {
                continue;
            }

            if (!TextUtils.isEmpty(msg.message.mediaPath)) {
                var p = new File(msg.message.mediaPath);
                try {
                    if (p.exists() && !p.delete()) {
                        p.deleteOnExit();
                    }
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        }
    }

    public void deleteRevision(long fakeId) {
        String mediaPath = editedMessageDao.getMediaPathByFakeId(fakeId);
        int deleted = editedMessageDao.deleteByFakeId(fakeId);
        if (deleted == 0) {
            return;
        }
        if (!TextUtils.isEmpty(mediaPath)) {
            File p = new File(mediaPath);
            try {
                if (p.exists() && !p.delete()) {
                    p.deleteOnExit();
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
    }

    public void deleteCurrent(long dialogId, long mergeDialogId, Runnable callback) {
        List<DeletedMessageFull> messages = deletedMessageDao.getMessagesByDialog(dialogId);

        if (mergeDialogId != 0) {
            List<DeletedMessageFull> mergeMessages = deletedMessageDao.getMessagesByDialog(mergeDialogId);
            messages.addAll(mergeMessages);
        }

        // Delete messages and their edit history from database
        deletedMessageDao.delete(dialogId);
        editedMessageDao.delete(dialogId);

        if (mergeDialogId != 0) {
            deletedMessageDao.delete(mergeDialogId);
            editedMessageDao.delete(mergeDialogId);
        }

        // Clean up media files
        for (DeletedMessageFull msg : messages) {
            if (msg.message.mediaPath != null && !msg.message.mediaPath.isEmpty()) {
                File mediaFile = new File(msg.message.mediaPath);
                try {
                    if (mediaFile.exists() && !mediaFile.delete()) {
                        mediaFile.deleteOnExit();
                    }
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        }

        if (callback != null) {
            callback.run();
        }
    }

    public boolean isAyuDeletedMessageId(long userId, long dialogId, int messageId) {
        if (userId == 0 || dialogId == 0 || messageId == 0) {
            return false;
        }
        return AyuMessagesController.getInstance().getMessage(userId, dialogId, messageId) != null;
    }

    public int getDeletedCount(long userId, long dialogId) {
        return deletedMessageDao.countByDialog(userId, dialogId);
    }

    public List<DeletedMessageFull> getLatestMessages(long userId, long dialogId, int limit) {
        return deletedMessageDao.getLatestMessages(userId, dialogId, limit);
    }

    public List<DeletedMessageFull> getOlderMessagesBefore(long userId, long dialogId, int before, int limit) {
        return deletedMessageDao.getOlderMessagesBefore(userId, dialogId, before, limit);
    }

    public void updateMediaPath(long userId, long dialogId, int messageId, String newPath) {
        deletedMessageDao.updateMediaPathIfEmpty(userId, dialogId, messageId, newPath);
    }

    // --- anti-delete limits (ported from Nagram XF)
    /** Nagram XF folder cap presets: 300 MB, 1 GB, 2 GB, 5 GB, 16 GB, no limit (index 5). */
    public static final long[] ATTACHMENT_SIZE_LIMIT_PRESETS = new long[]{
            300L * 1024L * 1024L,
            1024L * 1024L * 1024L,
            2L * 1024L * 1024L * 1024L,
            5L * 1024L * 1024L * 1024L,
            16L * 1024L * 1024L * 1024L,
            Long.MAX_VALUE
    };
    public static final int ATTACHMENT_SIZE_LIMIT_UNLIMITED = 5;
    /** A media size limit at the top of the slider (2000 MB) keeps files of any size. */
    public static final long MEDIA_SIZE_NO_LIMIT = org.telegram.messenger.FileLoader.DEFAULT_MAX_FILE_SIZE;

    // the fork's settings before the AyuMoments page: index presets, 0 = no limit
    private static final long[] LEGACY_MEDIA_SIZE_LIMITS = new long[]{
            0L,
            1L * 1024L * 1024L,
            5L * 1024L * 1024L,
            10L * 1024L * 1024L,
            20L * 1024L * 1024L,
            50L * 1024L * 1024L,
            100L * 1024L * 1024L,
            500L * 1024L * 1024L,
            1024L * 1024L * 1024L
    };
    private static final String LIMITS_MIGRATED_KEY = "AyuMomentsLimitsMigrated";

    /**
     * One-time move from the old preset settings to Nagram XF's (media limits in bytes, folder cap
     * presets). People who used the app before keep what they had, so "no limit" stays no limit
     * instead of becoming XF's 5 GB folder cap and 64/16 MB media limits; a fresh install gets
     * XF's defaults. Called at start-up, before anyone signs in on a fresh install.
     */
    public static void migrateLimitSettings() {
        try {
            android.content.SharedPreferences prefs = xyz.nextalone.nagram.NaConfig.INSTANCE.getPreferences();
            if (prefs.getBoolean(LIMITS_MIGRATED_KEY, false)) {
                return;
            }
            boolean existingUser = false;
            for (int a : org.telegram.messenger.SharedConfig.activeAccounts) {
                org.telegram.messenger.UserConfig userConfig = org.telegram.messenger.UserConfig.getInstance(a);
                userConfig.loadConfig();
                if (userConfig.isClientActivated()) {
                    existingUser = true;
                    break;
                }
            }
            xyz.nextalone.nagram.NaConfig cfg = xyz.nextalone.nagram.NaConfig.INSTANCE;
            String wifiKey = cfg.getSaveMediaOnWiFiLimit().getKey();
            String cellKey = cfg.getSaveMediaOnCellularDataLimit().getKey();
            String folderKey = cfg.getAttachmentFolderSizeLimit().getKey();
            if (prefs.contains(wifiKey) || existingUser) {
                cfg.getSaveMediaOnWiFiLimitBytes().setConfigLong(legacyMediaLimit(prefs.getInt(wifiKey, 0)));
            }
            if (prefs.contains(cellKey) || existingUser) {
                cfg.getSaveMediaOnCellularDataLimitBytes().setConfigLong(legacyMediaLimit(prefs.getInt(cellKey, 0)));
            }
            if (prefs.contains(folderKey) || existingUser) {
                int old = prefs.getInt(folderKey, 0);
                // old: 0 none, 1 300 MB, 2 1 GB, 3 2 GB, 4 5 GB, 5 16 GB -> XF: 0 300 MB ... 4 16 GB, 5 none
                int preset = old <= 0 || old > 5 ? ATTACHMENT_SIZE_LIMIT_UNLIMITED : old - 1;
                cfg.getAttachmentFolderSizeLimitPreset().setConfigInt(preset);
            }
            prefs.edit().putBoolean(LIMITS_MIGRATED_KEY, true).apply();
        } catch (Exception e) {
            FileLog.e("migrateLimitSettings", e);
        }
    }

    private static final String MEDIA_LIMITS_10_25_KEY = "SaveMediaLimitsDefault10x25";
    public static final long DEFAULT_MEDIA_LIMIT_CELLULAR = 10L * 1024L * 1024L;
    public static final long DEFAULT_MEDIA_LIMIT_WIFI = 25L * 1024L * 1024L;

    /**
     * Save Media defaults are 10 MB (mobile data) / 25 MB (Wi-Fi). Earlier builds used XF's 16 / 64 MB
     * on fresh installs and wrote "no limit" (the slider's maximum, ~2 GB) for existing users during
     * {@link #migrateLimitSettings()}. Values that are still one of those old defaults move to the new
     * ones once; anything else was picked on the slider and is kept. Run after migrateLimitSettings.
     */
    public static void migrateMediaLimitDefaults() {
        try {
            android.content.SharedPreferences prefs = xyz.nextalone.nagram.NaConfig.INSTANCE.getPreferences();
            if (prefs.getBoolean(MEDIA_LIMITS_10_25_KEY, false)) {
                return;
            }
            xyz.nextalone.nagram.NaConfig cfg = xyz.nextalone.nagram.NaConfig.INSTANCE;
            migrateMediaLimit(prefs, cfg.getSaveMediaOnCellularDataLimitBytes(), 16L * 1024L * 1024L, DEFAULT_MEDIA_LIMIT_CELLULAR);
            migrateMediaLimit(prefs, cfg.getSaveMediaOnWiFiLimitBytes(), 64L * 1024L * 1024L, DEFAULT_MEDIA_LIMIT_WIFI);
            prefs.edit().putBoolean(MEDIA_LIMITS_10_25_KEY, true).apply();
        } catch (Exception e) {
            FileLog.e("migrateMediaLimitDefaults", e);
        }
    }

    private static void migrateMediaLimit(android.content.SharedPreferences prefs, tw.nekomimi.nekogram.config.ConfigItem item, long oldDefault, long newDefault) {
        String key = item.getKey();
        if (!prefs.contains(key)) {
            return; // never stored: the new ConfigItem default applies by itself
        }
        long current = prefs.getLong(key, newDefault);
        if (current == oldDefault || current <= 0 || current >= MEDIA_SIZE_NO_LIMIT) {
            item.setConfigLong(newDefault);
        }
    }

    private static long legacyMediaLimit(int index) {
        if (index <= 0 || index >= LEGACY_MEDIA_SIZE_LIMITS.length) {
            return MEDIA_SIZE_NO_LIMIT;
        }
        return LEGACY_MEDIA_SIZE_LIMITS[index];
    }

    public static int clampAttachmentSizeLimitPreset(int preset) {
        return Math.max(0, Math.min(preset, ATTACHMENT_SIZE_LIMIT_PRESETS.length - 1));
    }

    public static long getConfiguredAttachmentSizeLimit() {
        int value = xyz.nextalone.nagram.NaConfig.INSTANCE.getAttachmentFolderSizeLimitPreset().Int();
        int preset = clampAttachmentSizeLimitPreset(value);
        if (preset != value) {
            xyz.nextalone.nagram.NaConfig.INSTANCE.getAttachmentFolderSizeLimitPreset().setConfigInt(preset);
        }
        return ATTACHMENT_SIZE_LIMIT_PRESETS[preset];
    }

    /** Largest file (bytes) kept for a deleted message on the current network, 0 = no limit. */
    public static long getMediaSizeLimit() {
        boolean wifi;
        try {
            wifi = org.telegram.messenger.ApplicationLoader.isConnectedToWiFi();
        } catch (Exception e) {
            wifi = false;
        }
        Long limit = wifi
                ? xyz.nextalone.nagram.NaConfig.INSTANCE.getSaveMediaOnWiFiLimitBytes().Long()
                : xyz.nextalone.nagram.NaConfig.INSTANCE.getSaveMediaOnCellularDataLimitBytes().Long();
        if (limit == null || limit <= 0 || limit >= MEDIA_SIZE_NO_LIMIT) {
            return 0L;
        }
        return limit;
    }

    public static boolean exceedsMediaSizeLimit(long size) {
        long limit = getMediaSizeLimit();
        return limit > 0 && size > limit;
    }

    /** Saved Attachments folder cap in bytes, 0 = no limit. */
    public static long getAttachmentFolderLimit() {
        long limit = getConfiguredAttachmentSizeLimit();
        return limit == Long.MAX_VALUE ? 0L : limit;
    }

    public static synchronized void syncAttachmentsPathWithConfig() {
        attachmentsPath = resolveConfiguredAttachmentsPath();
    }

    public static void trimAttachmentsFolderAsync() {
        Utilities.globalQueue.postRunnable(() -> trimAttachmentsFolderToLimit(null));
    }

    public static long trimAttachmentsFolderToLimit() {
        return trimAttachmentsFolderToLimit(null);
    }

    /** Removes the oldest saved attachments until the folder fits the limit; the text of the messages stays. */
    public static synchronized long trimAttachmentsFolderToLimit(File keepFile) {
        try {
            long limit = getAttachmentFolderLimit();
            if (limit <= 0) {
                return 0L;
            }
            File[] files = attachmentsPath.listFiles(file -> file != null && file.isFile() && !".nomedia".equals(file.getName()));
            if (files == null || files.length == 0) {
                return 0L;
            }
            java.util.Arrays.sort(files, java.util.Comparator.comparingLong(File::lastModified));
            long currentSize = 0L;
            for (File file : files) {
                currentSize += Math.max(0L, file.length());
            }
            String keepPath = keepFile == null ? null : keepFile.getAbsolutePath();
            long deleted = 0L;
            for (File file : files) {
                if (currentSize <= limit) {
                    break;
                }
                if (keepPath != null && keepPath.equals(file.getAbsolutePath())) {
                    continue;
                }
                long length = Math.max(0L, file.length());
                if (file.delete()) {
                    currentSize -= length;
                    deleted += length;
                    try {
                        AyuData.getDeletedMessageDao().clearMediaPath(file.getAbsolutePath());
                        AyuData.getEditedMessageDao().clearMediaPath(file.getAbsolutePath());
                    } catch (Exception e) {
                        FileLog.e("trimAttachments clear refs", e);
                    }
                }
            }
            return deleted;
        } catch (Exception e) {
            FileLog.e("trimAttachmentsFolderToLimit", e);
            return 0L;
        }
    }

    /** Selective clear: only the Saved Attachments folder. */
    public static void clearAttachments() {
        FileUtil.deleteDirectory(attachmentsPath);
        initializeAttachmentsFolder();
    }

    /** Selective clear: only the anti-delete database (deleted messages, edits, deleted chats, last seen). */
    public static void clearDatabase() {
        AyuData.clean();
        AyuData.create();
        if (instance != null) {
            instance.refreshDaos();
        }
        instance = null;
    }

    public void clean() {
        AyuData.clean();
        AyuData.create();

        refreshDaos();

        cleanAttachmentsFolder();

        // force to recreate a database to avoid crash
        instance = null;
    }

    private void cleanAttachmentsFolder() {
        FileUtil.deleteDirectory(attachmentsPath);
        initializeAttachmentsFolder();
    }
}

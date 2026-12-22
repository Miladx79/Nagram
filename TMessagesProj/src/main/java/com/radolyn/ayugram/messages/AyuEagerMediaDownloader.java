package com.radolyn.ayugram.messages;

import android.text.TextUtils;

import com.radolyn.ayugram.AyuConstants;
import com.radolyn.ayugram.database.entities.AyuMessageBase;
import com.radolyn.ayugram.proprietary.AyuMessageUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.DownloadController;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.StatsController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

import xyz.nextalone.nagram.NaConfig;

/**
 * "Download deleted media immediately" (Nagram X Turbo 0b4bfdac, eager part only, adapted).
 * <p>
 * Without it a deleted message keeps its media only when the file was already downloaded, or once the
 * user scrolls to the kept message and it loads (existing lazy path, DELETED_MEDIA_LOADED_NOTIFICATION).
 * With it, right after the deleted message is stored with metadata only, its photo or file is queued
 * for download; when it arrives it is moved into Saved Attachments and the stored message gets its path.
 * <p>
 * Unlike Turbo this never blocks a thread waiting for the download: the files are requested on the UI
 * thread and finished from fileLoaded/fileLoadFailed. Limits: Save Media size limit of the current
 * network, nothing while roaming or when Telegram auto-download is off for the network, at most
 * {@link AyuEagerMediaPolicy#MAX_ACTIVE} at once and {@link AyuEagerMediaPolicy#MAX_QUEUED} waiting.
 */
public final class AyuEagerMediaDownloader implements NotificationCenter.NotificationCenterDelegate {

    private static final long STALE_MS = 10 * 60 * 1000L;
    private static final AyuEagerMediaDownloader[] INSTANCES = new AyuEagerMediaDownloader[UserConfig.MAX_ACCOUNT_COUNT];

    private static final class Job {
        final String key;
        final TLRPC.Message message;
        final TLRPC.Document document;
        final ImageLocation photoLocation;
        final long userId;
        final long dialogId;
        final int messageId;
        long startedAt;

        Job(String key, TLRPC.Message message, TLRPC.Document document, ImageLocation photoLocation, long userId, long dialogId, int messageId) {
            this.key = key;
            this.message = message;
            this.document = document;
            this.photoLocation = photoLocation;
            this.userId = userId;
            this.dialogId = dialogId;
            this.messageId = messageId;
        }
    }

    private final int currentAccount;
    // UI thread only
    private final ArrayDeque<Job> queued = new ArrayDeque<>();
    private final HashMap<String, Job> active = new HashMap<>();
    private boolean observing;

    private AyuEagerMediaDownloader(int account) {
        currentAccount = account;
    }

    private static synchronized AyuEagerMediaDownloader getInstance(int account) {
        if (account < 0 || account >= INSTANCES.length) {
            return null;
        }
        if (INSTANCES[account] == null) {
            INSTANCES[account] = new AyuEagerMediaDownloader(account);
        }
        return INSTANCES[account];
    }

    /**
     * Called after a deleted message was stored. Does nothing unless the switch is on and the stored
     * message has a photo/file whose media could not be kept because it was never downloaded.
     */
    public static void onDeletedMessageSaved(AyuSavePreferences prefs, AyuMessageBase saved) {
        try {
            if (!NaConfig.INSTANCE.getEnableSaveDeletedMediaEagerDownload().Bool() || prefs == null || saved == null) {
                return;
            }
            if (!TextUtils.isEmpty(saved.mediaPath)) {
                return; // already kept from the local copy
            }
            // documentType is only set when Save Media and its chat category allow media for this chat
            if (saved.documentType != AyuConstants.DOCUMENT_TYPE_PHOTO && saved.documentType != AyuConstants.DOCUMENT_TYPE_FILE) {
                return;
            }
            TLRPC.Message message = prefs.getMessage();
            if (message == null || message.media == null || message.media.ttl_seconds != 0 || DialogObject.isEncryptedDialog(prefs.getDialogId())) {
                return; // one-time / secret media have their own handling
            }
            AyuEagerMediaDownloader downloader = getInstance(prefs.getAccountId());
            if (downloader == null) {
                return;
            }
            Job job = downloader.createJob(message, saved);
            if (job == null) {
                return;
            }
            AndroidUtilities.runOnUIThread(() -> downloader.enqueue(job));
        } catch (Throwable e) {
            FileLog.e("AyuEagerMediaDownloader", e);
        }
    }

    private Job createJob(TLRPC.Message message, AyuMessageBase saved) {
        TLRPC.MessageMedia media = message.media;
        String key;
        long size;
        TLRPC.Document document = null;
        ImageLocation photoLocation = null;
        if (media.document != null && !(media.document instanceof TLRPC.TL_documentEmpty)) {
            document = media.document;
            key = FileLoader.getAttachFileName(document);
            size = document.size;
        } else if (media instanceof TLRPC.TL_messageMediaPhoto && media.photo != null && !(media.photo instanceof TLRPC.TL_photoEmpty)) {
            // the same size FileLoader.getPathToAttach(photo) and the chat bubble use
            TLRPC.PhotoSize photoSize = FileLoader.getClosestPhotoSizeWithSize(media.photo.sizes, AndroidUtilities.getPhotoSize(true));
            if (photoSize == null || photoSize instanceof TLRPC.TL_photoStrippedSize || photoSize instanceof TLRPC.TL_photoPathSize) {
                return null;
            }
            photoLocation = ImageLocation.getForPhoto(photoSize, media.photo);
            key = FileLoader.getAttachFileName(photoSize);
            size = photoSize.size;
        } else {
            return null;
        }
        if (TextUtils.isEmpty(key) || photoLocation == null && document == null) {
            return null;
        }
        if (!isAllowedNow(size)) {
            FileLog.d("AyuEagerMediaDownloader: skipped " + key + " (" + size + " bytes) on this network");
            return null;
        }
        return new Job(key, message, document, photoLocation, saved.userId, saved.dialogId, saved.messageId);
    }

    private boolean isAllowedNow(long size) {
        boolean roaming;
        boolean unmeteredWifi;
        try {
            roaming = ApplicationLoader.isRoaming();
            unmeteredWifi = ApplicationLoader.getAutodownloadNetworkType() == StatsController.TYPE_WIFI;
        } catch (Throwable e) {
            roaming = false;
            unmeteredWifi = false;
        }
        boolean autoDownloadOff = DownloadController.getInstance(currentAccount).getCurrentDownloadMask() == 0;
        Long wifi = NaConfig.INSTANCE.getSaveMediaOnWiFiLimitBytes().Long();
        Long mobile = NaConfig.INSTANCE.getSaveMediaOnCellularDataLimitBytes().Long();
        long limit = AyuEagerMediaPolicy.sizeLimit(unmeteredWifi, wifi == null ? 0 : wifi, mobile == null ? 0 : mobile, AyuMessagesController.MEDIA_SIZE_NO_LIMIT);
        return AyuEagerMediaPolicy.allowed(roaming, autoDownloadOff, size, limit);
    }

    // --- UI thread from here on

    private void enqueue(Job job) {
        dropStale();
        if (active.containsKey(job.key)) {
            return;
        }
        for (Job q : queued) {
            if (q.key.equals(job.key)) {
                return;
            }
        }
        if (queued.size() >= AyuEagerMediaPolicy.MAX_QUEUED) {
            FileLog.d("AyuEagerMediaDownloader: queue full, keeping metadata only for " + job.key);
            return;
        }
        queued.add(job);
        startNext();
    }

    private void startNext() {
        while (active.size() < AyuEagerMediaPolicy.MAX_ACTIVE && !queued.isEmpty()) {
            Job job = queued.poll();
            FileLoader fileLoader = FileLoader.getInstance(currentAccount);
            TLObject attach = job.document != null ? job.document : job.photoLocation.photoSize;
            File existing = fileLoader.getPathToAttach(attach);
            if (existing == null || !existing.isFile()) {
                existing = fileLoader.getPathToAttach(attach, true);
            }
            if (existing != null && existing.isFile() && existing.length() > 0) {
                finish(job, existing);
                continue;
            }
            setObserving(true);
            job.startedAt = System.currentTimeMillis();
            active.put(job.key, job);
            try {
                // parent is the raw message (not a MessageObject), so ImageLoader does not also post DELETED_MEDIA_LOADED
                if (job.document != null) {
                    fileLoader.loadFile(job.document, job.message, FileLoader.PRIORITY_NORMAL, 0);
                } else {
                    fileLoader.loadFile(job.photoLocation, job.message, "jpg", FileLoader.PRIORITY_NORMAL, 0);
                }
            } catch (Throwable e) {
                FileLog.e("AyuEagerMediaDownloader", e);
                active.remove(job.key);
            }
        }
        if (active.isEmpty() && queued.isEmpty()) {
            setObserving(false);
        }
    }

    private void dropStale() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<String, Job>> it = active.entrySet().iterator();
        while (it.hasNext()) {
            if (now - it.next().getValue().startedAt > STALE_MS) {
                it.remove();
            }
        }
    }

    private void setObserving(boolean value) {
        if (observing == value) {
            return;
        }
        observing = value;
        NotificationCenter nc = NotificationCenter.getInstance(currentAccount);
        if (value) {
            nc.addObserver(this, NotificationCenter.fileLoaded);
            nc.addObserver(this, NotificationCenter.fileLoadFailed);
        } else {
            nc.removeObserver(this, NotificationCenter.fileLoaded);
            nc.removeObserver(this, NotificationCenter.fileLoadFailed);
        }
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (account != currentAccount || args == null || args.length == 0 || !(args[0] instanceof String) || active.isEmpty()) {
            return;
        }
        String loadedKey = (String) args[0];
        Job job = null;
        for (Job j : active.values()) {
            if (AyuEagerMediaPolicy.keyMatches(j.key, loadedKey)) {
                job = j;
                break;
            }
        }
        if (job == null) {
            return;
        }
        active.remove(job.key);
        if (id == NotificationCenter.fileLoaded && args.length > 1 && args[1] instanceof File) {
            finish(job, (File) args[1]);
        } else {
            FileLog.d("AyuEagerMediaDownloader: download failed for " + job.key);
        }
        startNext();
    }

    private void finish(Job job, File file) {
        Utilities.globalQueue.postRunnable(() -> {
            try {
                File kept = AyuMessageUtils.saveDownloadedMedia(file);
                if (kept != null && kept.isFile()) {
                    AyuMessagesController.getInstance().updateMediaPath(job.userId, job.dialogId, job.messageId, kept.getAbsolutePath());
                }
            } catch (Throwable e) {
                FileLog.e("AyuEagerMediaDownloader", e);
            }
        });
    }
}

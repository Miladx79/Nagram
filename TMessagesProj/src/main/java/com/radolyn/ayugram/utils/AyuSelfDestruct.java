package com.radolyn.ayugram.utils;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;
import android.webkit.MimeTypeMap;

import androidx.core.content.FileProvider;

import com.radolyn.ayugram.proprietary.AyuMessageUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;

import xyz.nextalone.nagram.NaConfig;

/**
 * Self-destructing and one-time media, based on SelfDestructHelper / ChatHelper.
 *
 * <p>In this fork everything stays behind the AyuGram "Save deleted messages" switch (the old
 * AyuGram behaviour kept all of it whenever that switch was on); the toggles below
 * narrow it down per kind.
 */
public final class AyuSelfDestruct {

    private static boolean forceViewed;

    private AyuSelfDestruct() {
    }

    private static boolean saveDeletedEnabled() {
        return NaConfig.INSTANCE.getEnableSaveDeletedMessages().Bool();
    }

    /** shouldPreserveMedia: secret chats use "Keep secret media", other chats "Keep view-once media". */
    public static boolean shouldPreserveMedia(long dialogId) {
        if (!saveDeletedEnabled()) {
            return false;
        }
        if (DialogObject.isEncryptedDialog(dialogId)) {
            return NaConfig.INSTANCE.getKeepSecretMedia().Bool();
        }
        return NaConfig.INSTANCE.getKeepViewOnceMedia().Bool();
    }

    /** opening one-time media does not tell the sender unless the user marks it as viewed. */
    public static boolean shouldSkipViewed(long dialogId) {
        return !forceViewed && NaConfig.INSTANCE.getOneTimePeek().Bool() && shouldPreserveMedia(dialogId);
    }

    public static boolean shouldSkipViewed(MessageObject message) {
        if (message == null || message.isOutOwner() || message.messageOwner == null) {
            return false;
        }
        TLRPC.MessageMedia media = message.messageOwner.media;
        if (media == null || media.ttl_seconds == 0) {
            return false;
        }
        return shouldSkipViewed(message.getDialogId());
    }

    /** shouldBypassOneTimeGate: "Show as a regular photo". */
    public static boolean shouldBypassOneTimeGate(long dialogId) {
        return shouldPreserveMedia(dialogId) && NaConfig.INSTANCE.getViewOnceShowNormal().Bool();
    }

    /** Stock reports the read from SecretMediaViewer only; the regular viewer has to report it on open. */
    public static boolean shouldReportOneTimeRead(long dialogId, MessageObject message) {
        if (message == null || message.isOutOwner() || !message.isSecretMedia()) {
            return false;
        }
        return shouldBypassOneTimeGate(dialogId) && !shouldSkipViewed(dialogId) && !message.isVideo();
    }

    public static boolean shouldAutoSaveOneTime(long dialogId, MessageObject message) {
        return message != null && !message.isOutOwner() && message.isSecretMedia()
                && NaConfig.INSTANCE.getAutoSaveOneTime().Bool() && shouldPreserveMedia(dialogId);
    }

    /**
     * Timer deletions (checkDeletingTask): whether the message goes to the deleted archive.
     * shouldPreserveMessage: secret chats "Keep self-destructing text", other chats
     * "Keep timed messages" for auto-delete timers; opened timed media uses "Keep view-once media".
     */
    public static boolean shouldPreserveTimed(long dialogId, TLRPC.Message message) {
        if (message == null) {
            return false;
        }
        if (DialogObject.isEncryptedDialog(dialogId)) {
            return NaConfig.INSTANCE.getKeepSelfDestructText().Bool();
        }
        if (message.ttl_period != 0) {
            return NaConfig.INSTANCE.getKeepTimedMessages().Bool();
        }
        return NaConfig.INSTANCE.getKeepViewOnceMedia().Bool();
    }

    /** "Mark as viewed": tells the sender, keeps the media here. */
    public static void markViewed(MessageObject message) {
        if (message == null) {
            return;
        }
        // photo/video views are read receipts; voice notes keep the "played" gate
        if (!message.isVoiceOnce() && !message.isRoundOnce()) {
            AyuState.setAllowReadPacket(true, 1);
            AyuState.forceNextRead();
        }
        forceViewed = true;
        try {
            MessagesController.getInstance(message.currentAccount).markMessageContentAsRead(message);
        } finally {
            forceViewed = false;
            AyuState.cancelForceNextRead();
        }
    }

    // ---------------------------------------------------------------- files

    /**
     * The plain (decrypted) file of a one-time message, or null. Same lookup as the
     * "Save to gallery" item of view-once media (attach path, Telegram path, .enc copy decrypted
     * into Saved Attachments). Call off the UI thread.
     */
    public static File resolveFile(int account, MessageObject message) {
        if (message == null || message.messageOwner == null) {
            return null;
        }
        try {
            File file = null;
            if (!TextUtils.isEmpty(message.messageOwner.attachPath)) {
                file = new File(message.messageOwner.attachPath);
                if (!file.exists() || file.length() == 0) {
                    file = null;
                }
            }
            TLRPC.Document document = message.getDocument();
            if (file == null && document != null) {
                File path = FileLoader.getInstance(account).getPathToAttach(document);
                file = existing(path);
                if (file == null) {
                    file = decrypted(path, message);
                }
                if (file == null) {
                    path = FileLoader.getInstance(account).getPathToAttach(document, true);
                    file = existing(path);
                    if (file == null) {
                        file = decrypted(path, message);
                    }
                }
                if (file == null) {
                    path = FileLoader.getInstance(account).getPathToMessage(message.messageOwner);
                    file = existing(path);
                    if (file == null) {
                        file = decrypted(path, message);
                    }
                }
            } else if (file == null) {
                TLRPC.PhotoSize sizeFull = FileLoader.getClosestPhotoSizeWithSize(message.photoThumbs, AndroidUtilities.getPhotoSize());
                if (sizeFull != null) {
                    File path = FileLoader.getInstance(account).getPathToAttach(sizeFull, true);
                    file = existing(path);
                    if (file == null) {
                        file = decrypted(path, message);
                    }
                    if (file == null) {
                        path = FileLoader.getInstance(account).getPathToAttach(sizeFull, false);
                        file = existing(path);
                        if (file == null) {
                            file = decrypted(path, message);
                        }
                    }
                }
            }
            return file;
        } catch (Exception e) {
            FileLog.e("AyuSelfDestruct.resolveFile", e);
            return null;
        }
    }

    private static File existing(File file) {
        return file != null && file.exists() && file.length() > 0 ? file : null;
    }

    private static File decrypted(File path, MessageObject message) {
        if (path == null) {
            return null;
        }
        File encrypted = path.getName().endsWith(".enc") ? path : new File(path.getAbsolutePath() + ".enc");
        if (!encrypted.exists()) {
            return null;
        }
        String name = encrypted.getName();
        name = name.substring(0, name.length() - 4);
        File out = AyuMessageUtils.decryptAndSaveMedia(name, encrypted, message);
        return existing(out);
    }

    private static boolean canWriteStorage(Activity activity) {
        if (Build.VERSION.SDK_INT <= 28 || BuildVars.NO_SCOPED_STORAGE) {
            return activity.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    /** autoSaveOneTime: when the viewer closes the file is copied out silently. */
    public static void autoSave(BaseFragment fragment, MessageObject message) {
        if (fragment == null || message == null || !NaConfig.INSTANCE.getAutoSaveOneTime().Bool()) {
            return;
        }
        Activity activity = fragment.getParentActivity();
        if (activity == null || !canWriteStorage(activity)) {
            return;
        }
        final int account = message.currentAccount;
        Utilities.globalQueue.postRunnable(() -> {
            File source = resolveFile(account, message);
            if (source == null) {
                return;
            }
            // copy first, the stock viewer may drop the local media right after closing
            File scratch = null;
            try {
                File cacheDir = FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE);
                if (cacheDir != null) {
                    scratch = new File(cacheDir, "ayu_save_" + message.getDialogId() + "_" + message.getId() + "_" + source.getName());
                    copy(source, scratch);
                }
            } catch (Exception e) {
                FileLog.e(e);
                if (scratch != null) {
                    scratch.delete();
                }
                scratch = null;
            }
            final File toSave = scratch != null ? scratch : source;
            final File toDelete = scratch;
            int type;
            if (message.isVoice()) {
                type = 2;
            } else if (message.isMusic()) {
                type = 3;
            } else if (message.isRoundVideo() || message.isVideo()) {
                type = 1;
            } else {
                type = 0;
            }
            TLRPC.Document document = message.getDocument();
            String name = document != null ? FileLoader.getDocumentFileName(document) : null;
            if (TextUtils.isEmpty(name)) {
                name = null;
            }
            String mime = document != null ? document.mime_type : null;
            final String fName = name;
            AndroidUtilities.runOnUIThread(() -> {
                try {
                    MediaController.saveFile(toSave.getAbsolutePath(), activity, type, fName, mime, uri -> {
                        if (toDelete != null) {
                            toDelete.delete();
                        }
                    });
                } catch (Exception e) {
                    FileLog.e(e);
                }
            });
        });
    }

    /** "Share file" for one-time media: stage a copy and open the share sheet. */
    public static void share(BaseFragment fragment, MessageObject message) {
        Activity activity = fragment == null ? null : fragment.getParentActivity();
        if (activity == null || message == null) {
            return;
        }
        final File filesDir = activity.getFilesDir();
        final int account = message.currentAccount;
        Utilities.globalQueue.postRunnable(() -> {
            File staged = null;
            try {
                File source = resolveFile(account, message);
                if (source != null) {
                    File dir = new File(filesDir, "cache/nagram_share_once");
                    if (dir.exists() || dir.mkdirs()) {
                        long cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L;
                        File[] old = dir.listFiles();
                        if (old != null) {
                            for (File f : old) {
                                if (f.lastModified() < cutoff) {
                                    f.delete();
                                }
                            }
                        }
                        String plain = source.getName();
                        if (plain.endsWith(".enc")) {
                            plain = plain.substring(0, plain.length() - 4);
                        }
                        int dot = plain.lastIndexOf('.');
                        String ext = dot >= 0 ? plain.substring(dot + 1) : "";
                        staged = new File(dir, UUID.randomUUID() + (ext.isEmpty() ? "" : "." + ext));
                        copy(source, staged);
                    }
                }
            } catch (Exception e) {
                FileLog.e("AyuSelfDestruct.share", e);
                if (staged != null) {
                    staged.delete();
                }
                staged = null;
            }
            final File file = staged;
            AndroidUtilities.runOnUIThread(() -> {
                if (file == null || !file.exists()) {
                    BulletinFactory.of(fragment).createErrorBulletin(LocaleController.getString(R.string.ErrorOccurred)).show();
                    return;
                }
                try {
                    TLRPC.Document document = message.getDocument();
                    String mime = document != null ? document.mime_type : null;
                    if (TextUtils.isEmpty(mime)) {
                        String name = file.getName();
                        int dot = name.lastIndexOf('.');
                        mime = dot >= 0 ? MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot + 1).toLowerCase()) : null;
                    }
                    if (TextUtils.isEmpty(mime)) {
                        mime = "application/octet-stream";
                    }
                    Uri uri = FileProvider.getUriForFile(activity, ApplicationLoader.getApplicationId() + ".provider", file);
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType(mime);
                    send.putExtra(Intent.EXTRA_STREAM, uri);
                    send.setClipData(ClipData.newUri(activity.getContentResolver(), file.getName(), uri));
                    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    activity.startActivity(Intent.createChooser(send, LocaleController.getString(R.string.ShareFile)));
                } catch (Exception e) {
                    FileLog.e("AyuSelfDestruct.share", e);
                    BulletinFactory.of(fragment).createErrorBulletin(LocaleController.getString(R.string.ErrorOccurred)).show();
                }
            });
        });
    }

    private static void copy(File source, File target) throws Exception {
        try (InputStream in = new FileInputStream(source); OutputStream out = new FileOutputStream(target)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
        }
    }
}

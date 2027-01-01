package tw.nekomimi.nekogram.helpers;

import org.telegram.tlgen.*;

import android.graphics.Bitmap;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.SparseArray;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BaseController;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.ForwardResultCollector;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessageSuggestionParams;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.concurrent.ConcurrentHashMap;

import tw.nekomimi.nekogram.utils.AlertUtil;
import xyz.nextalone.nagram.NaConfig;

/**
 * Fallback for "no quote forward" (forward with drop_author).
 * <p>
 * When messages.forwardMessages with drop_author fails (e.g. CHAT_FORWARDS_RESTRICTED),
 * the content is copied on the client side instead of relying on the server forward flag:
 * text is re-sent with its formatting entities, media is re-sent (protected media is
 * downloaded and uploaded again as a new file), albums are kept as albums.
 * <p>
 * Also the engine of AyuGram's "Ayu Forward" (Settings > Anti-delete, off by default): messages kept after
 * deletion are re-sent from their saved local files. While a copy runs, its progress is shown in the target
 * chat's bottom bar (tap to stop), like AyuForward in NagramX / AyuGram.
 */
public class NoQuoteForwardHelper extends BaseController implements NotificationCenter.NotificationCenterDelegate {

    private static final SparseArray<NoQuoteForwardHelper> Instance = new SparseArray<>();
    private static final int MAX_DOWNLOAD_RETRIES = 3;

    private final HashMap<String, PendingDownload> pendingDownloads = new HashMap<>();
    private boolean observing;

    private static class PendingDownload {
        TLObject target;
        MessageObject parent;
        int retries;
        final ArrayList<Utilities.Callback<File>> callbacks = new ArrayList<>();
    }

    /** Progress of a running copy, per target chat; read by ChatActivity's bottom bar. */
    public static final class Progress {
        public final long peer;
        public volatile int total;
        public volatile int sent;
        public volatile boolean preparing;
        volatile boolean stopRequested;

        Progress(long peer, int total) {
            this.peer = peer;
            this.total = total;
        }

        public boolean isStopping() {
            return stopRequested;
        }
    }

    private static final ConcurrentHashMap<String, Progress> activeProgress = new ConcurrentHashMap<>();

    private static String progressKey(int account, long peer) {
        return account + "_" + peer;
    }

    /** The running copy into {@code peer}, or null. */
    public static Progress getProgress(int account, long peer) {
        return activeProgress.get(progressKey(account, peer));
    }

    /** Asks the running copy into {@code peer} to stop after the message being sent now. */
    public static boolean requestStop(int account, long peer) {
        Progress progress = getProgress(account, peer);
        if (progress == null || progress.stopRequested) {
            return false;
        }
        progress.stopRequested = true;
        notifyProgress(account, peer);
        return true;
    }

    private static void notifyProgress(int account, long peer) {
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.ayuForwardStatusChanged, peer));
    }

    // ---------------------------------------------------------------- Ayu Forward (AyuGram)

    public static boolean isAyuForwardEnabled() {
        return NaConfig.INSTANCE.getAyuForward().Bool();
    }

    /** Copy forwarding of chats that restrict forwarding: the old switch, or Ayu Forward. */
    public static boolean isCopyProtectedEnabled() {
        return NaConfig.INSTANCE.getForwardProtectedAsCopy().Bool() || isAyuForwardEnabled();
    }

    /**
     * A message kept after deletion that Ayu Forward can send again (AyuMessageUtils.canForwardAyuDeletedMessage
     * in NagramX): text, or media whose file is still on this device.
     */
    public static boolean canForwardAyuDeleted(MessageObject messageObject) {
        if (!isAyuForwardEnabled() || messageObject == null || messageObject.messageOwner == null || !messageObject.isAyuDeleted()) {
            return false;
        }
        if (messageObject.isQuickReply() || messageObject.needDrawBluredPreview() || messageObject.isLiveLocation() || messageObject.type == MessageObject.TYPE_PHONE_CALL || messageObject.isSponsored()) {
            return false;
        }
        if (messageObject.type == MessageObject.TYPE_TEXT || messageObject.isAnimatedEmoji()) {
            return !TextUtils.isEmpty(messageObject.messageOwner.message);
        }
        if (messageObject.isPhoto() || messageObject.isVideo() || messageObject.isGif() || messageObject.getDocument() != null) {
            return hasLocalForwardCopy(messageObject);
        }
        return false;
    }

    public static boolean containsAyuDeleted(ArrayList<MessageObject> messages) {
        if (messages == null) {
            return false;
        }
        for (int a = 0; a < messages.size(); a++) {
            MessageObject messageObject = messages.get(a);
            if (messageObject != null && messageObject.isAyuDeleted()) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasLocalForwardCopy(MessageObject messageObject) {
        messageObject.checkMediaExistance();
        if (messageObject.attachPathExists || messageObject.mediaExists()) {
            return true;
        }
        return !TextUtils.isEmpty(messageObject.messageOwner.attachPath) && new File(messageObject.messageOwner.attachPath).exists();
    }

    private static class CopyTask {
        Progress progress;
        long peer;
        boolean hideCaption;
        boolean notify;
        int scheduleDate;
        int scheduleRepeatPeriod;
        MessageObject replyToTopMsg;
        long payStars;
        long monoForumPeerId;
        MessageSuggestionParams suggestionParams;
        int skipped;
        // edit text before forwarding (NagramXTurbo ForwardTextEdit): replaces the text / caption of one message
        MessageObject editedMessage;
        String editedText;
        ArrayList<TLRPC.MessageEntity> editedEntities;
        // find & replace across the copied messages (entinyGram #225)
        String findText;
        String replaceText;
        Runnable onDone;
        // Nagram XF: saving to Saved Messages hears how many copies went out and why others did not
        ForwardResultCollector resultCollector;
        int handed;
        // r31: Forward Pro (edits per message, replaced media, remove links, no link previews, album / separately)
        ForwardProHelper.CopyOptions pro;
    }

    public NoQuoteForwardHelper(int num) {
        super(num);
    }

    public static NoQuoteForwardHelper getInstance(int num) {
        NoQuoteForwardHelper localInstance = Instance.get(num);
        if (localInstance == null) {
            synchronized (NoQuoteForwardHelper.class) {
                localInstance = Instance.get(num);
                if (localInstance == null) {
                    Instance.put(num, localInstance = new NoQuoteForwardHelper(num));
                }
            }
        }
        return localInstance;
    }

    /**
     * Whether copying the content could succeed where the server forward failed.
     * Errors caused by missing rights, payments or rate limits would fail for a copy too.
     */
    public static boolean canFallbackToCopy(TLRPC.TL_error error) {
        if (error == null || error.text == null) {
            return false;
        }
        String text = error.text;
        return !(text.startsWith("ALLOW_PAYMENT_REQUIRED")
                || text.startsWith("FLOOD_WAIT")
                || text.startsWith("FLOOD_PREMIUM_WAIT")
                || text.startsWith("SLOWMODE_WAIT")
                || text.startsWith("CHAT_SEND_")
                || text.equals("CHAT_WRITE_FORBIDDEN")
                || text.equals("CHAT_ADMIN_REQUIRED")
                || text.equals("CHAT_RESTRICTED")
                || text.equals("USER_BANNED_IN_CHANNEL")
                || text.equals("USER_IS_BLOCKED")
                || text.equals("YOU_BLOCKED_USER")
                || text.equals("PEER_ID_INVALID")
                || text.equals("SCHEDULE_TOO_MUCH")
                || text.equals("SCHEDULE_DATE_TOO_LATE"));
    }

    /**
     * Whether any of the messages comes from a chat that restricts forwarding (or is itself protected).
     */
    public static boolean containsProtected(int account, ArrayList<MessageObject> messages) {
        if (messages == null) {
            return false;
        }
        for (int a = 0; a < messages.size(); a++) {
            MessageObject messageObject = messages.get(a);
            if (messageObject != null && messageObject.messageOwner != null && getInstance(account).isProtected(messageObject)) {
                return true;
            }
        }
        return false;
    }

    public static void showFallbackToast(TLRPC.TL_error error) {
        AlertUtil.showToast(LocaleController.formatString(R.string.NoQuoteForwardCopyFallback, error != null && error.text != null ? error.text : ""));
    }

    /**
     * Copy the given messages to {@code peer} as new messages. Must be called on the UI thread.
     */
    public void copyMessages(ArrayList<MessageObject> messages, long peer, boolean hideCaption, boolean notify, int scheduleDate, int scheduleRepeatPeriod, MessageObject replyToTopMsg, long payStars, long monoForumPeerId, MessageSuggestionParams suggestionParams) {
        copyMessages(messages, peer, hideCaption, notify, scheduleDate, scheduleRepeatPeriod, replyToTopMsg, payStars, monoForumPeerId, suggestionParams, (ForwardResultCollector) null);
    }

    /** Same as above; {@code resultCollector} (may be null) is answered once when the copy finished (Nagram XF). */
    public void copyMessages(ArrayList<MessageObject> messages, long peer, boolean hideCaption, boolean notify, int scheduleDate, int scheduleRepeatPeriod, MessageObject replyToTopMsg, long payStars, long monoForumPeerId, MessageSuggestionParams suggestionParams, ForwardResultCollector resultCollector) {
        copyMessages(messages, peer, hideCaption, notify, scheduleDate, scheduleRepeatPeriod, replyToTopMsg, payStars, monoForumPeerId, suggestionParams, null, null, null, null, null, null, resultCollector);
    }

    /**
     * Same as above; {@code editedMessage} (one of {@code messages}) is sent with {@code editedText} / {@code editedEntities}
     * instead of its own text or caption, and {@code onDone} runs after the last message was handed to the sender.
     */
    public void copyMessages(ArrayList<MessageObject> messages, long peer, boolean hideCaption, boolean notify, int scheduleDate, int scheduleRepeatPeriod, MessageObject replyToTopMsg, long payStars, long monoForumPeerId, MessageSuggestionParams suggestionParams, MessageObject editedMessage, CharSequence editedText, ArrayList<TLRPC.MessageEntity> editedEntities, Runnable onDone) {
        copyMessages(messages, peer, hideCaption, notify, scheduleDate, scheduleRepeatPeriod, replyToTopMsg, payStars, monoForumPeerId, suggestionParams, editedMessage, editedText, editedEntities, null, null, onDone);
    }

    /** Same as above; every occurrence of {@code findText} in the copied texts and captions is replaced with {@code replaceText}. */
    public void copyMessages(ArrayList<MessageObject> messages, long peer, boolean hideCaption, boolean notify, int scheduleDate, int scheduleRepeatPeriod, MessageObject replyToTopMsg, long payStars, long monoForumPeerId, MessageSuggestionParams suggestionParams, MessageObject editedMessage, CharSequence editedText, ArrayList<TLRPC.MessageEntity> editedEntities, String findText, String replaceText, Runnable onDone) {
        copyMessages(messages, peer, hideCaption, notify, scheduleDate, scheduleRepeatPeriod, replyToTopMsg, payStars, monoForumPeerId, suggestionParams, editedMessage, editedText, editedEntities, findText, replaceText, onDone, null);
    }

    /** r31: Forward Pro copies (ForwardProHelper.CopyOptions); {@code onDone} runs after the last message was handed to the sender. */
    public void copyMessagesPro(ArrayList<MessageObject> messages, long peer, boolean hideCaption, boolean notify, int scheduleDate, MessageObject replyToTopMsg, long payStars, long monoForumPeerId, ForwardProHelper.CopyOptions pro, Runnable onDone) {
        copyMessages(messages, peer, hideCaption, notify, scheduleDate, 0, replyToTopMsg, payStars, monoForumPeerId, null, null, null, null, null, null, onDone, null, pro);
    }

    private void copyMessages(ArrayList<MessageObject> messages, long peer, boolean hideCaption, boolean notify, int scheduleDate, int scheduleRepeatPeriod, MessageObject replyToTopMsg, long payStars, long monoForumPeerId, MessageSuggestionParams suggestionParams, MessageObject editedMessage, CharSequence editedText, ArrayList<TLRPC.MessageEntity> editedEntities, String findText, String replaceText, Runnable onDone, ForwardResultCollector resultCollector) {
        copyMessages(messages, peer, hideCaption, notify, scheduleDate, scheduleRepeatPeriod, replyToTopMsg, payStars, monoForumPeerId, suggestionParams, editedMessage, editedText, editedEntities, findText, replaceText, onDone, resultCollector, null);
    }

    private void copyMessages(ArrayList<MessageObject> messages, long peer, boolean hideCaption, boolean notify, int scheduleDate, int scheduleRepeatPeriod, MessageObject replyToTopMsg, long payStars, long monoForumPeerId, MessageSuggestionParams suggestionParams, MessageObject editedMessage, CharSequence editedText, ArrayList<TLRPC.MessageEntity> editedEntities, String findText, String replaceText, Runnable onDone, ForwardResultCollector resultCollector, ForwardProHelper.CopyOptions pro) {
        if (messages == null || messages.isEmpty() || peer == 0) {
            if (resultCollector != null) {
                resultCollector.release();
            }
            if (onDone != null) {
                onDone.run();
            }
            return;
        }
        CopyTask task = new CopyTask();
        task.peer = peer;
        task.hideCaption = hideCaption;
        task.notify = notify;
        task.scheduleDate = scheduleDate;
        task.scheduleRepeatPeriod = scheduleRepeatPeriod;
        task.replyToTopMsg = replyToTopMsg;
        task.payStars = payStars;
        task.monoForumPeerId = monoForumPeerId;
        task.suggestionParams = suggestionParams;
        task.editedMessage = editedMessage;
        task.editedText = editedText != null ? editedText.toString() : null;
        task.editedEntities = editedEntities;
        task.findText = TextUtils.isEmpty(findText) ? null : findText;
        task.replaceText = replaceText != null ? replaceText : "";
        task.onDone = onDone;
        task.resultCollector = resultCollector;
        task.pro = pro;

        // split into units: single messages, or consecutive messages of the same album
        ArrayList<ArrayList<MessageObject>> units = new ArrayList<>();
        ArrayList<MessageObject> current = null;
        long currentGroupId = 0;
        for (int a = 0; a < messages.size(); a++) {
            MessageObject messageObject = messages.get(a);
            if (messageObject == null || messageObject.messageOwner == null) {
                continue;
            }
            long groupId = messageObject.messageOwner.grouped_id;
            if (pro != null && pro.regroup == 1) {
                groupId = 1; // r31: Copy as album, everything in one album
            } else if (pro != null && pro.regroup == 2) {
                groupId = 0; // r31: Copy separately
            }
            if (groupId != 0 && current != null && groupId == currentGroupId) {
                current.add(messageObject);
                continue;
            }
            current = new ArrayList<>();
            current.add(messageObject);
            units.add(current);
            currentGroupId = groupId;
        }
        Progress progress = new Progress(peer, messages.size());
        // a second copy into the same chat: the bar follows the newest one, the older one keeps running
        activeProgress.put(progressKey(currentAccount, peer), progress);
        task.progress = progress;
        notifyProgress(currentAccount, peer);
        processUnit(task, units, 0);
    }

    private void finishProgress(CopyTask task) {
        Progress progress = task.progress;
        if (progress == null) {
            return;
        }
        task.progress = null;
        activeProgress.remove(progressKey(currentAccount, progress.peer), progress);
        notifyProgress(currentAccount, progress.peer);
    }

    private void processUnit(CopyTask task, ArrayList<ArrayList<MessageObject>> units, int index) {
        if (index < units.size() && task.progress != null && task.progress.stopRequested) {
            AlertUtil.showToast(LocaleController.getString(R.string.ForceForwardStopped));
            if (task.resultCollector != null) {
                int notSent = task.skipped;
                for (int a = index; a < units.size(); a++) {
                    notSent += units.get(a).size();
                }
                task.resultCollector.done(task.handed, notSent, LocaleController.getString(R.string.ForceForwardStopped));
            }
            finishProgress(task);
            if (task.onDone != null) {
                task.onDone.run();
            }
            return;
        }
        if (index >= units.size()) {
            finishProgress(task);
            if (task.resultCollector != null) {
                // the caller shows the result (and the skipped count) itself
                task.resultCollector.done(task.handed, task.skipped, task.skipped > 0 ? LocaleController.getString(R.string.SaveToSavedMessagesNotCopied) : null);
            } else if (task.skipped > 0) {
                AlertUtil.showToast(LocaleController.formatString(R.string.NoQuoteForwardCopySkipped, task.skipped));
            }
            if (task.onDone != null) {
                task.onDone.run();
            }
            return;
        }
        final ArrayList<MessageObject> unit = units.get(index);
        final File[] files = new File[unit.size()];
        final int[] waiting = {1};
        final Runnable onFilesReady = () -> Utilities.globalQueue.postRunnable(() -> {
            // heavy work (bitmap decoding / thumbnails) off the UI thread
            final TLObject[] localMedia = new TLObject[unit.size()];
            for (int a = 0; a < unit.size(); a++) {
                if (files[a] != null) {
                    try {
                        ForwardProHelper.MediaReplacement replacement = task.pro != null ? task.pro.media.get(unit.get(a)) : null;
                        localMedia[a] = replacement != null ? prepareReplacementMedia(replacement, files[a]) : prepareLocalMedia(unit.get(a), files[a]);
                    } catch (Throwable e) {
                        FileLog.e(e);
                    }
                }
            }
            AndroidUtilities.runOnUIThread(() -> {
                sendUnit(task, unit, localMedia, files);
                if (task.progress != null) {
                    task.progress.preparing = false;
                    task.progress.sent += unit.size();
                    notifyProgress(currentAccount, task.peer);
                }
                processUnit(task, units, index + 1);
            });
        });
        for (int a = 0; a < unit.size(); a++) {
            MessageObject messageObject = unit.get(a);
            ForwardProHelper.MediaReplacement replacement = task.pro != null ? task.pro.media.get(messageObject) : null;
            if (replacement != null) {
                // r31: media picked or edited in the Forward Pro editor
                File file = replacement.path != null ? new File(replacement.path) : null;
                if (isUsableFile(file) || replacement.uri == null) {
                    files[a] = isUsableFile(file) ? file : null;
                    continue;
                }
                // r32: a picked file is read here, off the UI thread, not in the editor; the message then shows its upload progress
                waiting[0]++;
                if (task.progress != null && !task.progress.preparing) {
                    task.progress.preparing = true;
                    notifyProgress(currentAccount, task.peer);
                }
                final int fileIndex = a;
                Utilities.globalQueue.postRunnable(() -> {
                    final File resolved = resolveReplacementFile(replacement);
                    AndroidUtilities.runOnUIThread(() -> {
                        files[fileIndex] = resolved;
                        if (--waiting[0] == 0) {
                            onFilesReady.run();
                        }
                    });
                });
                continue;
            }
            if (!needsLocalCopy(messageObject)) {
                continue;
            }
            File file = findLocalFile(messageObject);
            if (file != null) {
                files[a] = file;
                continue;
            }
            waiting[0]++;
            if (task.progress != null && !task.progress.preparing) {
                task.progress.preparing = true;
                notifyProgress(currentAccount, task.peer);
            }
            final int fileIndex = a;
            download(messageObject, loadedFile -> {
                files[fileIndex] = loadedFile;
                if (--waiting[0] == 0) {
                    onFilesReady.run();
                }
            });
        }
        if (--waiting[0] == 0) {
            onFilesReady.run();
        }
    }

    private void sendUnit(CopyTask task, ArrayList<MessageObject> unit, TLObject[] localMedia, File[] files) {
        ArrayList<SendMessagesHelper.SendMessageParams> paramsList = new ArrayList<>();
        for (int a = 0; a < unit.size(); a++) {
            SendMessagesHelper.SendMessageParams params = createParams(task, unit.get(a), localMedia[a], files[a]);
            if (params == null) {
                task.skipped++;
            } else {
                paramsList.add(params);
            }
        }
        int mediaCount = 0;
        for (int a = 0; a < paramsList.size(); a++) {
            SendMessagesHelper.SendMessageParams params = paramsList.get(a);
            if (params.photo != null || params.document != null) {
                mediaCount++;
            }
        }
        if (unit.size() > 1 && mediaCount > 1) {
            // keep albums as albums
            String groupId = String.valueOf(Utilities.random.nextLong());
            SendMessagesHelper.SendMessageParams last = null;
            for (int a = 0; a < paramsList.size(); a++) {
                SendMessagesHelper.SendMessageParams params = paramsList.get(a);
                if (params.photo == null && params.document == null) {
                    continue;
                }
                if (params.params == null) {
                    params.params = new HashMap<>();
                }
                params.params.put("groupId", groupId);
                last = params;
            }
            if (last != null) {
                last.params.put("final", "1");
            }
        }
        for (int a = 0; a < paramsList.size(); a++) {
            getSendMessagesHelper().sendMessage(paramsList.get(a));
        }
        task.handed += paramsList.size();
    }

    private SendMessagesHelper.SendMessageParams createParams(CopyTask task, MessageObject messageObject, TLObject localMedia, File localFile) {
        TLRPC.Message owner = messageObject.messageOwner;
        TLRPC.MessageMedia media = owner.media;
        boolean hasMedia = media != null && !(media instanceof TLRPC.TL_messageMediaEmpty) && !(media instanceof TLRPC.TL_messageMediaWebPage);
        boolean edited = task.editedMessage != null && messageObject == task.editedMessage;
        String caption = edited ? (TextUtils.isEmpty(task.editedText) ? null : task.editedText) : hasMedia && task.hideCaption ? null : owner.message;
        ArrayList<TLRPC.MessageEntity> entities = TextUtils.isEmpty(caption) ? null : edited ? task.editedEntities : copyEntities(owner.entities);
        // r31: Forward Pro text (edited in the editor) and Remove links
        final ForwardProHelper.MediaReplacement replacement = task.pro != null ? task.pro.media.get(messageObject) : null;
        if (task.pro != null) {
            ForwardProHelper.Content proText = task.pro.texts.get(messageObject);
            if (proText != null && !(hasMedia && task.hideCaption)) {
                edited = true;
                caption = TextUtils.isEmpty(proText.text) ? null : proText.text;
                entities = caption == null ? null : proText.entities;
            }
            if (task.pro.stripLinks && caption != null) {
                ForwardProHelper.Content stripped = ForwardProHelper.withoutLinks(new ForwardProHelper.Content(caption, entities));
                caption = TextUtils.isEmpty(stripped.text) ? null : stripped.text;
                entities = caption == null ? null : stripped.entities;
            }
            if (replacement != null) {
                if (localMedia == null) {
                    return null;
                }
                SendMessagesHelper.SendMessageParams params;
                MessageObject reply = task.replyToTopMsg;
                if (localMedia instanceof TLRPC.TL_photo) {
                    params = SendMessagesHelper.SendMessageParams.of((TLRPC.TL_photo) localMedia, null, task.peer, reply, reply, caption, entities, null, null, task.notify, task.scheduleDate, task.scheduleRepeatPeriod, 0, null, false, false);
                } else if (localMedia instanceof TLRPC.TL_document && localFile != null) {
                    params = SendMessagesHelper.SendMessageParams.of((TLRPC.TL_document) localMedia, null, localFile.getAbsolutePath(), task.peer, reply, reply, caption, entities, null, null, task.notify, task.scheduleDate, task.scheduleRepeatPeriod, 0, null, null, false, false);
                } else {
                    return null;
                }
                params.canUsePangu = false;
                params.payStars = task.payStars;
                params.monoForumPeer = task.monoForumPeerId;
                return params;
            }
        }
        if (!edited && task.findText != null && !TextUtils.isEmpty(caption) && caption.contains(task.findText)) {
            ArrayList<TLRPC.MessageEntity> replacedEntities = entities != null ? new ArrayList<>() : null;
            caption = replaceLiteral(caption, task.findText, task.replaceText, entities, replacedEntities);
            entities = TextUtils.isEmpty(caption) ? null : replacedEntities;
            if (TextUtils.isEmpty(caption)) {
                caption = null;
            }
        }
        MessageObject reply = task.replyToTopMsg;
        // protected media must be uploaded as a new local file; skip if download failed
        if (needsLocalCopy(messageObject) && localMedia == null) {
            return null;
        }

        SendMessagesHelper.SendMessageParams params;
        if (!hasMedia) {
            if (TextUtils.isEmpty(caption)) {
                return null;
            }
            final boolean proNoPreview = task.pro != null && (task.pro.noPreview || task.pro.stripLinks);
            TLGen_WebPage webPage = !edited && !proNoPreview && media instanceof TLRPC.TL_messageMediaWebPage ? media.webpage : null;
            params = SendMessagesHelper.SendMessageParams.of(caption, task.peer, reply, reply, webPage, !proNoPreview, entities, null, null, task.notify, task.scheduleDate, task.scheduleRepeatPeriod, null, false);
        } else if (media instanceof TLRPC.TL_messageMediaPhoto && media.photo instanceof TLRPC.TL_photo) {
            boolean local = localMedia instanceof TLRPC.TL_photo;
            TLRPC.TL_photo photo = local ? (TLRPC.TL_photo) localMedia : (TLRPC.TL_photo) media.photo;
            params = SendMessagesHelper.SendMessageParams.of(photo, null, task.peer, reply, reply, caption, entities, null, null, task.notify, task.scheduleDate, task.scheduleRepeatPeriod, 0, local ? null : messageObject, false, media.spoiler);
        } else if (media instanceof TLRPC.TL_messageMediaDocument && media.document instanceof TLRPC.TL_document) {
            boolean local = localMedia instanceof TLRPC.TL_document && localFile != null;
            TLRPC.TL_document document = local ? (TLRPC.TL_document) localMedia : (TLRPC.TL_document) media.document;
            String path = local ? localFile.getAbsolutePath() : null;
            params = SendMessagesHelper.SendMessageParams.of(document, null, path, task.peer, reply, reply, caption, entities, null, null, task.notify, task.scheduleDate, task.scheduleRepeatPeriod, 0, local ? null : messageObject, null, false, media.spoiler);
        } else if (media instanceof TLRPC.TL_messageMediaVenue || media instanceof TLRPC.TL_messageMediaGeo) {
            params = SendMessagesHelper.SendMessageParams.of(media, task.peer, reply, reply, null, null, task.notify, task.scheduleDate, task.scheduleRepeatPeriod);
        } else if (media.phone_number != null) {
            TLGen_User user = new TLRPC.TL_userContact_old2();
            user.phone = media.phone_number;
            user.first_name = media.first_name;
            user.last_name = media.last_name;
            user.id = media.user_id;
            params = SendMessagesHelper.SendMessageParams.of(user, task.peer, reply, reply, null, null, task.notify, task.scheduleDate, task.scheduleRepeatPeriod);
        } else {
            // polls, dice, games, invoices, stories, giveaways, paid media, live locations...
            return null;
        }
        params.invert_media = owner.invert_media;
        params.canUsePangu = false;
        params.payStars = task.payStars;
        params.monoForumPeer = task.monoForumPeerId;
        params.suggestionParams = task.suggestionParams;
        return params;
    }

    /** Number of selected messages whose text or caption contains {@code find}. */
    public static int countFindMatches(ArrayList<MessageObject> messages, String find) {
        int count = 0;
        if (messages == null || TextUtils.isEmpty(find)) {
            return 0;
        }
        for (MessageObject messageObject : messages) {
            if (messageObject != null && messageObject.messageOwner != null && messageObject.messageOwner.message != null && messageObject.messageOwner.message.contains(find)) {
                count++;
            }
        }
        return count;
    }

    /**
     * Replaces every literal {@code find} in {@code text}; entities (UTF-16 offsets) are moved to the new text,
     * an entity over a replaced part keeps covering its replacement, entities that end up empty are dropped.
     */
    static String replaceLiteral(String text, String find, String replacement, ArrayList<TLRPC.MessageEntity> entities, ArrayList<TLRPC.MessageEntity> outEntities) {
        ArrayList<Integer> matches = new ArrayList<>();
        int from = 0;
        while (true) {
            int at = text.indexOf(find, from);
            if (at < 0) {
                break;
            }
            matches.add(at);
            from = at + find.length();
        }
        if (matches.isEmpty()) {
            if (outEntities != null && entities != null) {
                outEntities.addAll(entities);
            }
            return text;
        }
        StringBuilder sb = new StringBuilder();
        int last = 0;
        for (int at : matches) {
            sb.append(text, last, at).append(replacement);
            last = at + find.length();
        }
        sb.append(text, last, text.length());
        if (outEntities != null && entities != null) {
            final int delta = replacement.length() - find.length();
            for (TLRPC.MessageEntity entity : entities) {
                int start = mapOffset(entity.offset, matches, find.length(), delta, false);
                int end = mapOffset(entity.offset + entity.length, matches, find.length(), delta, true);
                if (end <= start) {
                    continue;
                }
                // copyEntities hands over the message's own entity objects (mentions are new): never move those
                TLRPC.MessageEntity moved = entity instanceof TLRPC.TL_inputMessageEntityMentionName ? entity : cloneEntity(entity);
                if (moved == null) {
                    continue;
                }
                moved.offset = start;
                moved.length = end - start;
                outEntities.add(moved);
            }
        }
        return sb.toString();
    }

    private static TLRPC.MessageEntity cloneEntity(TLRPC.MessageEntity entity) {
        try {
            org.telegram.tgnet.SerializedData out = new org.telegram.tgnet.SerializedData(entity.getObjectSize());
            entity.serializeToStream(out);
            org.telegram.tgnet.SerializedData in = new org.telegram.tgnet.SerializedData(out.toByteArray());
            out.cleanup();
            TLRPC.MessageEntity copy = TLRPC.MessageEntity.TLdeserialize(in, in.readInt32(false), false);
            in.cleanup();
            return copy;
        } catch (Exception e) {
            org.telegram.messenger.FileLog.e(e);
            return null;
        }
    }

    private static int mapOffset(int pos, ArrayList<Integer> matches, int findLength, int delta, boolean isEnd) {
        int shift = 0;
        for (int at : matches) {
            if (pos >= at + findLength) {
                shift += delta;
            } else if (pos > at) {
                // inside a replaced part: snap to the start or the end of the replacement
                return isEnd ? at + shift + findLength + delta : at + shift;
            } else {
                break;
            }
        }
        return pos + shift;
    }

    private ArrayList<TLRPC.MessageEntity> copyEntities(ArrayList<TLRPC.MessageEntity> entities) {
        if (entities == null || entities.isEmpty()) {
            return null;
        }
        ArrayList<TLRPC.MessageEntity> result = new ArrayList<>(entities.size());
        for (int a = 0; a < entities.size(); a++) {
            TLRPC.MessageEntity entity = entities.get(a);
            if (entity instanceof TLRPC.TL_messageEntityMentionName) {
                TLRPC.TL_inputMessageEntityMentionName mention = new TLRPC.TL_inputMessageEntityMentionName();
                mention.offset = entity.offset;
                mention.length = entity.length;
                mention.user_id = getMessagesController().getInputUser(((TLRPC.TL_messageEntityMentionName) entity).user_id);
                result.add(mention);
            } else {
                result.add(entity);
            }
        }
        return result;
    }

    private boolean isProtected(MessageObject messageObject) {
        return messageObject.messageOwner.noforwards || getMessagesController().isPeerNoForwards(messageObject.getDialogId());
    }

    /** Media that can't be re-sent by reference: protected, or kept after deletion (gone from the server). */
    private boolean mustUploadAgain(MessageObject messageObject) {
        return messageObject.isAyuDeleted() || isProtected(messageObject);
    }

    /**
     * Protected media can't be re-sent by reference, so it has to be uploaded again from a local file.
     * Stickers are public documents and are always re-sent by reference.
     */
    private boolean needsLocalCopy(MessageObject messageObject) {
        TLRPC.MessageMedia media = messageObject.messageOwner.media;
        if (media instanceof TLRPC.TL_messageMediaPhoto) {
            return media.photo instanceof TLRPC.TL_photo && mustUploadAgain(messageObject);
        } else if (media instanceof TLRPC.TL_messageMediaDocument) {
            return media.document instanceof TLRPC.TL_document && !messageObject.isAnyKindOfSticker() && mustUploadAgain(messageObject);
        }
        return false;
    }

    private TLObject getDownloadTarget(MessageObject messageObject) {
        TLRPC.MessageMedia media = messageObject.messageOwner.media;
        if (media instanceof TLRPC.TL_messageMediaPhoto && media.photo != null) {
            return FileLoader.getClosestPhotoSizeWithSize(media.photo.sizes, AndroidUtilities.getPhotoSize(true), false, null, true);
        } else if (media instanceof TLRPC.TL_messageMediaDocument) {
            return media.document;
        }
        return null;
    }

    private static boolean isUsableFile(File file) {
        return file != null && file.exists() && file.length() > 0;
    }

    private File findLocalFile(MessageObject messageObject) {
        String attachPath = messageObject.messageOwner.attachPath;
        if (!TextUtils.isEmpty(attachPath)) {
            File file = new File(attachPath);
            if (isUsableFile(file)) {
                return file;
            }
        }
        TLObject target = getDownloadTarget(messageObject);
        if (target != null) {
            File file = getFileLoader().getPathToAttach(target, false);
            if (isUsableFile(file)) {
                return file;
            }
            file = getFileLoader().getPathToAttach(target, true);
            if (isUsableFile(file)) {
                return file;
            }
        }
        File file = getFileLoader().getPathToMessage(messageObject.messageOwner);
        if (isUsableFile(file)) {
            return file;
        }
        return null;
    }

    private void download(MessageObject messageObject, Utilities.Callback<File> callback) {
        TLObject target = getDownloadTarget(messageObject);
        String key = target != null ? FileLoader.getAttachFileName(target) : null;
        if (TextUtils.isEmpty(key)) {
            callback.run(null);
            return;
        }
        PendingDownload pending = pendingDownloads.get(key);
        if (pending != null) {
            pending.callbacks.add(callback);
            return;
        }
        pending = new PendingDownload();
        pending.target = target;
        pending.parent = messageObject;
        pending.callbacks.add(callback);
        pendingDownloads.put(key, pending);
        if (!observing) {
            observing = true;
            getNotificationCenter().addObserver(this, NotificationCenter.fileLoaded);
            getNotificationCenter().addObserver(this, NotificationCenter.fileLoadFailed);
        }
        if (!startLoad(pending)) {
            finishDownload(key, null);
        }
    }

    private boolean startLoad(PendingDownload pending) {
        if (pending.target instanceof TLRPC.Document) {
            getFileLoader().loadFile((TLRPC.Document) pending.target, pending.parent, FileLoader.PRIORITY_HIGH, 0);
            return true;
        } else if (pending.target instanceof TLRPC.PhotoSize) {
            ImageLocation location = ImageLocation.getForPhoto((TLRPC.PhotoSize) pending.target, pending.parent.messageOwner.media.photo);
            if (location == null) {
                return false;
            }
            getFileLoader().loadFile(location, pending.parent, "jpg", FileLoader.PRIORITY_HIGH, 0);
            return true;
        }
        return false;
    }

    private void finishDownload(String key, File file) {
        PendingDownload pending = pendingDownloads.remove(key);
        if (pendingDownloads.isEmpty() && observing) {
            observing = false;
            getNotificationCenter().removeObserver(this, NotificationCenter.fileLoaded);
            getNotificationCenter().removeObserver(this, NotificationCenter.fileLoadFailed);
        }
        if (pending == null) {
            return;
        }
        File result = isUsableFile(file) ? file : null;
        for (int a = 0; a < pending.callbacks.size(); a++) {
            pending.callbacks.get(a).run(result);
        }
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (account != currentAccount || args == null || args.length == 0 || !(args[0] instanceof String)) {
            return;
        }
        String key = (String) args[0];
        if (id == NotificationCenter.fileLoaded) {
            if (pendingDownloads.containsKey(key)) {
                finishDownload(key, args.length > 1 && args[1] instanceof File ? (File) args[1] : null);
            }
        } else if (id == NotificationCenter.fileLoadFailed) {
            PendingDownload pending = pendingDownloads.get(key);
            if (pending == null) {
                return;
            }
            boolean canceled = args.length > 1 && args[1] instanceof Integer && (Integer) args[1] == 1;
            // the load may be shared with (and cancelled by) an image receiver, retry a few times
            if (canceled && pending.retries < MAX_DOWNLOAD_RETRIES) {
                pending.retries++;
                AndroidUtilities.runOnUIThread(() -> {
                    if (pendingDownloads.get(key) == pending && !startLoad(pending)) {
                        finishDownload(key, null);
                    }
                });
            } else {
                finishDownload(key, null);
            }
        }
    }

    /**
     * r32: the file of a picked uri: its own path when it can be read (no copy, as Telegram's attach does), otherwise a
     * copy in the cache. Background thread.
     */
    public static File resolveReplacementFile(ForwardProHelper.MediaReplacement replacement) {
        if (replacement == null) return null;
        if (replacement.path != null) {
            File file = new File(replacement.path);
            if (isUsableFile(file)) return file;
        }
        if (replacement.uri == null) return null;
        try {
            android.net.Uri uri = android.net.Uri.parse(replacement.uri);
            String path = AndroidUtilities.getPath(uri);
            if (path != null && !AndroidUtilities.isInternalUri(android.net.Uri.fromFile(new File(path)))) {
                File file = new File(path);
                if (isUsableFile(file) && file.canRead()) return file;
            }
            String ext = !TextUtils.isEmpty(replacement.ext) ? replacement.ext : "bin";
            String copy = MediaController.copyFileToCache(uri, ext);
            if (copy != null) {
                File file = new File(copy);
                if (isUsableFile(file)) return file;
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
        return null;
    }

    /** r31: a photo, video or file picked / edited in the Forward Pro editor, uploaded as a new file. Background thread. */
    private TLObject prepareReplacementMedia(ForwardProHelper.MediaReplacement replacement, File file) {
        String path = file.getAbsolutePath();
        if (replacement.kind == ForwardProHelper.MediaReplacement.KIND_PHOTO) {
            return getSendMessagesHelper().generatePhotoSizes(null, path, null, true);
        }
        TLRPC.TL_document document = new TLRPC.TL_document();
        document.id = 0;
        document.access_hash = 0;
        document.file_reference = new byte[0];
        document.date = getConnectionsManager().getCurrentTime();
        document.size = file.length();
        document.dc_id = 0;
        String name = !TextUtils.isEmpty(replacement.name) ? replacement.name : file.getName();
        String ext = FileLoader.getFileExtension(file);
        String mime = null;
        if (!TextUtils.isEmpty(ext)) {
            mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.toLowerCase());
        }
        TLRPC.TL_documentAttributeFilename fileName = new TLRPC.TL_documentAttributeFilename();
        fileName.file_name = name;
        if (replacement.kind == ForwardProHelper.MediaReplacement.KIND_VIDEO) {
            document.mime_type = TextUtils.isEmpty(mime) ? "video/mp4" : mime;
            TLRPC.TL_documentAttributeVideo video = new TLRPC.TL_documentAttributeVideo();
            video.supports_streaming = true;
            android.media.MediaMetadataRetriever retriever = new android.media.MediaMetadataRetriever();
            try {
                retriever.setDataSource(path);
                String w = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
                String h = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
                String d = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION);
                String r = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
                video.w = w != null ? Integer.parseInt(w) : 0;
                video.h = h != null ? Integer.parseInt(h) : 0;
                if (r != null && (Integer.parseInt(r) == 90 || Integer.parseInt(r) == 270)) {
                    int t = video.w;
                    video.w = video.h;
                    video.h = t;
                }
                video.duration = d != null ? Long.parseLong(d) / 1000.0 : 0;
            } catch (Throwable e) {
                FileLog.e(e);
            } finally {
                try {
                    retriever.release();
                } catch (Throwable ignored) {
                }
            }
            document.attributes.add(video);
            document.attributes.add(fileName);
            Bitmap bitmap = SendMessagesHelper.createVideoThumbnailAtTime(path, 0);
            if (bitmap == null) {
                bitmap = SendMessagesHelper.createVideoThumbnail(path, MediaStore.Video.Thumbnails.MINI_KIND);
            }
            if (bitmap != null) {
                TLRPC.PhotoSize thumb = ImageLoader.scaleAndSaveImage(bitmap, 320, 320, 80, false);
                if (thumb != null) {
                    document.thumbs.add(thumb);
                    document.flags |= 1;
                }
            }
        } else {
            document.mime_type = TextUtils.isEmpty(mime) ? "application/octet-stream" : mime;
            document.attributes.add(fileName);
        }
        return document;
    }

    /**
     * Build a new local media object from a downloaded file so it gets uploaded as a new file.
     * Runs on a background thread.
     */
    private TLObject prepareLocalMedia(MessageObject messageObject, File file) {
        TLRPC.MessageMedia media = messageObject.messageOwner.media;
        String path = file.getAbsolutePath();
        if (media instanceof TLRPC.TL_messageMediaPhoto) {
            return getSendMessagesHelper().generatePhotoSizes(null, path, null, true);
        } else if (media instanceof TLRPC.TL_messageMediaDocument && media.document != null) {
            TLRPC.Document source = media.document;
            TLRPC.TL_document document = new TLRPC.TL_document();
            document.id = 0;
            document.access_hash = 0;
            document.file_reference = new byte[0];
            document.date = getConnectionsManager().getCurrentTime();
            document.mime_type = TextUtils.isEmpty(source.mime_type) ? "application/octet-stream" : source.mime_type;
            document.size = file.length();
            document.dc_id = 0;
            // keeps the type: video / round / gif / voice / audio / file name ...
            document.attributes = new ArrayList<>(source.attributes);
            if (MessageObject.isVideoDocument(source) || MessageObject.isRoundVideoDocument(source) || MessageObject.isNewGifDocument(source)) {
                Bitmap bitmap = SendMessagesHelper.createVideoThumbnailAtTime(path, 0);
                if (bitmap == null) {
                    bitmap = SendMessagesHelper.createVideoThumbnail(path, MediaStore.Video.Thumbnails.MINI_KIND);
                }
                if (bitmap != null) {
                    TLRPC.PhotoSize thumb = ImageLoader.scaleAndSaveImage(bitmap, 320, 320, 80, false);
                    if (thumb != null) {
                        document.thumbs.add(thumb);
                        document.flags |= 1;
                    }
                }
            }
            return document;
        }
        return null;
    }
}

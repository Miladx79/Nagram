/*
 * Keeps chats that the other side deleted (or that vanished after their whole history was removed)
 * in the chat list, ported in a reduced form from Nagram XF's DeletedDialogService (GPL-3.0).
 *
 * Off unless NaConfig.keepDeletedDialogs is on (and saving deleted messages is on).
 */

package com.radolyn.ayugram.messages;

import org.telegram.tlgen.*;

import android.text.TextUtils;

import com.radolyn.ayugram.database.AyuData;
import com.radolyn.ayugram.database.dao.DeletedDialogDao;
import com.radolyn.ayugram.database.entities.DeletedDialog;
import com.radolyn.ayugram.database.entities.DeletedMessageFull;
import com.radolyn.ayugram.proprietary.AyuMessageUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

import xyz.nextalone.nagram.NaConfig;

public final class DeletedDialogService {

    private static final ConcurrentHashMap<Integer, ConcurrentHashMap<Long, MessageObject>> lastMessages = new ConcurrentHashMap<>();
    private static final boolean[] restoredOnce = new boolean[UserConfig.MAX_ACCOUNT_COUNT];

    private DeletedDialogService() {
    }

    public static boolean isEnabled() {
        return NaConfig.INSTANCE.getEnableSaveDeletedMessages().Bool() && NaConfig.INSTANCE.getKeepDeletedDialogs().Bool();
    }

    /** Preview for a kept dialog whose messages only exist in the anti-delete database. */
    public static MessageObject getLastMessageCached(int account, long dialogId) {
        if (!isEnabled()) {
            return null;
        }
        ConcurrentHashMap<Long, MessageObject> map = lastMessages.get(account);
        return map != null ? map.get(dialogId) : null;
    }

    /** The dialog is about to disappear because of the other side: remember it. Must be called on the UI thread. */
    public static void onDialogDeleted(int account, long dialogId) {
        if (!isEnabled()) {
            return;
        }
        try {
            TLGen_Dialog dialog = MessagesController.getInstance(account).getDialog(dialogId);
            if (dialog == null) {
                return;
            }
            DeletedDialog entity = new DeletedDialog();
            entity.userId = UserConfig.getInstance(account).clientUserId;
            entity.dialogId = dialog.id;
            entity.peerId = dialog.peer != null ? MessageObject.getPeerId(dialog.peer) : dialog.id;
            entity.folderId = dialog.folder_id;
            entity.topMessage = dialog.top_message;
            entity.lastMessageDate = dialog.last_message_date;
            entity.flags = dialog.flags;
            entity.entityCreateDate = ConnectionsManager.getInstance(account).getCurrentTime();
            Utilities.globalQueue.postRunnable(() -> {
                try {
                    DeletedDialogDao dao = AyuData.getDeletedDialogDao();
                    if (dao == null) {
                        return;
                    }
                    dao.delete(entity.userId, entity.dialogId);
                    dao.insert(entity);
                    loadLastMessage(account, entity.userId, entity.dialogId);
                } catch (Throwable e) {
                    FileLog.e("DeletedDialogService.save", e);
                }
            });
        } catch (Throwable e) {
            FileLog.e("DeletedDialogService.onDialogDeleted", e);
        }
    }

    /** The user removed the chat themselves: forget it. */
    public static void deleteDialogRecord(int account, long dialogId) {
        ConcurrentHashMap<Long, MessageObject> map = lastMessages.get(account);
        if (map != null) {
            map.remove(dialogId);
        }
        long userId = UserConfig.getInstance(account).clientUserId;
        Utilities.globalQueue.postRunnable(() -> {
            try {
                DeletedDialogDao dao = AyuData.getDeletedDialogDao();
                if (dao != null) {
                    dao.delete(userId, dialogId);
                }
            } catch (Throwable e) {
                FileLog.e("DeletedDialogService.delete", e);
            }
        });
    }

    /** Puts the remembered dialogs back into the chat list once per session (after dialogs were loaded). */
    public static void restoreOnce(int account) {
        if (!isEnabled() || account < 0 || account >= restoredOnce.length || restoredOnce[account]) {
            return;
        }
        restoredOnce[account] = true;
        AndroidUtilities.runOnUIThread(() -> loadAndRestore(account), 3000);
    }

    public static void loadAndRestore(int account) {
        if (!isEnabled() || !UserConfig.getInstance(account).isClientActivated()) {
            return;
        }
        long userId = UserConfig.getInstance(account).clientUserId;
        Utilities.globalQueue.postRunnable(() -> {
            try {
                DeletedDialogDao dao = AyuData.getDeletedDialogDao();
                if (dao == null) {
                    return;
                }
                List<DeletedDialog> all = dao.getAll(userId);
                if (all == null || all.isEmpty()) {
                    return;
                }
                MessagesStorage storage = MessagesStorage.getInstance(account);
                ArrayList<TLGen_User> users = new ArrayList<>();
                ArrayList<TLGen_Chat> chats = new ArrayList<>();
                ArrayList<DeletedDialog> restorable = new ArrayList<>();
                for (DeletedDialog d : all) {
                    if (DialogObject.isUserDialog(d.dialogId)) {
                        TLGen_User user = storage.getUserSync(d.dialogId);
                        if (user != null) {
                            users.add(user);
                            restorable.add(d);
                        }
                    } else if (DialogObject.isChatDialog(d.dialogId)) {
                        TLGen_Chat chat = storage.getChatSync(-d.dialogId);
                        if (chat != null) {
                            chats.add(chat);
                            restorable.add(d);
                        }
                    }
                    loadLastMessage(account, userId, d.dialogId);
                }
                if (restorable.isEmpty()) {
                    return;
                }
                AndroidUtilities.runOnUIThread(() -> {
                    try {
                        MessagesController mc = MessagesController.getInstance(account);
                        mc.putUsers(users, true);
                        mc.putChats(chats, true);
                        boolean changed = false;
                        for (DeletedDialog d : restorable) {
                            changed |= putDialog(account, d);
                        }
                        if (changed) {
                            mc.sortDialogs(null);
                            NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.dialogsNeedReload);
                        }
                    } catch (Throwable e) {
                        FileLog.e("DeletedDialogService.restore", e);
                    }
                });
            } catch (Throwable e) {
                FileLog.e("DeletedDialogService.loadAndRestore", e);
            }
        });
    }

    private static void loadLastMessage(int account, long userId, long dialogId) {
        try {
            List<DeletedMessageFull> list = AyuData.getDeletedMessageDao().getLatestMessages(userId, dialogId, 1);
            if (list == null || list.isEmpty() || list.get(0).message == null) {
                return;
            }
            DeletedMessageFull full = list.get(0);
            TLRPC.TL_message message = new TLRPC.TL_message();
            AyuMessageUtils.map(full.message, message, account);
            try {
                AyuMessageUtils.mapMedia(full.message, message, account);
            } catch (Exception e) {
                FileLog.e(e);
            }
            message.ayuDeleted = true;
            message.ayuDeletedDate = full.message.entityCreateDate;
            AndroidUtilities.runOnUIThread(() -> {
                try {
                    MessageObject messageObject = new MessageObject(account, message, false, false);
                    if (!TextUtils.isEmpty(messageObject.messageText) || messageObject.messageOwner.media != null) {
                        lastMessages.computeIfAbsent(account, k -> new ConcurrentHashMap<>()).put(dialogId, messageObject);
                    }
                } catch (Throwable e) {
                    FileLog.e("DeletedDialogService.preview", e);
                }
            });
        } catch (Throwable e) {
            FileLog.e("DeletedDialogService.loadLastMessage", e);
        }
    }

    private static boolean putDialog(int account, DeletedDialog entity) {
        MessagesController mc = MessagesController.getInstance(account);
        if (mc.dialogs_dict.get(entity.dialogId) != null) {
            return false;
        }
        TLGen_Dialog_dialog dialog = new TLGen_Dialog_dialog();
        dialog.id = entity.dialogId;
        dialog.peer = mc.getPeer(entity.peerId != 0 ? entity.peerId : entity.dialogId);
        if (entity.folderId != null) {
            dialog.folder_id = entity.folderId;
        }
        dialog.top_message = entity.topMessage;
        dialog.last_message_date = entity.lastMessageDate;
        dialog.flags = entity.flags;
        mc.dialogs_dict.put(dialog.id, dialog);
        mc.getAllDialogs().add(dialog);
        MessageObject last = getLastMessageCached(account, entity.dialogId);
        if (last != null && mc.dialogMessage.get(dialog.id) == null) {
            ArrayList<MessageObject> list = new ArrayList<>();
            list.add(last);
            mc.dialogMessage.put(dialog.id, list);
        }
        return true;
    }

    public static int getCount() {
        try {
            DeletedDialogDao dao = AyuData.getDeletedDialogDao();
            return dao == null ? 0 : dao.getDeletedCount();
        } catch (Throwable e) {
            return 0;
        }
    }
}

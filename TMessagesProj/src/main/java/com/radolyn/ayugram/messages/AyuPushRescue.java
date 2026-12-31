/*
 * Rescue of messages deleted before the app synced them, ported from
 * (archive.DeletedMessagesHelper.rescuePushMessages / rescueFromPushRows, MIT,
 * PushListenerController hunk).
 *
 * A message that arrived while the process was dead (or before the chat synced) exists only as a row in
 * unread_push_messages, written from its push notification. When the sender deletes it, the push
 * MESSAGE_DELETED (or the later updateDeleteMessages) finds nothing in messages_v2, so nothing was saved.
 * This copies the row into the Ayu deleted-messages database first, marked as rescued.
 *
 * Additions (gaps filled for this fork):
 * - the push MESSAGE_DELETED path also saves messages that ARE in messages_v2 (it deleted them without saving),
 * - non-channel pushes (dialog id 0) are matched by message id over non-channel rows,
 * - topic id comes from the push row, the saved row is flagged DeletedMessage.AYU_FLAG_RESCUED.
 */

package com.radolyn.ayugram.messages;

import org.telegram.tlgen.*;

import android.text.TextUtils;

import com.radolyn.ayugram.AyuConstants;

import org.telegram.SQLite.SQLiteCursor;
import org.telegram.SQLite.SQLiteDatabase;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;

import tw.nekomimi.nekogram.ui.MessageHelper;
import xyz.nextalone.nagram.NaConfig;

public final class AyuPushRescue {

    private AyuPushRescue() {
    }

    public static boolean isSaveEnabled() {
        return NaConfig.INSTANCE.getEnableSaveDeletedMessages().Bool();
    }

    public static boolean isRescueEnabled() {
        return isSaveEnabled() && NaConfig.INSTANCE.getRescueFromNotifications().Bool();
    }

    /**
     * Push MESSAGE_DELETED: called on the storage queue before the push rows and the cached messages are removed.
     *
     * @param dialogId  dialog id from the push (-channelId for channels, may be 0 for private chats / groups)
     * @param channelId channel id from the push, 0 when not a channel
     */
    public static void beforePushDelete(int account, long dialogId, long channelId, ArrayList<Integer> ids) {
        if (!isSaveEnabled() || ids == null || ids.isEmpty()) {
            return;
        }
        try {
            MessagesStorage storage = MessagesStorage.getInstance(account);
            MessagesController controller = MessagesController.getInstance(account);
            int now = (int) (System.currentTimeMillis() / 1000L);
            long scopeDialogId = channelId != 0 ? -channelId : dialogId;
            ArrayList<Long> dialogIds = new ArrayList<>();
            if (scopeDialogId != 0) {
                dialogIds.add(scopeDialogId);
            } else {
                ArrayList<Long> found = storage.getDialogIdsToUpdate(0, ids);
                if (found != null) {
                    dialogIds.addAll(found);
                }
            }
            HashSet<Integer> savedIds = new HashSet<>();
            AyuMessagesController ayu = AyuMessagesController.getInstance();
            for (long did : dialogIds) {
                ArrayList<TLRPC.Message> cached = MessageHelper.getInstance(account).getMessagesStorageMessages(did, ids);
                if (cached == null || cached.isEmpty()) {
                    continue;
                }
                ArrayList<Integer> notify = new ArrayList<>();
                for (TLRPC.Message msg : cached) {
                    if (msg == null || msg.action != null && !(msg.action instanceof TLGen_MessageAction_messageActionEmpty)) {
                        continue;
                    }
                    long topicId = MessageObject.getTopicId(account, msg, controller.isForum(did));
                    AyuSavePreferences prefs = new AyuSavePreferences(msg, account, did, topicId, msg.id, now);
                    ayu.onMessageDeleted(prefs);
                    savedIds.add(msg.id);
                    notify.add(msg.id);
                }
                postDeleted(account, did, notify);
            }
            ArrayList<Integer> rest = new ArrayList<>();
            for (Integer id : ids) {
                if (id != null && !savedIds.contains(id)) {
                    rest.add(id);
                }
            }
            rescueFromPushRows(account, scopeDialogId, rest, now);
        } catch (Throwable e) {
            FileLog.e("AyuPushRescue.beforePushDelete", e);
        }
    }

    /**
     * Copies messages that only exist as notification rows into the Ayu database (storage queue).
     *
     * @param dialogId dialog of the ids, or 0 for private chats / basic groups (message ids are unique there)
     */
    public static void rescueFromPushRows(int account, long dialogId, ArrayList<Integer> ids, int catchTime) {
        if (!isRescueEnabled() || ids == null || ids.isEmpty()) {
            return;
        }
        MessagesStorage storage = MessagesStorage.getInstance(account);
        SQLiteDatabase db = storage.getDatabase();
        if (db == null) {
            return;
        }
        SQLiteCursor cursor = null;
        try {
            String joined = TextUtils.join(",", ids);
            if (dialogId != 0) {
                cursor = db.queryFinalized(String.format(Locale.US, "SELECT data, mid, date, uid, topicId FROM unread_push_messages WHERE uid = %d AND mid IN(%s) AND is_reaction = 0", dialogId, joined));
            } else {
                cursor = db.queryFinalized(String.format(Locale.US, "SELECT data, mid, date, uid, topicId FROM unread_push_messages WHERE mid IN(%s) AND is_reaction = 0", joined));
            }
            ArrayList<TLRPC.Message> rows = new ArrayList<>();
            ArrayList<Long> topics = new ArrayList<>();
            while (cursor.next()) {
                NativeByteBuffer data = cursor.byteBufferValue(0);
                if (data == null) {
                    continue;
                }
                TLRPC.Message message;
                try {
                    message = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
                } finally {
                    data.reuse();
                }
                if (message == null) {
                    continue;
                }
                // service pushes (pinned, joined, ...) and reactions are not messages of their own
                if (message.action != null && !(message.action instanceof TLGen_MessageAction_messageActionEmpty)) {
                    continue;
                }
                long uid = cursor.longValue(3);
                if (dialogId == 0 && (message.peer_id != null && message.peer_id.channel_id != 0 || DialogObject.isEncryptedDialog(uid))) {
                    continue;
                }
                message.id = cursor.intValue(1);
                message.date = cursor.intValue(2);
                message.dialog_id = uid;
                if (message.id <= 0 || uid == 0) {
                    continue;
                }
                if (message.from_id == null && DialogObject.isUserDialog(uid)) {
                    message.from_id = new TLGen_Peer_peerUser();
                    message.from_id.user_id = uid;
                }
                rows.add(message);
                topics.add(cursor.longValue(4));
            }
            cursor.dispose();
            cursor = null;
            AyuMessagesController ayu = AyuMessagesController.getInstance();
            for (int i = 0; i < rows.size(); i++) {
                TLRPC.Message message = rows.get(i);
                if (existsInChat(db, message.dialog_id, message.id)) {
                    continue; // the chat has the real message, the normal save path handles it
                }
                AyuSavePreferences prefs = new AyuSavePreferences(message, account, message.dialog_id, topics.get(i), message.id, catchTime);
                prefs.setRescued(true);
                ayu.onMessageDeleted(prefs);
                FileLog.d("AyuPushRescue: rescued " + message.id + " of " + message.dialog_id + " from its notification");
            }
        } catch (Throwable e) {
            FileLog.e("AyuPushRescue.rescueFromPushRows", e);
        } finally {
            if (cursor != null) {
                cursor.dispose();
            }
        }
    }

    private static boolean existsInChat(SQLiteDatabase db, long dialogId, int mid) {
        SQLiteCursor cursor = null;
        try {
            cursor = db.queryFinalized(String.format(Locale.US, "SELECT 1 FROM messages_v2 WHERE uid = %d AND mid = %d LIMIT 1", dialogId, mid));
            return cursor.next();
        } catch (Exception e) {
            return false;
        } finally {
            if (cursor != null) {
                cursor.dispose();
            }
        }
    }

    private static void postDeleted(int account, long dialogId, ArrayList<Integer> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(account).postNotificationName(AyuConstants.MESSAGES_DELETED_NOTIFICATION, dialogId, ids));
    }
}

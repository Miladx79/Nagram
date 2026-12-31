/*
 * Keep the notification of a message after its sender deleted it.
 *
 * Base behaviour ported from re:extera (fossSquad/re-extera, GPL-3.0,
 * hooks/notificationmanager/RemoveDeletedMessagesFromNotification.java): while deleted messages of a dialog are
 * being saved, NotificationsController.removeDeletedMessagesFromNotifications leaves that dialog's notification alone.
 *
 * Added here: instead of leaving it untouched, the kept message is marked (MessageObject.ayuNotificationDeletedDate)
 * and the notification is re-posted silently with a "Deleted by sender at HH:MM" line; the notification row
 * (unread_push_messages) is kept so a process restart rebuilds the same notification, and rows that are saved
 * deleted messages are marked again on load.
 */

package com.radolyn.ayugram.messages;

import org.telegram.tlgen.*;

import com.radolyn.ayugram.database.entities.DeletedMessageFull;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;

import java.util.Date;

import xyz.nextalone.nagram.NaConfig;

public final class AyuNotifications {

    private AyuNotifications() {
    }

    public static boolean isKeepEnabled() {
        return NaConfig.INSTANCE.getEnableSaveDeletedMessages().Bool() && NaConfig.INSTANCE.getKeepDeletedNotifications().Bool();
    }

    /** Whether deleted messages of this dialog are saved, so their notification should stay. No blocking lookups. */
    public static boolean shouldKeepFor(int account, long dialogId) {
        if (!isKeepEnabled() || dialogId == 0 || DialogObject.isEncryptedDialog(dialogId)) {
            return false;
        }
        try {
            return com.radolyn.ayugram.AyuSaveExclusions.isSavingAllowedFor(account, dialogId, 0);
        } catch (Throwable e) {
            return false;
        }
    }

    public static boolean shouldKeep(int account, MessageObject messageObject) {
        if (messageObject == null || messageObject.messageOwner == null) {
            return false;
        }
        if (messageObject.isReactionPush || messageObject.isStoryReactionPush || messageObject.isStoryPush || messageObject.isStoryMentionPush) {
            return false;
        }
        if (messageObject.messageOwner.action != null && !(messageObject.messageOwner.action instanceof org.telegram.tgnet.TLGen_MessageAction_messageActionEmpty)) {
            return false;
        }
        return shouldKeepFor(account, messageObject.getDialogId());
    }

    /** Notification text of a kept message: a first line saying it was deleted, then the original text. */
    public static String decorate(MessageObject messageObject, String text) {
        if (text == null || messageObject == null || messageObject.ayuNotificationDeletedDate <= 0 || !isKeepEnabled()) {
            return text;
        }
        String time;
        try {
            time = LocaleController.getInstance().getFormatterDay().format(new Date(messageObject.ayuNotificationDeletedDate * 1000L));
        } catch (Exception e) {
            time = "";
        }
        return "\uD83D\uDDD1 " + LocaleController.formatString(R.string.AyuNotificationDeletedBySender, time) + "\n" + text;
    }

    /** Notification rows loaded at start: mark the ones whose message is a saved deleted message. Storage queue. */
    public static void markIfDeleted(int account, MessageObject messageObject) {
        if (!isKeepEnabled() || messageObject == null || messageObject.messageOwner == null || messageObject.getId() <= 0) {
            return;
        }
        long dialogId = messageObject.getDialogId();
        if (!shouldKeepFor(account, dialogId)) {
            return;
        }
        try {
            long userId = UserConfig.getInstance(account).clientUserId;
            DeletedMessageFull full = AyuMessagesController.getInstance().getMessage(userId, dialogId, messageObject.getId());
            if (full != null && full.message != null) {
                messageObject.ayuNotificationDeletedDate = full.message.entityCreateDate > 0 ? full.message.entityCreateDate : (int) (System.currentTimeMillis() / 1000L);
            }
        } catch (Throwable e) {
            FileLog.e("AyuNotifications.markIfDeleted", e);
        }
    }
}

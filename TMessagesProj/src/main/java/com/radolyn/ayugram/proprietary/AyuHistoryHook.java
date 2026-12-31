package com.radolyn.ayugram.proprietary;

import org.telegram.tlgen.*;

import android.text.TextUtils;
import android.util.Pair;
import android.util.SparseArray;

import androidx.collection.LongSparseArray;

import com.radolyn.ayugram.database.entities.DeletedMessageFull;
import com.radolyn.ayugram.database.entities.DeletedMessageReaction;
import com.radolyn.ayugram.messages.AyuMessagesController;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.TLRPC.MessageReplyHeader;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public abstract class AyuHistoryHook {

    public static void doHookAsync(int currentAccount, long startId, long endId, long dialogId, int limit, long topicId, int loadType, boolean isChannelComment, long threadMessageId, boolean isTopic) {
        MessagesStorage storage = MessagesStorage.getInstance(currentAccount);
        MessagesController messagesController = MessagesController.getInstance(currentAccount);
        storage.getStorageQueue().postRunnable(() -> {
            long clientUserId = UserConfig.getInstance(currentAccount).clientUserId;
            AyuMessagesController ayuController = AyuMessagesController.getInstance();
            LongSparseArray<TLRPC.TL_message> messagesById = new LongSparseArray<>();
            Set<Long> groupIds = new HashSet<>();
            Set<Integer> replyIds = new HashSet<>();
            List<DeletedMessageFull> deletedMessages;

            if (isChannelComment) {
                deletedMessages = ayuController.getThreadMessages(clientUserId, dialogId, threadMessageId, startId, endId, limit);
            } else if (isTopic && topicId != 0) {
                deletedMessages = ayuController.getTopicMessages(clientUserId, dialogId, topicId, startId, endId, limit);
            } else {
                deletedMessages = ayuController.getMessages(clientUserId, dialogId, startId, endId, limit);
            }

            if (deletedMessages.isEmpty()) {
                return;
            }

            ArrayList<Long> usersToLoad = new ArrayList<>();
            ArrayList<Long> chatsToLoad = new ArrayList<>();
            for (DeletedMessageFull deletedMessageFull : deletedMessages) {
                if (hasContent(deletedMessageFull)) {
                    TLRPC.TL_message mappedMessage = map(deletedMessageFull, currentAccount);
                    long groupId = mappedMessage.grouped_id;
                    if (groupId != 0) {
                        groupIds.add(groupId);
                    }
                    MessageReplyHeader replyHeader = mappedMessage.reply_to;
                    if (replyHeader != null) {
                        replyIds.add(replyHeader.reply_to_msg_id);
                    }

                    messagesById.put(mappedMessage.id, mappedMessage);
                    MessagesStorage.addUsersAndChatsFromMessage(mappedMessage, usersToLoad, chatsToLoad, null);
                }
            }

            ArrayList<Long> uniqueGroupIds = new ArrayList<>(groupIds);
            for (DeletedMessageFull groupedMessageFull : ayuController.getMessagesGroupedIn(clientUserId, dialogId, uniqueGroupIds)) {
                if (hasContent(groupedMessageFull)) {
                    if (!messagesById.containsKey(groupedMessageFull.message.messageId)) {
                        TLRPC.TL_message mappedMessage = map(groupedMessageFull, currentAccount);
                        MessageReplyHeader replyHeader = mappedMessage.reply_to;
                        if (replyHeader != null) {
                            replyIds.add(replyHeader.reply_to_msg_id);
                        }
                        messagesById.put(mappedMessage.id, mappedMessage);
                        MessagesStorage.addUsersAndChatsFromMessage(mappedMessage, usersToLoad, chatsToLoad, null);
                    }
                }
            }

            ArrayList<Integer> uniqueReplyIds = new ArrayList<>(replyIds);
            for (DeletedMessageFull replyMessageFull : ayuController.getMessagesByIds(clientUserId, dialogId, uniqueReplyIds)) {
                if (hasContent(replyMessageFull)) {
                    if (!messagesById.containsKey(replyMessageFull.message.messageId)) {
                        TLRPC.TL_message mappedMessage = map(replyMessageFull, currentAccount);
                        messagesById.put(mappedMessage.id, mappedMessage);
                        MessagesStorage.addUsersAndChatsFromMessage(mappedMessage, usersToLoad, chatsToLoad, null);
                    }
                }
            }

            ArrayList<TLGen_User> fetchedUsers = new ArrayList<>();
            ArrayList<TLGen_Chat> fetchedChats = new ArrayList<>();
            try {
                if (!usersToLoad.isEmpty()) {
                    ArrayList<Long> missingUserIds = new ArrayList<>();
                    for (Long userId : usersToLoad) {
                        TLGen_User user = messagesController.getUser(userId);
                        if (user != null) {
                            fetchedUsers.add(user);
                        } else {
                            missingUserIds.add(userId);
                        }
                    }
                    if (!missingUserIds.isEmpty()) {
                        storage.getUsersInternal(missingUserIds, fetchedUsers);
                    }
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
            try {
                if (!chatsToLoad.isEmpty()) {
                    ArrayList<Long> missingChatIds = new ArrayList<>();
                    for (Long chatId : chatsToLoad) {
                        TLGen_Chat chat = messagesController.getChat(chatId);
                        if (chat != null) {
                            fetchedChats.add(chat);
                        } else {
                            missingChatIds.add(chatId);
                        }
                    }
                    if (!missingChatIds.isEmpty()) {
                        storage.getChatsInternal(TextUtils.join(",", missingChatIds), fetchedChats);
                    }
                }
            } catch (Exception e) {
                FileLog.e(e);
            }

            LongSparseArray<TLGen_User> usersById = new LongSparseArray<>();
            LongSparseArray<TLGen_Chat> chatsById = new LongSparseArray<>();
            for (TLGen_User user : fetchedUsers) {
                usersById.put(user.id, user);
            }
            for (TLGen_Chat chat : fetchedChats) {
                chatsById.put(chat.id, chat);
            }

            Comparator<MessageObject> messageComparator = AyuHistoryHook::doHook_compareMessages;
            if (loadType == 1) {
                messageComparator = messageComparator.reversed();
            }

            final ArrayList<MessageObject> messageObjects = new ArrayList<>();
            for (int i = 0; i < messagesById.size(); i++) {
                messageObjects.add(createMessageObject(currentAccount, messagesById.get(messagesById.keyAt(i)), usersById, chatsById, messagesController));
            }

            SparseArray<MessageObject> indexById = new SparseArray<>(messageObjects.size());
            for (MessageObject messageObj : messageObjects) {
                indexById.put(messageObj.getId(), messageObj);
            }
            for (int idx = 0; idx < messageObjects.size(); idx++) {
                MessageObject messageObj = messageObjects.get(idx);
                if (messageObj.messageOwner.reply_to != null) {
                    int replyId = messageObj.messageOwner.reply_to.reply_to_msg_id;
                    MessageObject candidate = indexById.get(replyId);
                    if (candidate != null) {
                        messageObj.messageOwner.replyMessage = candidate.messageOwner;
                        messageObj.replyMessageObject = candidate;
                    }
                }
            }

            messageObjects.sort(messageComparator);

            if (messageObjects.isEmpty()) {
                // every saved row had no content: an empty didReceiveNewMessages crashed ChatActivity (arr.get(0), test20 log)
                return;
            }
            AndroidUtilities.runOnUIThread(() -> {
                // MessagesController.getInstance(currentAccount).updateInterfaceWithMessages(dialogId, messageObjects, 0);
                NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.didReceiveNewMessages, dialogId, messageObjects, false, 0);
                NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.replyMessagesDidLoad, dialogId, messageObjects, null);
            });
        });
    }

    public static Pair<Integer, Integer> getMinAndMaxIds(ArrayList<MessageObject> messages) {
        int minId = ConnectionsManager.DEFAULT_DATACENTER_ID;
        int maxId = Integer.MIN_VALUE;
        for (MessageObject messageObj : messages) {
            if (!messageObj.isSending()) {
                int messageId = messageObj.getId();
                if (messageId < minId) {
                    minId = messageId;
                }
                if (messageId > maxId) {
                    maxId = messageId;
                }
            }
        }
        return new Pair<>(minId, maxId);
    }

    private static int doHook_compareMessages(MessageObject a, MessageObject b) {
        int aId = a.getId();
        int bId = b.getId();
        int aDate = a.messageOwner.date;
        int bDate = b.messageOwner.date;
        if (aId > 0 && bId > 0) {
            return Integer.compare(bId, aId);
        } else if (aId >= 0 || bId >= 0) {
            return Integer.compare(bDate, aDate);
        } else {
            if (aDate != bDate) {
                return Integer.compare(bDate, aDate);
            } else {
                return Integer.compare(aId, bId);
            }
        }
    }

    // ---------------------------------------------------------------- Nagram XF port (AyuGram 2026-10)

    /**
     * Saved deleted messages whose text matches, merged into the in-chat search results.
     *
     * @param topicId when not 0 only that topic is searched
     * @return matches, newest id first; empty on error
     */
    public static ArrayList<MessageObject> searchDeletedMessages(int currentAccount, long dialogId, long topicId, String query, int limit) {
        return searchDeletedMessages(currentAccount, dialogId, topicId, 0, query, Integer.MAX_VALUE, limit, null);
    }

    /**
     * One page of saved deleted messages matching the chat search, newest first.
     *
     * @param senderId    peer id of the "from" filter (user > 0, chat < 0) or 0
     * @param beforeId    only messages with a smaller id (Integer.MAX_VALUE = first page)
     * @param pageInfo    when not null: [0] = rows the query returned, [1] = smallest id among them (the next cursor)
     */
    public static ArrayList<MessageObject> searchDeletedMessages(int currentAccount, long dialogId, long topicId, long senderId, String query, int beforeId, int limit, int[] pageInfo) {
        ArrayList<MessageObject> result = new ArrayList<>();
        if (pageInfo != null) {
            pageInfo[0] = 0;
            pageInfo[1] = beforeId;
        }
        if (dialogId == 0 || senderId == 0 && TextUtils.isEmpty(query)) {
            return result;
        }
        try {
            long clientUserId = UserConfig.getInstance(currentAccount).clientUserId;
            List<DeletedMessageFull> found;
            if (senderId != 0) {
                found = AyuMessagesController.getInstance().searchBySender(clientUserId, dialogId, topicId, senderId, query == null ? "" : query, beforeId, limit);
            } else {
                found = topicId != 0
                        ? AyuMessagesController.getInstance().searchByTextTopic(clientUserId, dialogId, topicId, query, beforeId, limit)
                        : AyuMessagesController.getInstance().searchByText(clientUserId, dialogId, query, beforeId, limit);
            }
            if (found == null || found.isEmpty()) {
                return result;
            }
            if (pageInfo != null) {
                pageInfo[0] = found.size();
                for (DeletedMessageFull full : found) {
                    if (full != null && full.message != null && full.message.messageId < pageInfo[1]) {
                        pageInfo[1] = full.message.messageId;
                    }
                }
            }
            for (DeletedMessageFull full : found) {
                if (!hasContent(full)) {
                    continue;
                }
                try {
                    TLRPC.TL_message msg = map(full, currentAccount);
                    msg.dialog_id = dialogId;
                    MessageObject messageObject = new MessageObject(currentAccount, msg, true, false);
                    messageObject.createStrippedThumb();
                    result.add(messageObject);
                } catch (Exception e) {
                    FileLog.e("AyuHistoryHook.searchDeletedMessages#map", e);
                }
            }
        } catch (Exception e) {
            FileLog.e("AyuHistoryHook.searchDeletedMessages", e);
        }
        return result;
    }

    /** Total number of saved deleted messages {@link #searchDeletedMessages} finds over all pages. */
    public static int countDeletedMessages(int currentAccount, long dialogId, long topicId, long senderId, String query) {
        if (dialogId == 0 || senderId == 0 && TextUtils.isEmpty(query)) {
            return 0;
        }
        try {
            long clientUserId = UserConfig.getInstance(currentAccount).clientUserId;
            return AyuMessagesController.getInstance().countSearch(clientUserId, dialogId, topicId, senderId, query == null ? "" : query);
        } catch (Exception e) {
            FileLog.e("AyuHistoryHook.countDeletedMessages", e);
            return 0;
        }
    }

    /** Nagram XF AyuHistoryPagination.mediaRange: the id range of deleted messages that belongs to this media page. */
    private static int[] mediaRange(int maxId, int minId, int pageMinId, int pageMaxId, boolean edgeReached) {
        boolean open = edgeReached || pageMinId > pageMaxId;
        if (minId != 0) {
            return new int[]{minId, open ? Integer.MAX_VALUE : pageMaxId};
        }
        return new int[]{open ? 0 : pageMinId, maxId == 0 ? Integer.MAX_VALUE : maxId};
    }

    /**
     * Adds saved deleted media to a shared media page (profile Media / Files / Links / Music / Voice tabs):
     * deleted messages in this page's id range whose media type matches the tab.
     *
     * @param type {@code MediaDataController.MEDIA_*}
     */
    public static void injectDeletedMedia(
            int currentAccount, TLGen_messages_Messages messagesRes,
            long dialogId, long topicId, int type, int maxId, int minId, boolean topReached
    ) {
        if (messagesRes == null || messagesRes.messages == null) {
            return;
        }
        try {
            long clientUserId = UserConfig.getInstance(currentAccount).clientUserId;
            AyuMessagesController ayuController = AyuMessagesController.getInstance();

            Set<Integer> existingIds = new HashSet<>();
            int pageMinId = Integer.MAX_VALUE;
            int pageMaxId = Integer.MIN_VALUE;
            for (int i = 0; i < messagesRes.messages.size(); i++) {
                int id = messagesRes.messages.get(i).id;
                existingIds.add(id);
                if (id > 0) {
                    if (id < pageMinId) pageMinId = id;
                    if (id > pageMaxId) pageMaxId = id;
                }
            }

            int[] range = mediaRange(maxId, minId, pageMinId, pageMaxId, topReached);
            if (range[0] > range[1]) {
                return;
            }

            List<DeletedMessageFull> deleted = topicId != 0
                    ? ayuController.getTopicMessages(clientUserId, dialogId, topicId, range[0], range[1], 200)
                    : ayuController.getMessages(clientUserId, dialogId, range[0], range[1], 200);
            if (deleted == null || deleted.isEmpty()) {
                return;
            }

            ArrayList<TLRPC.Message> injected = new ArrayList<>();
            Set<Long> groupIds = new HashSet<>();
            for (DeletedMessageFull full : deleted) {
                if (!hasContent(full) || existingIds.contains(full.message.messageId)) {
                    continue;
                }
                TLRPC.TL_message msg;
                try {
                    msg = map(full, currentAccount);
                } catch (Exception e) {
                    FileLog.e("AyuHistoryHook.injectDeletedMedia#map", e);
                    continue;
                }
                if (MediaDataController.getMediaType(msg) != type) {
                    continue;
                }
                existingIds.add(msg.id);
                injected.add(msg);
                if (msg.grouped_id != 0) {
                    groupIds.add(msg.grouped_id);
                }
            }

            // a whole album is added, or only one of its items shows in the grid
            if (!groupIds.isEmpty()) {
                for (DeletedMessageFull full : ayuController.getMessagesGroupedIn(clientUserId, dialogId, new ArrayList<>(groupIds))) {
                    if (!hasContent(full) || existingIds.contains(full.message.messageId)) {
                        continue;
                    }
                    TLRPC.TL_message msg;
                    try {
                        msg = map(full, currentAccount);
                    } catch (Exception e) {
                        FileLog.e("AyuHistoryHook.injectDeletedMedia#map", e);
                        continue;
                    }
                    if (MediaDataController.getMediaType(msg) != type) {
                        continue;
                    }
                    existingIds.add(msg.id);
                    injected.add(msg);
                }
            }

            if (injected.isEmpty()) {
                return;
            }

            ArrayList<Long> usersToLoad = new ArrayList<>();
            ArrayList<Long> chatsToLoad = new ArrayList<>();
            for (TLRPC.Message msg : injected) {
                msg.dialog_id = dialogId;
                messagesRes.messages.add(msg);
                MessagesStorage.addUsersAndChatsFromMessage(msg, usersToLoad, chatsToLoad, null);
            }
            appendUsersAndChats(currentAccount, messagesRes, usersToLoad, chatsToLoad);

            // the shared media page renders by date, newest first
            messagesRes.messages.sort((a, b) -> {
                int byDate = Integer.compare(b.date, a.date);
                return byDate != 0 ? byDate : Integer.compare(b.id, a.id);
            });
            messagesRes.count = Math.max(messagesRes.count, messagesRes.messages.size());
        } catch (Exception e) {
            FileLog.e("AyuHistoryHook.injectDeletedMedia", e);
        }
    }

    /** Users and chats the injected messages refer to, so the cells have their sender. */
    private static void appendUsersAndChats(
            int currentAccount, TLGen_messages_Messages messagesRes,
            ArrayList<Long> usersToLoad, ArrayList<Long> chatsToLoad
    ) {
        MessagesController messagesController = MessagesController.getInstance(currentAccount);
        Set<Long> existingUsers = new HashSet<>();
        for (int i = 0; i < messagesRes.users.size(); i++) {
            existingUsers.add(messagesRes.users.get(i).id);
        }
        Set<Long> existingChats = new HashSet<>();
        for (int i = 0; i < messagesRes.chats.size(); i++) {
            existingChats.add(messagesRes.chats.get(i).id);
        }
        try {
            for (Long uid : usersToLoad) {
                if (!existingUsers.add(uid)) continue;
                TLGen_User user = messagesController.getUser(uid);
                if (user != null) {
                    messagesRes.users.add(user);
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        try {
            for (Long cid : chatsToLoad) {
                if (!existingChats.add(cid)) continue;
                TLGen_Chat chat = messagesController.getChat(cid);
                if (chat != null) {
                    messagesRes.chats.add(chat);
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static TLRPC.TL_message map(DeletedMessageFull deletedMessageFull, int accountId) {
        TLRPC.Reaction reaction;
        TLRPC.TL_message tlMessage = new TLRPC.TL_message();
        AyuMessageUtils.map(deletedMessageFull.message, tlMessage, accountId);
        List<DeletedMessageReaction> reactionsList = deletedMessageFull.reactions;
        if (reactionsList != null && !reactionsList.isEmpty()) {
            tlMessage.reactions = new TLGen_MessageReactions_messageReactions();
            int orderIndex = 0;
            for (DeletedMessageReaction deletedMessageReaction : deletedMessageFull.reactions) {
                TLRPC.TL_reactionCount reactionCount = new TLRPC.TL_reactionCount();
                reactionCount.count = deletedMessageReaction.count;
                reactionCount.chosen = deletedMessageReaction.selfSelected;
                orderIndex++;
                reactionCount.chosen_order = orderIndex;
                if (deletedMessageReaction.isCustom) {
                    var customEmoji = new TLRPC.TL_reactionCustomEmoji();
                    customEmoji.document_id = deletedMessageReaction.documentId;
                    reaction = customEmoji;
                } else {
                    var emoji = new TLRPC.TL_reactionEmoji();
                    emoji.emoticon = deletedMessageReaction.emoticon;
                    reaction = emoji;
                }
                reactionCount.reaction = reaction;
                tlMessage.reactions.results.add(reactionCount);
            }
        }
        tlMessage.ayuDeleted = true;
        tlMessage.ayuDeletedDate = deletedMessageFull.message.entityCreateDate;
        tlMessage.ayuRescued = (deletedMessageFull.message.ayuFlags & com.radolyn.ayugram.database.entities.DeletedMessage.AYU_FLAG_RESCUED) != 0;
        AyuMessageUtils.mapMedia(deletedMessageFull.message, tlMessage, accountId);
        return tlMessage;
    }

    private static MessageObject createMessageObject(int currentAccount, TLRPC.TL_message message, LongSparseArray<TLGen_User> usersById, LongSparseArray<TLGen_Chat> chatsById, MessagesController messagesController) {
        MessageObject messageObj = new MessageObject(currentAccount, message, usersById, chatsById, false, true);
        messageObj.setIsRead();
        messageObj.setContentIsRead();
        return messageObj;
    }

    /**
     * Nagram XF (Keeperorowner/NagramXF AyuHistoryHook.loadDeletedRepliesForLoad, GPL-3.0): reply targets that only
     * exist in the deleted-messages table, so a reply to a deleted message shows the saved original.
     */
    public static ArrayList<TLRPC.Message> loadDeletedRepliesForLoad(int currentAccount, long dialogId, List<Integer> messageIds) {
        ArrayList<TLRPC.Message> result = new ArrayList<>();
        if (messageIds == null || messageIds.isEmpty() || dialogId == 0
                || !xyz.nextalone.nagram.NaConfig.INSTANCE.getEnableSaveDeletedMessages().Bool()) {
            return result;
        }
        try {
            long clientUserId = UserConfig.getInstance(currentAccount).clientUserId;
            List<DeletedMessageFull> found = AyuMessagesController.getInstance().getMessagesByIds(clientUserId, dialogId, new ArrayList<>(messageIds));
            if (found == null || found.isEmpty()) {
                return result;
            }
            Set<Integer> seen = new HashSet<>();
            for (DeletedMessageFull full : found) {
                if (!hasContent(full)) {
                    continue;
                }
                try {
                    TLRPC.TL_message msg = map(full, currentAccount);
                    if (msg.dialog_id == 0) {
                        msg.dialog_id = dialogId;
                    }
                    if (seen.add(msg.id)) {
                        result.add(msg);
                    }
                } catch (Exception e) {
                    FileLog.e("AyuHistoryHook.loadDeletedRepliesForLoad", e);
                }
            }
        } catch (Exception e) {
            FileLog.e("AyuHistoryHook.loadDeletedRepliesForLoad", e);
        }
        return result;
    }

    /** Nagram XF AyuHistoryHook.findDeletedReply: one deleted message by id as a MessageObject (UI side reply fallback), or null. */
    public static MessageObject findDeletedReply(int currentAccount, long dialogId, int messageId) {
        if (messageId == 0) {
            return null;
        }
        try {
            long clientUserId = UserConfig.getInstance(currentAccount).clientUserId;
            DeletedMessageFull full = AyuMessagesController.getInstance().getMessage(clientUserId, dialogId, messageId);
            if (!hasContent(full)) {
                return null;
            }
            return new MessageObject(currentAccount, map(full, currentAccount), false, false);
        } catch (Exception e) {
            FileLog.e("AyuHistoryHook.findDeletedReply", e);
            return null;
        }
    }

    private static boolean hasContent(DeletedMessageFull messageFull) {
        return messageFull != null && messageFull.message != null && (!TextUtils.isEmpty(messageFull.message.text) || !TextUtils.isEmpty(messageFull.message.mediaPath) || messageFull.message.documentSerialized != null);
    }
}

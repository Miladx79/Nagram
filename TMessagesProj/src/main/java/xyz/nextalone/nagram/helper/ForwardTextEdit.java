package xyz.nextalone.nagram.helper;

import android.graphics.Paint;

import org.telegram.messenger.MessageObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.ChatActivityEnterView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.function.BooleanSupplier;

public class ForwardTextEdit {

    public static MessageObject getEditableMessage(ArrayList<MessageObject> messages) {
        if (messages == null || messages.isEmpty()) {
            return null;
        }
        long groupId = messages.get(0) != null ? messages.get(0).getGroupIdForUse() : 0;
        boolean album = messages.size() > 1;
        MessageObject captionCarrier = null;
        for (int i = 0; i < messages.size(); i++) {
            MessageObject message = messages.get(i);
            if (message == null || message.messageOwner == null) {
                return null;
            }
            if (album && message.getGroupIdForUse() != groupId) {
                return null;
            }
            if (!isTextCarrier(message)) {
                return null;
            }
            if (captionCarrier == null && message.caption != null) {
                captionCarrier = message;
            }
        }
        if (!album) {
            return messages.get(0);
        }
        if (groupId == 0) {
            return null;
        }
        return captionCarrier != null ? captionCarrier : messages.get(0);
    }

    private static boolean isTextCarrier(MessageObject message) {
        if (message.isPoll() || message.isTodo() || message.isLocation() || message.isLiveLocation() || message.isGame() || message.isInvoice() || message.isStoryMedia() || message.isVoiceOnce() || message.isRoundOnce() || message.isSticker() || message.isAnimatedSticker() || message.isVoice()) {
            return false;
        }
        if (message.messageOwner != null && message.messageOwner.rich_message != null) {
            return false;
        }
        return message.type == MessageObject.TYPE_TEXT || message.isAnimatedEmoji() || message.isPhoto() || message.isVideo() || message.isRoundVideo() || message.getDocument() != null || message.caption != null;
    }

    public static boolean isTextOnlyMessage(MessageObject message) {
        return message.type == MessageObject.TYPE_TEXT || message.isAnimatedEmoji();
    }

    public static boolean isRichMessage(MessageObject message) {
        return message != null && message.messageOwner != null && message.messageOwner.rich_message != null;
    }

    public static CharSequence getForwardText(MessageObject editableMessage) {
        CharSequence text = ChatActivity.getMessageCaption(editableMessage, null, null);
        if (text == null && isTextOnlyMessage(editableMessage)) {
            text = ChatActivity.getMessageContent(editableMessage, 0, false);
        }
        return text;
    }

    /**
     * The text for the edit field, with the message's formatting as editable spans (bold, italic, underline, strike,
     * spoiler, code, pre, quotes, links, mentions, custom emoji), built from the message's entities the same way
     * Telegram's message editor does (ChatActivityEnterView.setEditingMessageObject / applyMessageEntities).
     * The rendered bubble text (MessageObject.caption / messageText) carries display spans that the editor and
     * MediaDataController.getEntities do not read back, which is why its formatting was lost after editing.
     */
    public static CharSequence getForwardTextForEditing(MessageObject editableMessage, Paint.FontMetricsInt fontMetricsInt) {
        if (editableMessage == null || editableMessage.messageOwner == null) {
            return getForwardText(editableMessage);
        }
        final CharSequence shown = ChatActivity.getMessageCaption(editableMessage, null, null);
        final CharSequence base;
        if (shown != null && shown == editableMessage.caption) {
            base = editableMessage.caption;
        } else if (shown == null && isTextOnlyMessage(editableMessage)) {
            base = editableMessage.messageText;
        } else {
            // restriction reason, voice transcription: not the message's own text, no entities to apply
            return getForwardText(editableMessage);
        }
        if (base == null) {
            return null;
        }
        return ChatActivityEnterView.applyMessageEntities(copyEntitiesForEditing(editableMessage.messageOwner.entities), base, fontMetricsInt);
    }

    /** applyMessageEntities sorts the list and may lengthen mention entities; keep the message's own entities untouched. */
    private static ArrayList<TLRPC.MessageEntity> copyEntitiesForEditing(ArrayList<TLRPC.MessageEntity> entities) {
        ArrayList<TLRPC.MessageEntity> result = new ArrayList<>();
        if (entities == null) {
            return result;
        }
        for (TLRPC.MessageEntity entity : entities) {
            if (entity instanceof TLRPC.TL_messageEntityMentionName) {
                TLRPC.TL_messageEntityMentionName copy = new TLRPC.TL_messageEntityMentionName();
                copy.offset = entity.offset;
                copy.length = entity.length;
                copy.user_id = ((TLRPC.TL_messageEntityMentionName) entity).user_id;
                result.add(copy);
            } else if (entity instanceof TLRPC.TL_inputMessageEntityMentionName) {
                TLRPC.TL_inputMessageEntityMentionName copy = new TLRPC.TL_inputMessageEntityMentionName();
                copy.offset = entity.offset;
                copy.length = entity.length;
                copy.user_id = ((TLRPC.TL_inputMessageEntityMentionName) entity).user_id;
                result.add(copy);
            } else if (entity != null) {
                result.add(entity);
            }
        }
        return result;
    }

    /** Whether two entity lists (from MediaDataController.getEntities) describe the same formatting. */
    public static boolean sameEntities(ArrayList<TLRPC.MessageEntity> a, ArrayList<TLRPC.MessageEntity> b) {
        final ArrayList<String> ka = entityKeys(a);
        final ArrayList<String> kb = entityKeys(b);
        return ka.equals(kb);
    }

    private static ArrayList<String> entityKeys(ArrayList<TLRPC.MessageEntity> entities) {
        ArrayList<String> keys = new ArrayList<>();
        if (entities == null) {
            return keys;
        }
        for (TLRPC.MessageEntity entity : entities) {
            if (entity == null) {
                continue;
            }
            long userId = 0;
            if (entity instanceof TLRPC.TL_inputMessageEntityMentionName && ((TLRPC.TL_inputMessageEntityMentionName) entity).user_id != null) {
                userId = ((TLRPC.TL_inputMessageEntityMentionName) entity).user_id.user_id;
            } else if (entity instanceof TLRPC.TL_messageEntityMentionName) {
                userId = ((TLRPC.TL_messageEntityMentionName) entity).user_id;
            }
            long documentId = entity instanceof TLRPC.TL_messageEntityCustomEmoji ? ((TLRPC.TL_messageEntityCustomEmoji) entity).document_id : 0;
            keys.add(entity.getClass().getName() + "|" + entity.offset + "|" + entity.length + "|" + entity.url + "|" + entity.language
                    + "|" + entity.collapsed + "|" + userId + "|" + documentId);
        }
        Collections.sort(keys);
        return keys;
    }

    public static boolean hasForwardTextChanged(String newText, MessageObject editableMessage) {
        CharSequence original = getForwardText(editableMessage);
        String originalText = original != null ? original.toString() : "";
        return !originalText.equals(newText);
    }

    public static boolean withEditedText(MessageObject editableMessage, String newText, ArrayList<TLRPC.MessageEntity> entities, BooleanSupplier sendAction) {
        String originalMessage = editableMessage.messageOwner.message;
        ArrayList<TLRPC.MessageEntity> originalEntities = editableMessage.messageOwner.entities;
        CharSequence originalCaption = editableMessage.caption;
        CharSequence originalMessageText = editableMessage.messageText;
        try {
            editableMessage.messageOwner.message = newText;
            editableMessage.messageOwner.entities = entities;
            editableMessage.caption = newText != null && newText.length() > 0 ? newText : null;
            editableMessage.messageText = newText != null ? newText : "";
            return sendAction.getAsBoolean();
        } finally {
            editableMessage.messageOwner.message = originalMessage;
            editableMessage.messageOwner.entities = originalEntities;
            editableMessage.caption = originalCaption;
            editableMessage.messageText = originalMessageText;
        }
    }
}

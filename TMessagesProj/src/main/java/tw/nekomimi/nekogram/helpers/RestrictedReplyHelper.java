package tw.nekomimi.nekogram.helpers;

import org.telegram.tlgen.*;

import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ChatActivity;

import java.util.List;

import xyz.nextalone.nagram.NaConfig;

/**
 * Port of restricted-quote-reply: the server rejects a reply in another chat to a message of a
 * protected chat, so with "Copy & save in restricted chats" the quote goes in as a bold title + blockquote.
 */
public final class RestrictedReplyHelper {

    private RestrictedReplyHelper() {
    }

    /** Real protection flag of the message's source, ignoring Nagram's override. */
    public static boolean isSourceNoForwards(MessagesController controller, MessageObject msg) {
        if (msg == null || msg.messageOwner == null) return false;
        if (msg.messageOwner.noforwards) return true;
        long dialogId = msg.getDialogId();
        if (dialogId < 0) {
            return controller.isChatNoForwards(controller.getChat(-dialogId));
        }
        return controller.isUserNoForwards(dialogId);
    }

    /** @return the text to put before the message, or null when the reply can go out normally. */
    public static String restrictedReplyPrefix(int account, ChatActivity.ReplyQuote quote, long peer, List<TLRPC.MessageEntity> entities) {
        if (quote == null || quote.message == null) return null;
        MessageObject source = quote.message;
        if (!NaConfig.INSTANCE.getForceCopy().Bool() || source.getDialogId() == peer) return null;
        MessagesController controller = MessagesController.getInstance(account);
        if (!isSourceNoForwards(controller, source)) return null;
        String text = quote.text != null && quote.text.length() > 0 ? quote.text : (source.messageText != null ? source.messageText.toString() : "");
        String title;
        if (source.getDialogId() < 0) {
            TLGen_Chat chat = controller.getChat(-source.getDialogId());
            title = chat != null && chat.title != null ? chat.title : "";
        } else {
            title = UserObject.getUserName(controller.getUser(source.getDialogId()));
            if (title == null) title = "";
        }
        if (text.isEmpty() && title.isEmpty()) return "";
        String header = title.isEmpty() ? "" : title + "\n";
        String body = text.isEmpty() ? "" : text + "\n";
        String prefix = header + body;
        for (TLRPC.MessageEntity e : entities) {
            e.offset += prefix.length();
        }
        TLRPC.TL_messageEntityBlockquote quoteEntity = new TLRPC.TL_messageEntityBlockquote();
        quoteEntity.offset = 0;
        quoteEntity.length = header.length() + text.length();
        entities.add(0, quoteEntity);
        if (!title.isEmpty()) {
            TLRPC.TL_messageEntityBold bold = new TLRPC.TL_messageEntityBold();
            bold.offset = 0;
            bold.length = title.length();
            entities.add(1, bold);
        }
        return prefix;
    }
}

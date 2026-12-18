package tw.nekomimi.nekogram.helpers;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;

import java.util.Collection;

import xyz.nextalone.nagram.NaConfig;

/**
 * N-Settings > Chat > Forward with share sheet: the Forward button of selected messages (chat top bar and bottom bar),
 * the media viewer, shared media and search results opens the share sheet (ShareAlert) instead of the full-screen
 * "Forward to..." chat picker. Off: the stock picker.
 */
public final class ForwardShareSheetHelper {

    private ForwardShareSheetHelper() {
    }

    public static boolean isEnabled() {
        return NaConfig.INSTANCE.getForwardWithShareSheet().Bool();
    }

    /**
     * Whether the share sheet may forward these messages. Anything it does not handle like the stock picker keeps the
     * stock "Forward to..." screen, so it behaves exactly as before: protected chats and messages (also when they can
     * only be forwarded as copies), messages kept after deletion, paid media, scheduled messages, secret chats, invoices.
     */
    public static boolean canUse(int account, Collection<MessageObject> messages) {
        return canUse(account, messages, false);
    }

    /**
     * r13: {@code asCopies} = the caller already checked that the stock forward would send these messages as copies
     * (Ayu Forward / Forward protected messages as copies, ChatActivity.canCopyForwardSelected). Then protected chats and
     * messages and messages kept after deletion may use the share sheet too: it sends through the same
     * SendMessagesHelper.sendMessage, which copies them (NoQuoteForwardHelper) exactly like the "Forward to..." screen.
     */
    public static boolean canUse(int account, Collection<MessageObject> messages, boolean asCopies) {
        if (!isEnabled() || messages == null || messages.isEmpty()) {
            return false;
        }
        final MessagesController controller = MessagesController.getInstance(account);
        for (MessageObject messageObject : messages) {
            if (messageObject == null || messageObject.messageOwner == null) {
                return false;
            }
            if (messageObject.scheduled || !asCopies && (messageObject.messageOwner.noforwards || messageObject.isAyuDeleted())
                    || messageObject.hasRevealedExtendedMedia() || messageObject.isInvoice()) {
                return false;
            }
            final long dialogId = messageObject.getDialogId();
            if (DialogObject.isEncryptedDialog(dialogId) || !asCopies && controller.isPeerNoForwards(dialogId)) {
                return false;
            }
        }
        return true;
    }
}

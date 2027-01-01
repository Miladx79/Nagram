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

    // r31: Forward Pro entry points (entinyGram "Forward buttons"); the old single switch was split into these
    public static final int ENTRY_SELECTION_BOTTOM = 1;
    public static final int ENTRY_SELECTION_TOP = 2;
    public static final int ENTRY_PROFILE = 3;
    public static final int ENTRY_SEARCH = 4;
    public static final int ENTRY_MEDIA_VIEWER = 5;

    /** Whether Forward Pro (the master switch) is on. */
    public static boolean isProEnabled() {
        return NaConfig.INSTANCE.getForwardProEnabled().Bool();
    }

    public static boolean isEnabled(int entry) {
        if (!isProEnabled()) {
            return false;
        }
        NaConfig c = NaConfig.INSTANCE;
        switch (entry) {
            case ENTRY_SELECTION_BOTTOM: return c.getForwardProSelectionBottom().Bool();
            case ENTRY_SELECTION_TOP: return c.getForwardProSelectionTop().Bool();
            case ENTRY_PROFILE: return c.getForwardProProfile().Bool();
            case ENTRY_SEARCH: return c.getForwardProSearch().Bool();
            case ENTRY_MEDIA_VIEWER: return c.getForwardProMediaViewer().Bool();
        }
        return false;
    }

    /** Message menu Forward (ForwardViaShareSheet, "Message menu" on the Forward Pro page). */
    public static boolean isMenuEnabled() {
        return isProEnabled() && NaConfig.INSTANCE.getForwardViaShareSheet().Bool();
    }

    /**
     * Whether the share sheet may forward these messages. Anything it does not handle like the stock picker keeps the
     * stock "Forward to..." screen, so it behaves exactly as before: protected chats and messages (also when they can
     * only be forwarded as copies), messages kept after deletion, paid media, scheduled messages, secret chats, invoices.
     */
    public static boolean canUse(int account, Collection<MessageObject> messages) {
        return canUse(account, messages, false);
    }

    public static boolean canUse(int entry, int account, Collection<MessageObject> messages) {
        return isEnabled(entry) && canUseMessages(account, messages, false);
    }

    /**
     * r13: {@code asCopies} = the caller already checked that the stock forward would send these messages as copies
     * (Ayu Forward / Forward protected messages as copies, ChatActivity.canCopyForwardSelected). Then protected chats and
     * messages and messages kept after deletion may use the share sheet too: it sends through the same
     * SendMessagesHelper.sendMessage, which copies them (NoQuoteForwardHelper) exactly like the "Forward to..." screen.
     */
    public static boolean canUse(int account, Collection<MessageObject> messages, boolean asCopies) {
        return canUseMessages(account, messages, asCopies);
    }

    private static boolean canUseMessages(int account, Collection<MessageObject> messages, boolean asCopies) {
        if (messages == null || messages.isEmpty()) {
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

package tw.nekomimi.nekogram.menu.forward;

import android.text.TextUtils;

import org.telegram.messenger.MessageObject;
import org.telegram.ui.ChatActivity;

// Ported from NagramX (tw.nekomimi.nekogram.menu.forward), GPL-3.0
public class ForwardItem {
    // the plain forward, first item of the Forward menu when it opens from a Forward button (not from the message menu)
    public static final int ID_FORWARD = ChatActivity.OPTION_FORWARD;
    public static final int ID_FORWARD_NOQUOTE = ChatActivity.nkbtn_forward_noquote;
    public static final int ID_FORWARD_NOCAPTION = ChatActivity.nkbtn_forward_nocaption;
    // Nagram: "Add to Saved Messages" lives here too
    public static final int ID_SAVE_MESSAGE = ChatActivity.nkbtn_savemessage;

    public static boolean hasCaption(MessageObject selectedObject, MessageObject.GroupedMessages selectedObjectGroup) {
        if (hasCaption(selectedObject)) {
            return true;
        } else if (selectedObjectGroup != null && selectedObjectGroup.messages != null) {
            return hasCaption(selectedObjectGroup.messages);
        }
        return false;
    }

    /** Whether any of the messages (e.g. the selected ones) has a caption. */
    public static boolean hasCaption(Iterable<MessageObject> messages) {
        if (messages != null) {
            for (MessageObject messageObject : messages) {
                if (hasCaption(messageObject)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasCaption(MessageObject messageObject) {
        return messageObject != null && !TextUtils.isEmpty(messageObject.caption);
    }
}

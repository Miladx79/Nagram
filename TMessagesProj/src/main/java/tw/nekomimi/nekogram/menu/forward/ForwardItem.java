package tw.nekomimi.nekogram.menu.forward;

import android.text.TextUtils;

import org.telegram.messenger.MessageObject;
import org.telegram.ui.ChatActivity;

// Ported from NagramX (tw.nekomimi.nekogram.menu.forward), GPL-3.0
public class ForwardItem {
    public static final int ID_FORWARD_NOQUOTE = ChatActivity.nkbtn_forward_noquote;
    public static final int ID_FORWARD_NOCAPTION = ChatActivity.nkbtn_forward_nocaption;
    // Nagram: "Add to Saved Messages" lives here too
    public static final int ID_SAVE_MESSAGE = ChatActivity.nkbtn_savemessage;

    public static boolean hasCaption(MessageObject selectedObject, MessageObject.GroupedMessages selectedObjectGroup) {
        if (selectedObject != null && !TextUtils.isEmpty(selectedObject.caption)) {
            return true;
        } else if (selectedObjectGroup != null && selectedObjectGroup.messages != null) {
            for (MessageObject messageObject : selectedObjectGroup.messages) {
                if (messageObject != null && !TextUtils.isEmpty(messageObject.caption)) {
                    return true;
                }
            }
        }
        return false;
    }
}

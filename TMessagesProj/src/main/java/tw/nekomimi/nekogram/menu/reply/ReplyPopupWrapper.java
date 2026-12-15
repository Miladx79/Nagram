package tw.nekomimi.nekogram.menu.reply;

import static org.telegram.messenger.LocaleController.getString;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.PopupSwipeBackLayout;

/**
 * Reply submenu of the message menu (long press on Reply): reply in private chat, reply in another chat.
 * Ported from NagramX, GPL-3.0 ("Reply in Another Chat" added for Nagram).
 */
public class ReplyPopupWrapper {

    public ActionBarPopupWindow.ActionBarPopupWindowLayout windowLayout;
    public int itemCount;

    public ReplyPopupWrapper(ChatActivity fragment, boolean allowReplyPrivate, boolean allowReplyAnotherChat, PopupSwipeBackLayout swipeBackLayout, ActionBarMenuItem.ActionBarMenuItemDelegate delegate, Theme.ResourcesProvider resourcesProvider) {
        var context = fragment.getParentActivity();
        windowLayout = new ActionBarPopupWindow.ActionBarPopupWindowLayout(context, 0, resourcesProvider, ActionBarPopupWindow.ActionBarPopupWindowLayout.FLAG_USE_SWIPEBACK);
        windowLayout.setFitItems(true);

        if (swipeBackLayout != null) {
            var backItem = ActionBarMenuItem.addItem(windowLayout, R.drawable.msg_arrow_back, getString(R.string.Back), false, resourcesProvider);
            backItem.setOnClickListener(view -> swipeBackLayout.closeForeground());

            ActionBarMenuItem.addColoredGap(windowLayout, resourcesProvider);
        }

        if (allowReplyPrivate) {
            var item = ActionBarMenuItem.addItem(false, false, windowLayout, R.drawable.menu_reply, getString(R.string.ReplyInPrivate), false, resourcesProvider);
            item.setOnClickListener(view -> delegate.onItemClick(ReplyItem.ID_REPLY_PRIVATE));
            itemCount++;
        }
        if (allowReplyAnotherChat) {
            var item = ActionBarMenuItem.addItem(false, false, windowLayout, R.drawable.msg_forward_replace, getString(R.string.ReplyToAnotherChat), false, resourcesProvider);
            item.setOnClickListener(view -> delegate.onItemClick(ReplyItem.ID_REPLY_ANOTHER_CHAT));
            itemCount++;
        }
    }
}

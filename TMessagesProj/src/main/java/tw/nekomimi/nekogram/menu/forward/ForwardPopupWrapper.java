package tw.nekomimi.nekogram.menu.forward;

import static org.telegram.messenger.LocaleController.getString;

import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.PopupSwipeBackLayout;

/**
 * Forward submenu of the message menu (long press on Forward): without quote, without caption, to Saved Messages.
 * Ported from NagramX, GPL-3.0 (Saved Messages added for Nagram). The items come from {@link ForwardMenu}.
 */
public class ForwardPopupWrapper {

    public ActionBarPopupWindow.ActionBarPopupWindowLayout windowLayout;

    public ForwardPopupWrapper(ChatActivity fragment, MessageObject selectedObject, MessageObject.GroupedMessages selectedObjectGroup, boolean canSaveToSaved, PopupSwipeBackLayout swipeBackLayout, ActionBarMenuItem.ActionBarMenuItemDelegate delegate, Theme.ResourcesProvider resourcesProvider) {
        var context = fragment.getParentActivity();
        windowLayout = new ActionBarPopupWindow.ActionBarPopupWindowLayout(context, 0, resourcesProvider, ActionBarPopupWindow.ActionBarPopupWindowLayout.FLAG_USE_SWIPEBACK);
        windowLayout.setFitItems(true);

        if (swipeBackLayout != null) {
            var backItem = ActionBarMenuItem.addItem(windowLayout, R.drawable.msg_arrow_back, getString(R.string.Back), false, resourcesProvider);
            backItem.setOnClickListener(view -> swipeBackLayout.closeForeground());

            ActionBarMenuItem.addColoredGap(windowLayout, resourcesProvider);
        }

        ForwardMenu.fill(false, ForwardItem.hasCaption(selectedObject, selectedObjectGroup), canSaveToSaved, (id, iconResId, iconDrawable, text) -> {
            var item = ActionBarMenuItem.addItem(false, false, windowLayout, iconResId, iconDrawable, text, false, resourcesProvider);
            item.setOnClickListener(view -> delegate.onItemClick(id));
        });
    }
}

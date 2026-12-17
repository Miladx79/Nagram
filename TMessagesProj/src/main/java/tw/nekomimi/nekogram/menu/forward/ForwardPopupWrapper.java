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
 * Ported from NagramX, GPL-3.0 (Saved Messages added for Nagram).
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

        var noQuote = ActionBarMenuItem.addItem(false, false, windowLayout, 0, new ForwardDrawable(ForwardItem.ID_FORWARD_NOQUOTE), getString(R.string.NoQuoteForward), false, resourcesProvider);
        noQuote.setOnClickListener(view -> delegate.onItemClick(ForwardItem.ID_FORWARD_NOQUOTE));

        if (ForwardItem.hasCaption(selectedObject, selectedObjectGroup)) {
            var noCaption = ActionBarMenuItem.addItem(false, false, windowLayout, 0, new ForwardDrawable(ForwardItem.ID_FORWARD_NOCAPTION), getString(R.string.NoCaptionForward), false, resourcesProvider);
            noCaption.setOnClickListener(view -> delegate.onItemClick(ForwardItem.ID_FORWARD_NOCAPTION));
        }

        if (canSaveToSaved) {
            var save = ActionBarMenuItem.addItem(false, false, windowLayout, R.drawable.msg_saved, getString(R.string.AddToSavedMessages), false, resourcesProvider);
            save.setOnClickListener(view -> delegate.onItemClick(ForwardItem.ID_SAVE_MESSAGE));
        }
    }
}

package tw.nekomimi.nekogram.menu.copy;

import static org.telegram.messenger.LocaleController.getString;

import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.PopupSwipeBackLayout;

import java.util.Set;

/**
 * Copy submenu of the message menu (long press on Copy): copy link, copy photo, copy photo as sticker.
 * Ported from NagramX, GPL-3.0. {@code available} holds the options the message menu offers for this
 * message before the user's hidden items are removed, so a link hidden from the main menu stays reachable here.
 */
public class CopyPopupWrapper {

    public ActionBarPopupWindow.ActionBarPopupWindowLayout windowLayout;
    public int itemCount;

    public CopyPopupWrapper(ChatActivity fragment, MessageObject selectedObject, int fromOption, Set<Integer> available, PopupSwipeBackLayout swipeBackLayout, ActionBarMenuItem.ActionBarMenuItemDelegate delegate, Theme.ResourcesProvider resourcesProvider) {
        var context = fragment.getParentActivity();
        windowLayout = new ActionBarPopupWindow.ActionBarPopupWindowLayout(context, 0, resourcesProvider, ActionBarPopupWindow.ActionBarPopupWindowLayout.FLAG_USE_SWIPEBACK);
        windowLayout.setFitItems(true);

        if (swipeBackLayout != null) {
            var backItem = ActionBarMenuItem.addItem(windowLayout, R.drawable.msg_arrow_back, getString(R.string.Back), false, resourcesProvider);
            backItem.setOnClickListener(view -> swipeBackLayout.closeForeground());

            ActionBarMenuItem.addColoredGap(windowLayout, resourcesProvider);
        }

        boolean isPhoto = selectedObject != null && selectedObject.isPhoto();
        boolean isBlurred = selectedObject == null || selectedObject.needDrawBluredPreview();

        for (int id : CopyItem.ITEM_IDS) {
            if (fromOption == id) continue;
            boolean isPhotoItem = id == CopyItem.ID_COPY_PHOTO || id == CopyItem.ID_COPY_PHOTO_AS_STICKER;
            if (isPhotoItem) {
                if (!isPhoto || isBlurred) continue;
            } else if (available == null || !available.contains(id)) {
                continue;
            }
            var item = ActionBarMenuItem.addItem(false, false, windowLayout, isPhotoItem ? R.drawable.msg_copy_photo : R.drawable.msg_link, CopyItem.title(id), false, resourcesProvider);
            item.setOnClickListener(view -> delegate.onItemClick(id));
            itemCount++;
        }
    }
}

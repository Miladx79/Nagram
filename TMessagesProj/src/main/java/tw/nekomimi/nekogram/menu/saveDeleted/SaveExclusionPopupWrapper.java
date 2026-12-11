package tw.nekomimi.nekogram.menu.saveDeleted;

import static org.telegram.messenger.LocaleController.getString;

import com.radolyn.ayugram.AyuSaveExclusions;

import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.PopupSwipeBackLayout;

/** Per-chat "Save Deleted" rule: Default / Exclude (never save) / Always save. {@code dialogId} is signed. */
public class SaveExclusionPopupWrapper {

    private final long dialogId;
    private final ActionBarMenuSubItem defaultItem;
    private final ActionBarMenuSubItem exclusionItem;
    private final ActionBarMenuSubItem alwaysItem;
    public ActionBarPopupWindow.ActionBarPopupWindowLayout windowLayout;

    public SaveExclusionPopupWrapper(BaseFragment fragment, PopupSwipeBackLayout swipeBackLayout, long dialogId, Theme.ResourcesProvider resourcesProvider) {
        var context = fragment.getParentActivity();
        windowLayout = new ActionBarPopupWindow.ActionBarPopupWindowLayout(context, 0, resourcesProvider, ActionBarPopupWindow.ActionBarPopupWindowLayout.FLAG_USE_SWIPEBACK);
        windowLayout.setFitItems(true);
        this.dialogId = dialogId;

        if (swipeBackLayout != null) {
            var backItem = ActionBarMenuItem.addItem(windowLayout, R.drawable.msg_arrow_back, getString(R.string.Back), false, resourcesProvider);
            backItem.setOnClickListener(view -> swipeBackLayout.closeForeground());
            windowLayout.addView(new ActionBarPopupWindow.GapView(windowLayout.getContext(), resourcesProvider), org.telegram.ui.Components.LayoutHelper.createLinear(org.telegram.ui.Components.LayoutHelper.MATCH_PARENT, 8));
        }

        defaultItem = ActionBarMenuItem.addItem(windowLayout, 0, getString(R.string.Default), true, resourcesProvider);
        defaultItem.setOnClickListener(view -> set(AyuSaveExclusions.TYPE_DEFAULT));

        exclusionItem = ActionBarMenuItem.addItem(windowLayout, 0, getString(R.string.SaveDeletedExcluded), true, resourcesProvider);
        exclusionItem.setOnClickListener(view -> set(AyuSaveExclusions.TYPE_NEVER));

        alwaysItem = ActionBarMenuItem.addItem(windowLayout, 0, getString(R.string.SaveDeletedAlways), true, resourcesProvider);
        alwaysItem.setOnClickListener(view -> set(AyuSaveExclusions.TYPE_ALWAYS));

        updateItems();
    }

    private void set(int type) {
        AyuSaveExclusions.setChatSavingType(dialogId, type);
        updateItems();
    }

    public void updateItems() {
        int type = AyuSaveExclusions.getChatSavingType(dialogId);
        defaultItem.setChecked(type == AyuSaveExclusions.TYPE_DEFAULT);
        exclusionItem.setChecked(type == AyuSaveExclusions.TYPE_NEVER);
        alwaysItem.setChecked(type == AyuSaveExclusions.TYPE_ALWAYS);
    }
}

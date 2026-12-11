package tw.nekomimi.nekogram.menu.ghostmode;

import static org.telegram.messenger.LocaleController.getString;

import com.radolyn.ayugram.utils.AyuGhostPreferences;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.PopupSwipeBackLayout;

import xyz.nextalone.nagram.helper.GhostExtrasHelper;

public class GhostModeExclusionPopupWrapper {

    private final long chatId;
    private final ActionBarMenuSubItem defaultItem;
    private final ActionBarMenuSubItem readExclusionItem;
    private final ActionBarMenuSubItem typingExclusionItem;
    // per-chat "Live" exception for anonymous video chat / live stream viewing
    private final ActionBarMenuSubItem[] liveItems = new ActionBarMenuSubItem[3];
    public ActionBarPopupWindow.ActionBarPopupWindowLayout windowLayout;

    public GhostModeExclusionPopupWrapper(BaseFragment fragment, PopupSwipeBackLayout swipeBackLayout, long chatId, Theme.ResourcesProvider resourcesProvider) {
        this(fragment, swipeBackLayout, chatId, resourcesProvider, false, false);
    }

    /**
     * @param withLive  add the Live exception rows (group / channel chats)
     * @param liveOnly  only the Live rows (channels, where read/typing exceptions are not offered)
     */
    public GhostModeExclusionPopupWrapper(BaseFragment fragment, PopupSwipeBackLayout swipeBackLayout, long chatId, Theme.ResourcesProvider resourcesProvider, boolean withLive, boolean liveOnly) {
        var context = fragment.getParentActivity();
        windowLayout = new ActionBarPopupWindow.ActionBarPopupWindowLayout(context, 0, resourcesProvider, ActionBarPopupWindow.ActionBarPopupWindowLayout.FLAG_USE_SWIPEBACK);
        windowLayout.setFitItems(true);
        this.chatId = chatId;

        if (swipeBackLayout != null) {
            var backItem = ActionBarMenuItem.addItem(windowLayout, R.drawable.msg_arrow_back, getString(R.string.Back), false, resourcesProvider);
            backItem.setOnClickListener(view -> swipeBackLayout.closeForeground());
            windowLayout.addView(new ActionBarPopupWindow.GapView(windowLayout.getContext(), resourcesProvider), org.telegram.ui.Components.LayoutHelper.createLinear(org.telegram.ui.Components.LayoutHelper.MATCH_PARENT, 8));
        }

        if (liveOnly) {
            defaultItem = null;
            readExclusionItem = null;
            typingExclusionItem = null;
            addLiveItems(resourcesProvider, chatId, false);
            return;
        }

        defaultItem = ActionBarMenuItem.addItem(windowLayout, 0, getString(R.string.Default), true, resourcesProvider);
        defaultItem.setChecked(!AyuGhostPreferences.getGhostModeTypingExclusion(chatId) && !AyuGhostPreferences.getGhostModeReadExclusion(chatId));
        defaultItem.setOnClickListener(view -> {
            AyuGhostPreferences.setGhostModeTypingExclusion(chatId, false);
            AyuGhostPreferences.setGhostModeReadExclusion(chatId, false);
            updateItems();
        });

        readExclusionItem = ActionBarMenuItem.addItem(windowLayout, 0, getString(R.string.GhostModeExcludeRead), true, resourcesProvider);
        readExclusionItem.setChecked(AyuGhostPreferences.getGhostModeReadExclusion(chatId));
        readExclusionItem.setOnClickListener(view -> {
            AyuGhostPreferences.setGhostModeReadExclusion(chatId, !AyuGhostPreferences.getGhostModeReadExclusion(chatId));
            updateItems();
        });

        typingExclusionItem = ActionBarMenuItem.addItem(windowLayout, 0, getString(R.string.GhostModeExcludeTyping), true, resourcesProvider);
        typingExclusionItem.setChecked(AyuGhostPreferences.getGhostModeTypingExclusion(chatId));
        typingExclusionItem.setOnClickListener(view -> {
            AyuGhostPreferences.setGhostModeTypingExclusion(chatId, !AyuGhostPreferences.getGhostModeTypingExclusion(chatId));
            updateItems();
        });

        if (withLive) {
            addLiveItems(resourcesProvider, chatId, true);
        }
    }

    private void addLiveItems(Theme.ResourcesProvider resourcesProvider, long chatId, boolean gap) {
        if (gap) {
            windowLayout.addView(new ActionBarPopupWindow.GapView(windowLayout.getContext(), resourcesProvider), org.telegram.ui.Components.LayoutHelper.createLinear(org.telegram.ui.Components.LayoutHelper.MATCH_PARENT, 8));
        }
        final int[] states = {GhostExtrasHelper.OVERRIDE_DEFAULT, GhostExtrasHelper.OVERRIDE_ALWAYS, GhostExtrasHelper.OVERRIDE_NEVER};
        for (int i = 0; i < states.length; i++) {
            final int state = states[i];
            ActionBarMenuSubItem item = ActionBarMenuItem.addItem(windowLayout, 0, LocaleController.formatString(R.string.GhostOverrideLive, GhostExtrasHelper.overrideLabel(state)), true, resourcesProvider);
            item.setOnClickListener(view -> {
                GhostExtrasHelper.setLiveOverride(chatId, state);
                updateItems();
            });
            liveItems[i] = item;
        }
        updateLiveItems();
    }

    private void updateLiveItems() {
        int current = GhostExtrasHelper.getLiveOverride(chatId);
        final int[] states = {GhostExtrasHelper.OVERRIDE_DEFAULT, GhostExtrasHelper.OVERRIDE_ALWAYS, GhostExtrasHelper.OVERRIDE_NEVER};
        for (int i = 0; i < liveItems.length; i++) {
            if (liveItems[i] != null) {
                liveItems[i].setChecked(states[i] == current);
            }
        }
    }

    public void updateItems() {
        boolean readExcluded = AyuGhostPreferences.getGhostModeReadExclusion(chatId);
        boolean typingExcluded = AyuGhostPreferences.getGhostModeTypingExclusion(chatId);

        if (defaultItem != null) {
            defaultItem.setChecked(!typingExcluded && !readExcluded);
            readExclusionItem.setChecked(readExcluded);
            typingExclusionItem.setChecked(typingExcluded);
        }
        updateLiveItems();
        // chat list ghost marks follow the per-chat exceptions
        GhostExtrasHelper.notifyGhostChanged();
    }
}

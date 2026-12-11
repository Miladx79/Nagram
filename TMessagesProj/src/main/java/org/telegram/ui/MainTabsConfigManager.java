package org.telegram.ui;

import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;

import java.util.ArrayList;
import java.util.LinkedHashSet;

import xyz.nextalone.nagram.MainTabsStyle;
import xyz.nextalone.nagram.NaConfig;
import xyz.nextalone.nagram.helper.HomeBottomBarItemId;
import xyz.nextalone.nagram.helper.HomeLayoutConfig;

/**
 * Nagram XF bottom tab extras on top of upstream's Home Layout (HomeLayoutConfig).
 *
 * Since the 13.4.4 upstream merge the bottom bar order, visibility and labels are stored only by HomeLayoutConfig
 * (NaConfig HomeBottomBar*). What stays here is what Home Layout doesn't have:
 * - display mode Show / Hide / Floating (Floating = bar hides while the chat list scrolls down, NaConfig MainTabsFloating),
 * - the one-time move of our old "Customize Bottom Tabs" order (NaConfig MainTabsOrder, "CHATS,!CALLS,...") into Home Layout.
 * The search button next to the bar (MainTabsShowSearchButton / MainTabsForceOpenChats) is read by MainTabsActivity directly.
 */
public class MainTabsConfigManager {

    public static final int BOTTOM_BAR_MODE_SHOW = 0;
    public static final int BOTTOM_BAR_MODE_HIDE = 1;
    public static final int BOTTOM_BAR_MODE_FLOATING = 2;

    public static int getBottomBarDisplayMode() {
        if (!HomeLayoutConfig.load().isBottomBarVisible()) {
            return BOTTOM_BAR_MODE_HIDE;
        }
        return NaConfig.INSTANCE.getMainTabsFloating().Bool() ? BOTTOM_BAR_MODE_FLOATING : BOTTOM_BAR_MODE_SHOW;
    }

    public static boolean isFloating() {
        return getBottomBarDisplayMode() == BOTTOM_BAR_MODE_FLOATING;
    }

    public static void setBottomBarDisplayMode(int mode, int account) {
        final HomeLayoutConfig.Snapshot snapshot = HomeLayoutConfig.load();
        if (mode == BOTTOM_BAR_MODE_HIDE) {
            NaConfig.INSTANCE.getMainTabsFloating().setConfigBool(false);
            if (snapshot.isBottomBarVisible()) {
                NaConfig.INSTANCE.getHomeBottomBarVisible().setConfigBool(false);
                // keep the legacy style key in step, like HomeLayoutConfig does on save
                NaConfig.INSTANCE.getMainTabsStyle().setConfigInt(MainTabsStyle.DISABLE.getValue());
            }
            HomeLayoutConfig.notifyLayoutUpdated();
            return;
        }
        NaConfig.INSTANCE.getMainTabsFloating().setConfigBool(mode == BOTTOM_BAR_MODE_FLOATING);
        boolean news = false, calls = false;
        try {
            final MessagesController mc = MessagesController.getInstance(account);
            news = mc.newsFeedAllowed();
            calls = mc.callsTabShown();
        } catch (Exception ignore) {
        }
        if (!snapshot.isEffectivelyBottomBarShown(news, calls)) {
            // bring the bar back the way Home Layout does when a tab is switched on again: Chats plus a partner
            HomeLayoutConfig.toggleBottomItem(HomeBottomBarItemId.CHATS, news, calls, account);
        } else {
            HomeLayoutConfig.notifyLayoutUpdated();
        }
    }

    /**
     * Our old bottom tabs layout (before the 13.4.4 merge): moved once into Home Layout's custom tabs, then cleared.
     * Titles and Hide mode were kept in MainTabsStyle, which HomeLayoutConfig.ensureMigrated() already reads.
     */
    public static void migrateLegacyTabsOrder() {
        try {
            // "hide titles" chosen while the bar was hidden (Hide mode) was kept aside; Home Layout keeps labels on their own
            final boolean hiddenTitles = NaConfig.INSTANCE.getHomeLayoutVersion().Int() < 1
                    && NaConfig.INSTANCE.getMainTabsStyle().Int() == MainTabsStyle.DISABLE.getValue()
                    && NaConfig.INSTANCE.getMainTabsHideTitlesWhenShown().Bool();
            HomeLayoutConfig.ensureMigrated();
            if (hiddenTitles) {
                NaConfig.INSTANCE.getHomeBottomBarShowLabels().setConfigBool(false);
                NaConfig.INSTANCE.getMainTabsHideTitlesWhenShown().setConfigBool(false);
            }
            final String value = NaConfig.INSTANCE.getMainTabsOrder().String();
            if (value == null || value.trim().isEmpty() || value.startsWith("LOC_ERR")) {
                return;
            }
            final LinkedHashSet<HomeBottomBarItemId> order = new LinkedHashSet<>();
            final ArrayList<HomeBottomBarItemId> hidden = new ArrayList<>();
            for (String rawPart : value.split(",")) {
                String part = rawPart == null ? "" : rawPart.trim();
                if (part.isEmpty()) continue;
                final boolean enabled = !part.startsWith("!");
                final String name = enabled ? part : part.substring(1);
                HomeBottomBarItemId id = null;
                for (HomeBottomBarItemId candidate : HomeBottomBarItemId.values()) {
                    if (candidate.name().equalsIgnoreCase(name)) {
                        id = candidate;
                        break;
                    }
                }
                if (id == null || !order.add(id)) continue;
                if (!enabled && id != HomeBottomBarItemId.CHATS) {
                    hidden.add(id);
                }
            }
            if (!order.isEmpty()) {
                final StringBuilder items = new StringBuilder();
                for (HomeBottomBarItemId id : order) {
                    if (items.length() > 0) items.append(',');
                    items.append(id.getKey());
                }
                for (HomeBottomBarItemId id : HomeLayoutConfig.INSTANCE.getDefaultBottomOrder()) {
                    if (!order.contains(id)) {
                        items.append(',').append(id.getKey());
                    }
                }
                final StringBuilder hiddenItems = new StringBuilder();
                for (HomeBottomBarItemId id : hidden) {
                    if (hiddenItems.length() > 0) hiddenItems.append(',');
                    hiddenItems.append(id.getKey());
                }
                NaConfig.INSTANCE.getHomeBottomBarItems().setConfigString(items.toString());
                NaConfig.INSTANCE.getHomeBottomBarHiddenItems().setConfigString(hiddenItems.toString());
                NaConfig.INSTANCE.getHomeBottomBarCustomTabs().setConfigBool(true);
            }
            NaConfig.INSTANCE.getMainTabsOrder().setConfigString("");
        } catch (Exception e) {
            FileLog.e(e);
        }
    }
}

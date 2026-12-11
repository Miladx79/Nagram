package org.telegram.ui;

public interface MainTabsActivityController {
    void setTabsVisible(boolean visible);

    /** Nagram XF "Floating" bottom bar: hide the bar while the list scrolls down. */
    default void setTabsScrollHide(boolean hide) {
    }
}

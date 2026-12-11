package tw.nekomimi.nekogram.helpers;

import android.graphics.Canvas;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.ChatActivityEnterView;
import org.telegram.ui.Components.ChatAttachAlert;
import org.telegram.ui.Components.CounterView;

import java.util.ArrayList;

import tw.nekomimi.nekogram.NekoConfig;
import tw.nekomimi.nekogram.config.ConfigItem;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextCheck;
import xyz.nextalone.nagram.NaConfig;

/**
 * Attach menu options: where the camera sits, which tabs / buttons are hidden,
 * and the counter shown on the paperclip while a selection is minimized.
 */
public class AttachMenuHelper {

    public static final int CAMERA_MODE_INSTANT = 0;
    public static final int CAMERA_MODE_FIXED = 1;
    public static final int CAMERA_MODE_FLOATING = 2;
    public static final int CAMERA_MODE_TAB = 3;

    /** Tag of the camera tab in the attach menu's bottom bar. */
    public static final int TAG_CAMERA_TAB = 1000;

    // ---- camera placement ----

    /**
     * The camera placement as the user sees it. "Fixed" and "Floating" are stored in the older
     * DisableInstantCamera / HideInstantCamera switches; the mode value only tells floating and tab apart.
     */
    public static int getCameraMode() {
        if (NaConfig.INSTANCE.getHideInstantCamera().Bool()) {
            return NaConfig.INSTANCE.getAttachCameraMode().Int() == CAMERA_MODE_TAB ? CAMERA_MODE_TAB : CAMERA_MODE_FLOATING;
        }
        return NekoConfig.disableInstantCamera.Bool() ? CAMERA_MODE_FIXED : CAMERA_MODE_INSTANT;
    }

    /** Brings the stored mode in line with the older switches (they can be restored from a backup). */
    public static void syncCameraMode() {
        int mode = getCameraMode();
        if (NaConfig.INSTANCE.getAttachCameraMode().Int() != mode) {
            NaConfig.INSTANCE.getAttachCameraMode().setConfigInt(mode);
        }
    }

    public static void applyCameraMode(int mode) {
        if (mode < CAMERA_MODE_INSTANT || mode > CAMERA_MODE_TAB) {
            mode = CAMERA_MODE_INSTANT;
        }
        NaConfig.INSTANCE.getAttachCameraMode().setConfigInt(mode);
        NekoConfig.disableInstantCamera.setConfigBool(mode == CAMERA_MODE_FIXED);
        NaConfig.INSTANCE.getHideInstantCamera().setConfigBool(mode == CAMERA_MODE_FLOATING || mode == CAMERA_MODE_TAB);
    }

    public static String[] getCameraModeNames() {
        return new String[]{
                LocaleController.getString(R.string.AttachCameraModeInstant),
                LocaleController.getString(R.string.AttachCameraModeFixed),
                LocaleController.getString(R.string.AttachCameraModeFloating),
                LocaleController.getString(R.string.AttachCameraModeTab),
        };
    }

    /** The camera is not a tile of the gallery grid (moved out of it, or hidden). */
    public static boolean isCameraOutsideGrid() {
        return NaConfig.INSTANCE.getHideInstantCamera().Bool() || NaConfig.INSTANCE.getAttachHideCameraTile().Bool();
    }

    public static boolean isCameraFloating() {
        return getCameraMode() == CAMERA_MODE_FLOATING;
    }

    public static boolean isCameraTab() {
        return getCameraMode() == CAMERA_MODE_TAB;
    }

    // ---- hidden parts ----

    public static boolean isHidden(ConfigItem item) {
        return item != null && item.Bool();
    }

    public static ArrayList<ConfigCellTextCheck> getHideItems() {
        ArrayList<ConfigCellTextCheck> list = new ArrayList<>();
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideCameraTile(), null, LocaleController.getString(R.string.AttachHideCameraTile)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideShutter(), null, LocaleController.getString(R.string.AttachHideShutter)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideGallery(), null, LocaleController.getString(R.string.ChatGallery)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideFile(), null, LocaleController.getString(R.string.ChatDocument)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideWallet(), null, LocaleController.getString(R.string.WalletAttachMoney)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideMusic(), null, LocaleController.getString(R.string.AttachMusic)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHidePoll(), null, LocaleController.getString(R.string.Poll)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideContact(), null, LocaleController.getString(R.string.AttachContact)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideQuickReplies(), null, LocaleController.getString(R.string.AttachQuickReplies)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideTodo(), null, LocaleController.getString(R.string.Todo)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideSticker(), null, LocaleController.getString(R.string.ChatSticker)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideLink(), null, LocaleController.getString(R.string.ChatLink)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideEmoji(), null, LocaleController.getString(R.string.ChatEmoji)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideArticle(), null, LocaleController.getString(R.string.AttachArticle)));
        list.add(new ConfigCellTextCheck(NaConfig.INSTANCE.getAttachHideLocation(), null, LocaleController.getString(R.string.ChatLocation)));
        return list;
    }

    // ---- minimized selection ----

    private static final float BADGE_SCALE = 0.62f;
    private static final float BADGE_HEIGHT = 23f;
    private static final float BADGE_OFFSET = 10f;

    /** Updates the counter on the paperclip with the number of media kept by a minimized attach menu. */
    public static void syncMinimizeBadge(ChatActivity chatActivity) {
        if (chatActivity == null) {
            return;
        }
        ChatActivityEnterView enterView = chatActivity.getChatActivityEnterView();
        if (enterView == null) {
            return;
        }
        ImageView button = enterView.getAttachButton();
        if (button == null) {
            return;
        }
        ChatAttachAlert alert = chatActivity.chatAttachAlert;
        int count = alert != null ? alert.getMinimizedCount() : 0;

        CounterView.CounterDrawable badge = enterView.minimizedAttachBadge;
        if (badge == null) {
            if (count == 0) {
                return;
            }
            badge = new CounterView.CounterDrawable(button, true, chatActivity.getResourceProvider());
            badge.gravity = Gravity.LEFT;
            badge.setSize(AndroidUtilities.dp(BADGE_HEIGHT), 0);
            enterView.minimizedAttachBadge = badge;
        }
        badge.setCount(count, true);
        button.invalidate();
    }

    public static void drawMinimizeBadge(ChatActivityEnterView enterView, View button, Canvas canvas) {
        CounterView.CounterDrawable badge = enterView.minimizedAttachBadge;
        if (badge == null) {
            return;
        }
        ChatActivity fragment = enterView.getParentFragment();
        ChatAttachAlert alert = fragment != null ? fragment.chatAttachAlert : null;
        int count = alert != null ? alert.getMinimizedCount() : 0;
        if (count == 0 && badge.countChangeProgress == 1f) {
            return;
        }
        badge.updateBackgroundRect();
        canvas.save();
        canvas.translate(button.getWidth() / 2f + AndroidUtilities.dp(BADGE_OFFSET), button.getHeight() / 2f - AndroidUtilities.dp(BADGE_OFFSET));
        canvas.scale(BADGE_SCALE, BADGE_SCALE);
        canvas.translate(-badge.rectF.centerX(), -badge.rectF.centerY());
        badge.draw(canvas);
        canvas.restore();
    }
}
